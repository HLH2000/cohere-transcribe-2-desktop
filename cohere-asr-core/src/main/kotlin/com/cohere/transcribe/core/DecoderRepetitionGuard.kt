package com.cohere.transcribe.core

/**
 * Detects repetitive greedy decoding loops (single-token runs or repeated n-grams)
 * so noisy or truncated chunks stop early instead of burning the full token budget.
 */
object DecoderRepetitionGuard {
    fun detectLoopTrimLength(
        tokenIds: List<Int>,
        maxSingleRepeat: Int = 5,
        maxNGramSize: Int = 6,
        minNGramRepeats: Int = 3
    ): Int? {
        val size = tokenIds.size
        if (size < maxSingleRepeat && size < 2 * minNGramRepeats) return null

        // 1. Single-token loop: trailing `maxSingleRepeat` tokens are identical
        if (maxSingleRepeat >= 3 && size >= maxSingleRepeat) {
            val last = tokenIds[size - 1]
            var allSame = true
            for (i in size - maxSingleRepeat until size - 1) {
                if (tokenIds[i] != last) {
                    allSame = false
                    break
                }
            }
            if (allSame) {
                return if (tokenIds.all { it == last }) {
                    0
                } else {
                    (size - (maxSingleRepeat - 2)).coerceAtLeast(1)
                }
            }
        }

        // 2. Contiguous n-gram loop: trailing `minNGramRepeats` blocks of length `n` match
        val upperN = minOf(maxNGramSize, size / minNGramRepeats)
        for (n in 2..upperN) {
            val baseStart = size - n * minNGramRepeats
            var repeated = true
            for (rep in 1 until minNGramRepeats) {
                val repStart = baseStart + rep * n
                for (k in 0 until n) {
                    if (tokenIds[baseStart + k] != tokenIds[repStart + k]) {
                        repeated = false
                        break
                    }
                }
                if (!repeated) break
            }
            if (repeated) {
                return (size - n * (minNGramRepeats - 1)).coerceAtLeast(1)
            }
        }
        return null
    }
}

/**
 * Normalizes whitespace and removes punctuation-only ASR artifacts (e.g. ".", "...", "-").
 */
object TranscriptSanitizer {
    private val whitespaceRegex = Regex("\\s+")
    private val nonSpeechTagRegex = Regex(
        """^\s*([\[(（【].{0,24}[\])）】]|[♪♫♬♩🎵🎶\s.,!?;:…~\-—_]+)+\s*$"""
    )
    private val charRepeatRegex = Regex("""(.)\1{4,}""")
    private val stripPunctRegex = Regex("""[\p{P}\p{S}\s]+""")

    private val unconditionalGhostSubstrings = listOf(
        "amara.org",
        "subtitles by",
        "captioned by",
        "transcribed by",
        "字幕由",
        "字幕組",
        "字幕组",
        "字幕制作",
        "字幕製作",
        "字幕志願者",
        "字幕志愿者",
        "優優獨播劇場",
        "优优独播剧场",
        "明鏡與點點",
        "明镜与点点",
        "mbc 뉴스",
        "sous-titres",
        "untertitel"
    )

    private val uncertainGhostExactPhrases = setOf(
        "thank you for watching",
        "thanks for watching",
        "please subscribe",
        "like and subscribe",
        "see you next time",
        "thank you",
        "thanks",
        "bye",
        "you",
        "uh",
        "um",
        "hmm",
        "ご視聴ありがとうございました",
        "ご視聴ありがとうございます",
        "チャンネル登録よろしくお願いします",
        "チャンネル登録お願いします",
        "最後までご視聴いただきありがとうございます",
        "お疲れ様でした",
        "お願いします",
        "謝謝收看",
        "感謝收看",
        "謝謝觀看",
        "感謝觀看",
        "謝謝大家的觀看",
        "谢谢收看",
        "感谢收看",
        "谢谢观看",
        "感谢观看",
        "請訂閱",
        "欢迎订阅",
        "歡迎訂閱",
        "请订阅",
        "嗯",
        "啊",
        "哦",
        "好",
        "の",
        "ん",
        "笑",
        "ふふ",
        "あはは",
        "ははは",
        "ご視聴いただきありがとうございました",
        "おやすみなさい",
        "チャンネル登録"
    )

