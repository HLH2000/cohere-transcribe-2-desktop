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

    fun clean(raw: String): String {
        val collapsed = raw.trim().replace(whitespaceRegex, " ")
        if (collapsed.isEmpty()) return ""
        return if (collapsed.any { it.isLetterOrDigit() }) collapsed else ""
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
        }
    }

    fun reset() {
        lockedLanguage = null
        candidateCode = null
        candidateStreak = 0
        consecutiveEmptyCount = 0
    }
}
