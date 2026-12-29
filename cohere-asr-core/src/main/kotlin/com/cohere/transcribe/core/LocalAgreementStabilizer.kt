package com.cohere.transcribe.core

/**
 * Stabilizes sliding-window fast ASR hypotheses using LocalAgreement-2:
 * characters/words agreed across two consecutive snapshots become committed prefix so live
 * captions stop flickering backwards while the user is still speaking.
 */
class LocalAgreementStabilizer {
    private var previousHypothesis: String = ""
    private var stablePrefix: String = ""

    data class StabilizedText(
        val stablePrefix: String,
        val tentativeSuffix: String,
        val displayText: String
    )

    fun observe(hypothesis: String): StabilizedText {
        val clean = hypothesis.trim()
        if (clean.isEmpty()) {
            return StabilizedText(stablePrefix, "", stablePrefix)
        }
        if (previousHypothesis.isNotEmpty()) {
            val lcp = commonPrefixBoundary(previousHypothesis, clean)
            if (lcp.length > stablePrefix.length) {
                stablePrefix = lcp.trimEnd()
            }
        }
        previousHypothesis = clean
        val tentative = if (clean.startsWith(stablePrefix)) {
            clean.substring(stablePrefix.length).trimStart()
        } else {
            clean
        }
        val display = when {
            stablePrefix.isEmpty() -> clean
            clean.startsWith(stablePrefix) -> clean
            else -> clean
        }
        return StabilizedText(
            stablePrefix = stablePrefix,
            tentativeSuffix = tentative,
            displayText = display
        )
    }

    fun reset() {
        previousHypothesis = ""
        stablePrefix = ""
    }

    private fun commonPrefixBoundary(a: String, b: String): String {
        val maxLen = minOf(a.length, b.length)
        var i = 0
        while (i < maxLen && a[i] == b[i]) {
            i++
        }
        if (i == 0) return ""
        // Preserve full word boundaries for space-delimited Latin text; allow char-level for CJK.
        if (i < maxLen && isLatinWordChar(a[i - 1]) && (isLatinWordChar(a[i]) || isLatinWordChar(b[i]))) {
            val lastSpace = a.lastIndexOf(' ', i - 1)
            return if (lastSpace > 0) a.substring(0, lastSpace) else ""
        }
        return a.substring(0, i)
    }

    private fun isLatinWordChar(c: Char): Boolean =
        (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '\''
}

/**
 * Reconciles fast SenseVoice drafts with precision Cohere Transcribe 2.0 refinements.
 */
object DualModelReconciler {
    data class ReconcileOutcome(
        val finalText: String,
        val shouldUpdateDisplay: Boolean,
        val shouldRetranslate: Boolean,
        val sourceBadge: String
    )

    fun reconcile(
        draftText: String,
        draftIsSpeech: Boolean,
        cohereText: String,
        cohereAvgLogProb: Float,
        cohereNoSpeechProb: Float
    ): ReconcileOutcome {
        val draft = draftText.trim()
        val refined = cohereText.trim()

        // Both models agree there is no valid speech -> suppress ghost output
        if (refined.isEmpty() && (!draftIsSpeech || draft.isEmpty())) {
            return ReconcileOutcome(
                finalText = "",
                shouldUpdateDisplay = draft.isNotEmpty(),
                shouldRetranslate = false,
                sourceBadge = "Dual-Guard"
            )
        }
        if (cohereNoSpeechProb >= 0.65f && !draftIsSpeech) {
            return ReconcileOutcome(
                finalText = "",
                shouldUpdateDisplay = draft.isNotEmpty(),
                shouldRetranslate = false,
                sourceBadge = "Dual-Guard"
            )
        }

        // Cohere produced a usable high-precision refinement
        if (refined.isNotEmpty() && cohereAvgLogProb > -2.5f) {
            val changedSubstantively = normalizeForDiff(draft) != normalizeForDiff(refined)
            val changedText = draft != refined
            return ReconcileOutcome(
                finalText = refined,
                shouldUpdateDisplay = changedText,
                shouldRetranslate = changedSubstantively,
                sourceBadge = "Cohere 精修"
            )
        }

        // Fall back to SenseVoice draft when Cohere timed out or dropped a confirmed speech segment
        return if (draft.isNotEmpty() && draftIsSpeech) {
            ReconcileOutcome(
                finalText = draft,
                shouldUpdateDisplay = false,
                shouldRetranslate = false,
                sourceBadge = "SenseVoice"
            )
        } else {
            ReconcileOutcome(
                finalText = "",
                shouldUpdateDisplay = draft.isNotEmpty(),
                shouldRetranslate = false,
                sourceBadge = "Dual-Guard"
            )
        }
    }

    internal fun normalizeForDiff(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text.lowercase()) {
            if (ch.isLetterOrDigit()) sb.append(ch)
        }
        return sb.toString()
    }
}