    fun clean(raw: String): String {
        val collapsed = raw.trim().replace(whitespaceRegex, " ")
        if (collapsed.isEmpty()) return ""
        return if (collapsed.any { it.isLetterOrDigit() }) collapsed else ""
    }

    /**
     * Filters non-speech tags, severe repetition loops, multilingual ASR hallucination ghosts,
     * short low-confidence strays, and sudden cross-script phantom artifacts (e.g. lone Arabic
     * emitted on Italian/English applause) before display or translation.
     */
    fun filterLiveTranscript(
        raw: String,
        avgLogProb: Float = 0f,
        noSpeechProb: Float = 0f,
        speechConfidence: Float = 1f,
        snrDb: Float = 15f,
        expectedSource: CohereLanguage = CohereLanguage.AUTO,
        lockedLanguage: CohereLanguage? = null,
        chantMode: Boolean = false
    ): String {
        val collapsed = raw.trim().replace(whitespaceRegex, " ")
        if (collapsed.isEmpty()) return ""
        if (nonSpeechTagRegex.matches(collapsed)) return ""
        val cleaned = clean(collapsed)
        if (cleaned.isEmpty()) return ""

        val lower = cleaned.lowercase()
        val stripped = lower.replace(stripPunctRegex, "")
        if (stripped.isEmpty()) return ""

        // 1. Severe text-level repetition loop (e.g. "あああああ", "uh uh uh uh")
        val noSpace = lower.replace(" ", "")
        if (noSpace.length >= 5) {
            val repeatMatch = charRepeatRegex.find(noSpace)
            if (repeatMatch != null && repeatMatch.value.length.toFloat() / noSpace.length >= 0.70f) {
                return ""
            }
        }
        val words = lower.split(' ').filter { it.any(Char::isLetterOrDigit) }
        val minWordLoopCount = if (chantMode) 5 else 4
        if (words.size >= minWordLoopCount && !LiturgicalChantAligner.isLiturgicalRepetitionSafe(cleaned)) {
            val topFreq = words.groupingBy { it }.eachCount().values.maxOrNull() ?: 0
            if (topFreq >= minWordLoopCount && topFreq.toFloat() / words.size >= 0.75f) {
                return ""
            }
        }

        // 2. Tier-1 unconditional watermark / subtitle-credit ghosts
        if (unconditionalGhostSubstrings.any { lower.contains(it) }) {
            return ""
        }

        // 3. Tier-2 YouTube outro / filler ghosts on noisy or uncertain segments
        val isUncertain = if (chantMode) {
            avgLogProb < -1.40f || noSpeechProb >= 0.55f || speechConfidence < 0.45f
        } else {
            snrDb < 8.5f || avgLogProb < -0.50f || noSpeechProb >= 0.12f || speechConfidence < 0.75f
        }
        val normalizedPhrase = lower.replace(Regex("""[\p{P}\p{S}]+"""), " ").trim().replace(whitespaceRegex, " ")
        if (isUncertain && (normalizedPhrase in uncertainGhostExactPhrases || stripped in uncertainGhostExactPhrases)) {
            return ""
        }

        // 4. Short 1-2 char stray artifacts on noisy / low-confidence segments
        if (stripped.length <= 2 && (avgLogProb < -0.75f || (!chantMode && snrDb < 6.0f) || noSpeechProb >= 0.20f)) {
            return ""
        }

        // 5. Sudden cross-script phantom guard (e.g. lone Arabic "الله" hallucinated on applause)
        val referenceLang = if (expectedSource != CohereLanguage.AUTO) expectedSource else lockedLanguage
        if (referenceLang != null && stripped.length <= 6) {
            val isCrossScriptUncertain = avgLogProb < -0.55f || (!chantMode && snrDb < 8.0f) || speechConfidence < 0.80f
            if (isCrossScriptUncertain) {
                val unexpectedArabic = referenceLang != CohereLanguage.AR && ScriptLanguageResolver.containsArabic(cleaned)
                val unexpectedGreek = referenceLang != CohereLanguage.EL && ScriptLanguageResolver.containsGreek(cleaned)
                val unexpectedHangul = referenceLang != CohereLanguage.KO && ScriptLanguageResolver.containsHangul(cleaned)
                if (unexpectedArabic || unexpectedGreek || unexpectedHangul) {
                    return ""
                }
            }
        }

        return cleaned
    }
}

