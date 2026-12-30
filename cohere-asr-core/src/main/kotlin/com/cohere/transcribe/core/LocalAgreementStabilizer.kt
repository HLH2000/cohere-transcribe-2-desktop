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
        if (clean.startsWith(stablePrefix)) {
            val tentative = clean.substring(stablePrefix.length).trimStart()
            return StabilizedText(
                stablePrefix = stablePrefix,
                tentativeSuffix = tentative,
                displayText = clean
            )
        }
        val tentative: String
        val display: String
        if (stablePrefix.isNotEmpty()) {
            val overlap = commonPrefixBoundary(stablePrefix, clean)
            if (clean.length <= stablePrefix.length) {
                // Transient truncation/jitter: never backtrack the committed prefix
                tentative = ""
                display = stablePrefix
            } else {
                val tailStart = if (overlap.isNotEmpty()) {
                    minOf(clean.length, overlap.length)
                } else {
                    minOf(clean.length, stablePrefix.length)
                }
                val rawTail = clean.substring(tailStart).trimStart()
                // Avoid duplicating characters when tailStart came from shorter overlap than stablePrefix
                val alignedTail = if (overlap.isNotEmpty() && overlap.length < stablePrefix.length) {
                    val remainingPrefixLen = stablePrefix.length - overlap.length
                    if (rawTail.length <= remainingPrefixLen) "" else rawTail.substring(remainingPrefixLen).trimStart()
                } else {
                    rawTail
                }
                tentative = alignedTail
                display = joinPrefixAndTentative(stablePrefix, tentative)
            }
        } else {
            tentative = clean
            display = clean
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

    private fun joinPrefixAndTentative(prefix: String, tentative: String): String {
        if (prefix.isEmpty()) return tentative
        if (tentative.isEmpty()) return prefix
        val sep = if (isLatinWordChar(prefix.last()) && isLatinWordChar(tentative.first())) " " else ""
        return prefix + sep + tentative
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
    private val COHERE_LATIN_LOOP_REGEX = Regex("(?i)\\b(te|text|the)\\b")

    data class ReconcileOutcome(
        val finalText: String,
        val shouldUpdateDisplay: Boolean,
        val shouldRetranslate: Boolean,
        val sourceBadge: String
    )

    fun shouldPreferSenseVoiceFinal(
        svResult: SenseVoiceResult,
        configuredSource: CohereLanguage,
        effectiveSource: CohereLanguage
    ): Boolean {
        if (!svResult.isSpeechEvent || svResult.text.isBlank() || svResult.avgLogProb <= -0.75f) {
            return false
        }
        if (configuredSource == CohereLanguage.ZH || effectiveSource == CohereLanguage.ZH) {
            return true
        }
        return configuredSource == CohereLanguage.AUTO &&
            svResult.detectedLanguageCode in setOf("zh", "yue") &&
            ScriptLanguageResolver.isPureChineseCandidate(svResult.text, CohereLanguage.AUTO)
    }

    internal fun looksLikeCohereNoiseOrLoop(draft: String, refined: String): Boolean {
        if (draft.isEmpty() || refined.isEmpty()) return false
        val draftCjk = draft.count { it.code in 0x4E00..0x9FFF }
        val draftLetters = draft.count { it.isLetter() }.coerceAtLeast(1)
        val draftLatin = draft.count { it in 'a'..'z' || it in 'A'..'Z' }
        val isPredominantlyCjk = (draftCjk.toFloat() / draftLetters.toFloat()) >= 0.60f && draftLatin <= 2
        if (isPredominantlyCjk && COHERE_LATIN_LOOP_REGEX.containsMatchIn(refined)) {
            val refinedLatin = refined.count { it in 'a'..'z' || it in 'A'..'Z' }
            if (refinedLatin >= 4 || COHERE_LATIN_LOOP_REGEX.findAll(refined).count() >= 2) {
                return true
            }
        }
        if (refined.length > maxOf(24, (draft.length * 2.4).toInt())) {
            return true
        }
        if (draft.length >= 6 && refined.length < draft.length * 0.35) {
            return true
        }
        return false
    }

    fun reconcile(
        draftText: String,
        draftIsSpeech: Boolean,
        cohereText: String,
        cohereAvgLogProb: Float,
        cohereNoSpeechProb: Float,
        draftAvgLogProb: Float = -0.35f,
        draftDetectedLang: String = "auto",
        configuredSource: CohereLanguage = CohereLanguage.AUTO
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

        // Language-aware ZH protection: avoid replacing strong SenseVoice Chinese with Cohere BGM/loop artifacts
        val isZhDraft = (draftDetectedLang == "zh" || draftDetectedLang == "yue" || configuredSource == CohereLanguage.ZH) &&
            ScriptLanguageResolver.isPureChineseCandidate(draft, configuredSource)
        if (isZhDraft && draft.isNotEmpty() && draftIsSpeech) {
            val cohereBad = refined.isEmpty() ||
                looksLikeCohereNoiseOrLoop(draft, refined) ||
                (draftAvgLogProb > -0.55f && cohereAvgLogProb < -0.60f) ||
                (draftAvgLogProb > -0.65f && cohereAvgLogProb < -0.75f)
            if (cohereBad) {
                return ReconcileOutcome(
                    finalText = draft,
                    shouldUpdateDisplay = false,
                    shouldRetranslate = false,
                    sourceBadge = "SenseVoice 中文優先"
                )
            }
        }

        // Cohere produced a usable high-precision refinement (low-churn gate skips trivial punctuation/casing flicker)
        if (refined.isNotEmpty() && cohereAvgLogProb > -2.5f) {
            val changedSubstantively = normalizeForDiff(draft) != normalizeForDiff(refined)
            return ReconcileOutcome(
                finalText = refined,
                shouldUpdateDisplay = changedSubstantively,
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

/**
 * Deduplicates overlapping edge words/characters produced when Auto-VAD v4.0 keeps a
 * ~288 ms audio overlap across forced hard-splits.
 */
object BoundaryOverlapStitcher {
    private data class WordSpan(val start: Int, val end: Int, val norm: String)

    fun deduplicateLeadingOverlap(previousText: String, nextText: String): String {
        val prev = previousText.trim()
        val next = nextText.trim()
        if (prev.isEmpty() || next.isEmpty()) return next

        val nextHasSpaces = next.contains(' ')
        val prevHasSpaces = prev.contains(' ')
        val nextCjkCount = next.count { isCjk(it) }
        val useCjkMode = nextCjkCount > 0 && (!nextHasSpaces || nextCjkCount >= next.length / 3)

        if (!useCjkMode && prevHasSpaces) {
            val prevWords = extractNormalizedWords(prev)
            val nextSpans = extractWordSpans(next)
            if (prevWords.isNotEmpty() && nextSpans.isNotEmpty()) {
                val maxK = minOf(4, prevWords.size, nextSpans.size)
                for (k in maxK downTo 1) {
                    var match = true
                    for (i in 0 until k) {
                        if (prevWords[prevWords.size - k + i] != nextSpans[i].norm) {
                            match = false
                            break
                        }
                    }
                    if (match) {
                        if (k == nextSpans.size) {
                            return if (nextSpans.size <= 2) "" else next
                        }
                        val tailStart = nextSpans[k].start
                        return next.substring(tailStart).trimStart()
                    }
                }
            }
            return next
        }

        // CJK character-level suffix/prefix overlap (1..6 non-punctuation chars)
        val prevNormChars = prev.filter { it.isLetterOrDigit() }.lowercase()
        if (prevNormChars.isEmpty()) return next
        val nextPositions = ArrayList<Int>(next.length)
        val nextNormSb = StringBuilder(next.length)
        for (i in next.indices) {
            val ch = next[i]
            if (ch.isLetterOrDigit()) {
                nextPositions.add(i)
                nextNormSb.append(ch.lowercaseChar())
            }
        }
        val nextNormChars = nextNormSb.toString()
        if (nextNormChars.isEmpty()) return next

        val maxK = minOf(6, prevNormChars.length, nextNormChars.length)
        for (k in maxK downTo 1) {
            if (prevNormChars.regionMatches(prevNormChars.length - k, nextNormChars, 0, k)) {
                if (k == nextNormChars.length) {
                    return if (nextNormChars.length <= 4) "" else next
                }
                // For 1-char CJK overlap, require CJK ideograph to avoid stripping common Latin prefixes
                if (k == 1 && !isCjk(nextNormChars[0])) continue
                val cutIdx = nextPositions[k]
                return next.substring(cutIdx).trimStart { it.isWhitespace() || it in "，。、；;," }
            }
        }
        return next
    }

    private fun extractNormalizedWords(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in text) {
            if (ch.isWhitespace()) {
                if (sb.isNotEmpty()) {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
            } else if (ch.isLetterOrDigit() || ch == '\'') {
                sb.append(ch.lowercaseChar())
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    private fun extractWordSpans(text: String): List<WordSpan> {
        val out = ArrayList<WordSpan>()
        var i = 0
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) break
            val start = i
            val norm = StringBuilder()
            while (i < text.length && !text[i].isWhitespace()) {
                val ch = text[i]
                if (ch.isLetterOrDigit() || ch == '\'') norm.append(ch.lowercaseChar())
                i++
            }
            if (norm.isNotEmpty()) {
                out.add(WordSpan(start, i, norm.toString()))
            }
        }
        return out
    }

    private fun isCjk(ch: Char): Boolean {
        val code = ch.code
        return code in 0x3040..0x9FFF || code in 0xAC00..0xD7AF || code in 0xF900..0xFAFF
    }
}