/**
 * Smooths AUTO language detection across consecutive live segments to prevent
 * short-chunk `<|unklang|>` flapping while still adapting when playback language changes.
 */
class StickyLanguageTracker {
    var lockedLanguage: CohereLanguage? = null
        private set

    private var candidateCode: String? = null
    private var candidateStreak: Int = 0
    private var consecutiveEmptyCount: Int = 0
    private var consecutiveLowConfCount: Int = 0

    fun effectiveLanguage(configured: CohereLanguage): CohereLanguage {
        if (configured != CohereLanguage.AUTO) return configured
        return lockedLanguage ?: CohereLanguage.AUTO
    }

    fun observe(
        configured: CohereLanguage,
        detectedCode: String,
        confidence: Float,
        textLength: Int
    ): CohereLanguage? {
        if (configured != CohereLanguage.AUTO) {
            reset()
            return null
        }

        val normalized = detectedCode.lowercase().substringBefore('-').trim()
        val mapped = CohereLanguage.entries.firstOrNull {
            it != CohereLanguage.AUTO && it.code.equals(normalized, ignoreCase = true)
        } ?: return lockedLanguage

        consecutiveEmptyCount = 0
        if (confidence >= 0.70f) {
            consecutiveLowConfCount = 0
        }

        if (mapped == lockedLanguage) {
            candidateCode = null
            candidateStreak = 0
            return lockedLanguage
        }

        if (lockedLanguage == null) {
            // Fast lock on a high-confidence, reasonably long utterance
            if (confidence >= 0.85f && textLength >= 10) {
                lockedLanguage = mapped
                candidateCode = null
                candidateStreak = 0
                return lockedLanguage
            }
            if (confidence >= 0.65f && textLength >= 3) {
                if (candidateCode == mapped.code) {
                    candidateStreak++
                } else {
                    candidateCode = mapped.code
                    candidateStreak = 1
                }
                if (candidateStreak >= 2) {
                    lockedLanguage = mapped
                    candidateCode = null
                    candidateStreak = 0
                }
            }
        } else {
            // Switch lock only after 2 consecutive high-confidence utterances in another language
            if (confidence >= 0.85f && textLength >= 8) {
                if (candidateCode == mapped.code) {
                    candidateStreak++
                } else {
                    candidateCode = mapped.code
                    candidateStreak = 1
                }
                if (candidateStreak >= 2) {
                    lockedLanguage = mapped
                    candidateCode = null
                    candidateStreak = 0
                }
            } else {
                candidateCode = null
                candidateStreak = 0
            }
        }

        return lockedLanguage
    }

    fun onEmptyOrBlankResult() {
        consecutiveEmptyCount++
        if (consecutiveEmptyCount >= 3) {
            lockedLanguage = null
            candidateCode = null
            candidateStreak = 0
            consecutiveLowConfCount = 0
        }
    }

    /**
     * Unlocks sticky AUTO language after 2 consecutive low-confidence ASR segments
     * (e.g. a non-Italian reader starting during a multilingual Mass).
     */
    fun onLowConfidenceResult(avgLogProb: Float): Boolean {
        if (lockedLanguage == null) {
            consecutiveLowConfCount = 0
            return false
        }
        if (avgLogProb < -0.95f) {
            consecutiveLowConfCount++
            if (consecutiveLowConfCount >= 2) {
                lockedLanguage = null
                candidateCode = null
                candidateStreak = 0
                consecutiveLowConfCount = 0
                return true
            }
        } else if (avgLogProb >= -0.85f) {
            consecutiveLowConfCount = 0
        }
        return false
    }

    fun reset() {
        lockedLanguage = null
        candidateCode = null
        candidateStreak = 0
        consecutiveEmptyCount = 0
        consecutiveLowConfCount = 0
    }
}
