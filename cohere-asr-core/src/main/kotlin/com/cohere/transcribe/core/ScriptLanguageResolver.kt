package com.cohere.transcribe.core

data class LanguageCandidate(
    val tag: String,
    val confidence: Float
)

data class ResolvedLanguage(
    val code: String,
    val confidence: Float
)

data class ScriptRun(
    val text: String,
    val isLatin: Boolean
)

/**
 * Script-first language resolver that prevents non-English utterances (especially Japanese,
 * Korean, Vietnamese, Arabic, and Greek) from being misclassified as Chinese or English by
 * statistical language-ID models or contradicted user hints, ignores romanized `*-Latn` tags,
 * detects leaked source scripts in translations, and handles mixed-script boundary cleanup.
 */
object ScriptLanguageResolver {
    private val supportedBaseCodes: Set<String> = CohereLanguage.entries
        .filter { it != CohereLanguage.AUTO }
        .map { it.code }
        .toSet()

    private const val VIETNAMESE_CHARS =
        "đĐăĂơƠưƯắằẳẵặẮẰẲẴẶấầẩẫậẤẦẨẪẬếềểễệẾỀỂỄỆốồổỗộỐỒỔỖỘớờởỡợỚỜỞỠỢứừửữựỨỪỬỮỰỳỷỹỵỲỶỸỴ"
    private const val GERMAN_CHARS = "äöüßÄÖÜ"
    private const val SPANISH_CHARS = "ñÑ¿¡"
    private const val FRENCH_CHARS = "çÇœŒ"
    private const val PORTUGUESE_CHARS = "ãõÃÕ"
    private const val POLISH_CHARS = "ąćęłńóśźżĄĆĘŁŃÓŚŹŻ"
    private const val JA_LEADING_PARTICLES = "はがをのにへでもと"

    private val nonLatinHintSet = setOf(
        CohereLanguage.JA,
        CohereLanguage.ZH,
        CohereLanguage.KO,
        CohereLanguage.AR,
        CohereLanguage.EL
    )

    private val multiSpaceRegex = Regex("[^\\S\\r\\n]{2,}")

    fun containsKana(text: String): Boolean = text.any(::isKana)

    fun containsHangul(text: String): Boolean = text.any(::isHangul)

    fun containsArabic(text: String): Boolean = text.any(::isArabic)

    fun containsGreek(text: String): Boolean = text.any(::isGreek)

    fun containsCjk(text: String): Boolean = text.any(::isCjk)

    fun isPureChineseCandidate(text: String, sourceHint: CohereLanguage): Boolean {
        return containsCjk(text) &&
            !containsKana(text) &&
            !containsHangul(text) &&
            sourceHint != CohereLanguage.JA &&
            sourceHint != CohereLanguage.KO
    }

    fun detectStrongScriptOverride(text: String, hint: CohereLanguage): ResolvedLanguage? {
        var kanaCount = 0
        var hangulCount = 0
        var arabicCount = 0
        var greekCount = 0
        var viCount = 0

        for (ch in text) {
            when {
                isKana(ch) -> kanaCount++
                isHangul(ch) -> hangulCount++
                isArabic(ch) -> arabicCount++
                isGreek(ch) -> greekCount++
                ch in VIETNAMESE_CHARS -> viCount++
            }
        }

        return when {
            kanaCount >= 1 && hint != CohereLanguage.JA -> ResolvedLanguage("ja", 0.98f)
            hangulCount >= 1 && hint != CohereLanguage.KO -> ResolvedLanguage("ko", 0.98f)
            arabicCount >= 2 && hint != CohereLanguage.AR -> ResolvedLanguage("ar", 0.95f)
            greekCount >= 2 && hint != CohereLanguage.EL -> ResolvedLanguage("el", 0.95f)
            viCount >= 2 && hint != CohereLanguage.VI -> ResolvedLanguage("vi", 0.95f)
            else -> null
        }
    }

    fun isPureLatinForNonLatinHint(text: String, hint: CohereLanguage): Boolean {
        if (hint !in nonLatinHintSet) return false
        if (containsCjk(text) || containsKana(text) || containsHangul(text) || containsArabic(text) || containsGreek(text)) {
            return false
        }
        var asciiLetters = 0
        for (ch in text) {
            if (isAsciiLetter(ch)) {
                asciiLetters++
                if (asciiLetters >= 3) return true
            }
        }
        return false
    }

    fun detectByScript(text: String): ResolvedLanguage? {
        var hasKana = false
        var hasHangul = false
        var hasArabic = false
        var hasGreek = false
        var hasVietnamese = false

        for (ch in text) {
            when {
                isKana(ch) -> hasKana = true
                isHangul(ch) -> hasHangul = true
                isArabic(ch) -> hasArabic = true
                isGreek(ch) -> hasGreek = true
                ch in VIETNAMESE_CHARS -> hasVietnamese = true
            }
        }

        return when {
            hasKana -> ResolvedLanguage("ja", 0.98f)
            hasHangul -> ResolvedLanguage("ko", 0.98f)
            hasArabic -> ResolvedLanguage("ar", 0.95f)
            hasGreek -> ResolvedLanguage("el", 0.95f)
            hasVietnamese -> ResolvedLanguage("vi", 0.95f)
            else -> null
        }
    }

    fun resolve(
        text: String,
        hint: CohereLanguage,
        mlKitCandidates: List<LanguageCandidate>
    ): ResolvedLanguage {
        detectStrongScriptOverride(text, hint)?.let { return it }

        if (hint != CohereLanguage.AUTO && !isPureLatinForNonLatinHint(text, hint)) {
            return ResolvedLanguage(hint.code, 1.0f)
        }

        detectByScript(text)?.let { return it }

        val validCandidates = mlKitCandidates
            .asSequence()
            .filter {
                val t = it.tag.trim()
                t.isNotEmpty() &&
                    !t.equals("und", ignoreCase = true) &&
                    !t.contains("-latn", ignoreCase = true)
            }
            .map {
                ResolvedLanguage(
                    code = it.tag.trim().substringBefore('-').lowercase(),
                    confidence = it.confidence.coerceIn(0f, 1f)
                )
            }
            .toList()

        if (containsCjk(text)) {
            val topCjk = validCandidates.firstOrNull { it.code == "ja" || it.code == "zh" || it.code == "cmn" }
            return if (topCjk != null && topCjk.code == "ja" && topCjk.confidence >= 0.55f) {
                ResolvedLanguage("ja", topCjk.confidence)
            } else {
                ResolvedLanguage("zh", 0.85f)
            }
        }

        if (validCandidates.isNotEmpty()) {
            val maxConf = validCandidates.maxOf { it.confidence }
            val bestSupported = validCandidates
                .filter { it.code in supportedBaseCodes && it.confidence >= maxConf - 0.05f }
                .maxByOrNull { it.confidence }
            val winner = bestSupported ?: validCandidates.maxByOrNull { it.confidence }!!
            return winner
        }

        return detectEuropeanDiacritics(text) ?: ResolvedLanguage("en", 0.55f)
    }

    /**
     * Inserts a single space between ASCII letters and CJK/Kana/Hangul boundaries in both
     * directions (e.g. `Samuraiは分かりません。` -> `Samurai は分かりません。`), without
     * splitting digits from CJK (`2027年大河ドラマ` stays intact).
     */
    fun normalizeForTranslation(text: String): String {
        if (text.length < 2) return text
        val sb = StringBuilder(text.length + 8)
        for (i in text.indices) {
            val ch = text[i]
            if (i > 0) {
                val prev = text[i - 1]
                val needSpace = (isAsciiLetter(prev) && isEastAsianScript(ch)) ||
                    (isEastAsianScript(prev) && isAsciiLetter(ch))
                if (needSpace) {
                    sb.append(' ')
                }
            }
            sb.append(ch)
        }
        return sb.toString().replace(multiSpaceRegex, " ").trim()
    }

    fun countLeakedSourceScriptChars(
        sourceText: String,
        translatedText: String,
        tgtCode: String
    ): Int {
        val tgtBase = normalizeBaseLang(tgtCode)
        var leaked = 0
        if (tgtBase != "ja" && containsKana(sourceText)) {
            leaked += translatedText.count(::isKana)
        }
        if (tgtBase != "ko" && containsHangul(sourceText)) {
            leaked += translatedText.count(::isHangul)
        }
        if (tgtBase != "ar" && containsArabic(sourceText)) {
            leaked += translatedText.count(::isArabic)
        }
        if (tgtBase != "el" && containsGreek(sourceText)) {
            leaked += translatedText.count(::isGreek)
        }
        if (tgtBase != "zh" && tgtBase != "ja" && containsCjk(sourceText)) {
            leaked += translatedText.count(::isCjk)
        }
        return leaked
    }

    fun letterDigitSkeleton(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString()
    }

    fun hasTargetScript(text: String, tgtCode: String): Boolean {
        return when (normalizeBaseLang(tgtCode)) {
            "zh" -> containsCjk(text)
            "ja" -> containsKana(text) || containsCjk(text)
            "ko" -> containsHangul(text)
            "ar" -> containsArabic(text)
            "el" -> containsGreek(text)
            else -> text.any { it.isLetter() }
        }
    }

    fun looksUntranslated(
        sourceText: String,
        translatedText: String,
        srcCode: String,
        tgtCode: String
    ): Boolean {
        val srcBase = normalizeBaseLang(srcCode)
        val tgtBase = normalizeBaseLang(tgtCode)
        if (srcBase == tgtBase) return false
        val trimmedOut = translatedText.trim()
        if (trimmedOut.isEmpty()) return true
        val trimmedSrc = sourceText.trim()
        val srcHasLetter = trimmedSrc.any { it.isLetter() }
        if (trimmedOut.equals(trimmedSrc, ignoreCase = true) && srcHasLetter) {
            return true
        }
        if (srcHasLetter) {
            val srcSkel = letterDigitSkeleton(trimmedSrc)
            val outSkel = letterDigitSkeleton(trimmedOut)
            if (srcSkel.isNotEmpty() && srcSkel == outSkel) {
                return true
            }
        }
        if (tgtBase != "ja" && containsKana(trimmedSrc) && containsKana(trimmedOut)) return true
        if (tgtBase != "ko" && containsHangul(trimmedSrc) && containsHangul(trimmedOut)) return true
        if (tgtBase != "ar" && containsArabic(trimmedSrc) && containsArabic(trimmedOut)) return true
        if (tgtBase != "el" && containsGreek(trimmedSrc) && containsGreek(trimmedOut)) return true
        if (tgtBase != "zh" && tgtBase != "ja" && containsCjk(trimmedSrc)) {
            val outCjkCount = trimmedOut.count(::isCjk)
            val outLetterCount = trimmedOut.count { it.isLetter() }
            if (outCjkCount >= 2 || (outCjkCount > 0 && outCjkCount * 2 >= outLetterCount)) {
                return true
            }
        }
        if (tgtBase == "zh" || tgtBase == "ja" || tgtBase == "ko" || tgtBase == "ar" || tgtBase == "el") {
            val srcLatin = trimmedSrc.count(::isAsciiLetter)
            val outLatin = trimmedOut.count(::isAsciiLetter)
            if (srcLatin >= 2 && !hasTargetScript(trimmedOut, tgtBase) && outLatin >= 2 && outLatin * 2 >= srcLatin) {
                return true
            }
        }
        return false
    }

    /**
     * Partitions text into alternating Latin vs non-Latin runs (attaching trailing punctuation to
     * the preceding run). Only returns runs when both a Latin run containing letters and a
     * non-Latin run containing letters exist; otherwise returns `listOf(ScriptRun(text, ...))`.
     */
    fun splitMixedScriptRuns(text: String): List<ScriptRun> {
        if (text.isEmpty()) return emptyList()
        val runs = ArrayList<ScriptRun>()
        val cur = StringBuilder()
        var currentIsLatin: Boolean? = null

        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val charClass: Boolean? = when {
                isAsciiLetter(ch) -> true
                ch.isLetter() || isEastAsianScript(ch) -> false
                else -> null // spaces, digits, punctuation, apostrophes, hyphens
            }
            if (charClass == null) {
                if (currentIsLatin == null) {
                    // Leading neutral characters wait until the first letter run starts
                    cur.append(ch)
                } else if (currentIsLatin) {
                    // Keep space/apostrophe/hyphen inside Latin run only if followed by another Latin char
                    if (ch == ' ' || ch == '\'' || ch == '-' || ch == '’') {
                        val nextLetterClass = findNextLetterClass(text, i + 1)
                        if (nextLetterClass == true) {
                            cur.append(ch)
                        } else {
                            // Flush Latin run; trailing separator is dropped/attached cleanly
                            if (ch != ' ') cur.append(ch)
                            runs.add(ScriptRun(cur.toString().trim(), true))
                            cur.setLength(0)
                            currentIsLatin = null
                        }
                    } else {
                        cur.append(ch)
                    }
                } else {
                    if (ch == ' ') {
                        val nextLetterClass = findNextLetterClass(text, i + 1)
                        if (nextLetterClass == true) {
                            runs.add(ScriptRun(cur.toString().trim(), false))
                            cur.setLength(0)
                            currentIsLatin = null
                        } else {
                            cur.append(ch)
                        }
                    } else {
                        cur.append(ch)
                    }
                }
            } else {
                if (currentIsLatin == null) {
                    currentIsLatin = charClass
                    cur.append(ch)
                } else if (currentIsLatin == charClass) {
                    cur.append(ch)
                } else {
                    val flushed = cur.toString().trim()
                    if (flushed.isNotEmpty()) {
                        runs.add(ScriptRun(flushed, currentIsLatin))
                    }
                    cur.setLength(0)
                    currentIsLatin = charClass
                    cur.append(ch)
                }
            }
            i++
        }
        if (cur.isNotEmpty()) {
            val tail = cur.toString().trim()
            if (tail.isNotEmpty()) {
                runs.add(ScriptRun(tail, currentIsLatin ?: false))
            }
        }

        val hasLatinLetters = runs.any { it.isLatin && it.text.any(::isAsciiLetter) }
        val hasNonLatinLetters = runs.any { !it.isLatin && it.text.any { c -> c.isLetter() && !isAsciiLetter(c) } }
        return if (hasLatinLetters && hasNonLatinLetters) {
            runs.filter { it.text.isNotEmpty() }
        } else {
            val overallLatin = text.any(::isAsciiLetter) && !text.any { c -> c.isLetter() && !isAsciiLetter(c) }
            listOf(ScriptRun(text, overallLatin))
        }
    }

    fun stripLeadingJapaneseTopicParticle(text: String): String {
        val trimmedStart = text.trimStart()
        if (trimmedStart.isEmpty()) return text
        if (trimmedStart[0] !in JA_LEADING_PARTICLES) return text
        val remainder = trimmedStart.substring(1).trimStart()
        val jaChars = remainder.count { isKana(it) || isCjk(it) }
        return if (jaChars >= 2) remainder else text
    }

    /**
     * Splits long text into chunks of at most [maxChars] without dropping any characters.
     * Prefers `\n`, then sentence boundaries (`。`, `！`, `？`, `. `, `! `, `? `),
     * then clause delimiters (`、`, `, `, ` `), and hard-slices only unbroken tokens.
     */
    fun splitForHttpChunks(text: String, maxChars: Int = 280): List<String> {
        require(maxChars >= 1) { "maxChars must be >= 1" }
        if (text.length <= maxChars) return listOf(text)

        val chunks = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val remaining = text.length - start
            if (remaining <= maxChars) {
                chunks.add(text.substring(start))
                break
            }
            val limit = start + maxChars
            val splitEnd = findBestChunkEnd(text, start, limit)
            chunks.add(text.substring(start, splitEnd))
            start = splitEnd
        }
        return chunks
    }

    private fun findBestChunkEnd(text: String, start: Int, limit: Int): Int {
        // 1. Last newline within (start, limit]
        for (i in limit - 1 downTo start) {
            if (text[i] == '\n') return i + 1
        }
        // 2. Last sentence delimiter within (start, limit]
        for (i in limit - 1 downTo start) {
            val ch = text[i]
            if (ch == '。' || ch == '！' || ch == '？') return i + 1
            if ((ch == '.' || ch == '!' || ch == '?') && i + 1 < text.length && text[i + 1] == ' ') {
                return if (i + 2 <= limit) i + 2 else i + 1
            }
        }
        // 3. Last clause delimiter within (start, limit]
        for (i in limit - 1 downTo start) {
            val ch = text[i]
            if (ch == '、') return i + 1
            if (ch == ',' && i + 1 < text.length && text[i + 1] == ' ') {
                return if (i + 2 <= limit) i + 2 else i + 1
            }
        }
        for (i in limit - 1 downTo start) {
            if (text[i] == ' ') return i + 1
        }
        // 4. Hard slice unbroken token
        return limit
    }

    private fun findNextLetterClass(text: String, fromIndex: Int): Boolean? {
        for (j in fromIndex until text.length) {
            val c = text[j]
            if (isAsciiLetter(c)) return true
            if (c.isLetter() || isEastAsianScript(c)) return false
        }
        return null
    }

    private fun normalizeBaseLang(code: String): String {
        return code.lowercase().substringBefore('-').let { if (it == "cmn") "zh" else it }
    }

    private fun isAsciiLetter(ch: Char): Boolean = ch in 'a'..'z' || ch in 'A'..'Z'

    private fun isKana(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3040..0x309F || c in 0x30A0..0x30FF || c in 0xFF66..0xFF9F
    }

    private fun isHangul(ch: Char): Boolean {
        val c = ch.code
        return c in 0xAC00..0xD7AF || c in 0x1100..0x11FF || c in 0x3130..0x318F
    }

    private fun isArabic(ch: Char): Boolean {
        val c = ch.code
        return c in 0x0600..0x06FF || c in 0x0750..0x077F
    }

    private fun isGreek(ch: Char): Boolean {
        val c = ch.code
        return c in 0x0370..0x03FF || c in 0x1F00..0x1FFF
    }

    private fun isCjk(ch: Char): Boolean = ch.code in 0x4E00..0x9FFF

    private fun isEastAsianScript(ch: Char): Boolean = isCjk(ch) || isKana(ch) || isHangul(ch)

    private fun detectEuropeanDiacritics(text: String): ResolvedLanguage? {
        return when {
            text.any { it in GERMAN_CHARS } -> ResolvedLanguage("de", 0.70f)
            text.any { it in SPANISH_CHARS } -> ResolvedLanguage("es", 0.70f)
            text.any { it in FRENCH_CHARS } -> ResolvedLanguage("fr", 0.70f)
            text.any { it in PORTUGUESE_CHARS } -> ResolvedLanguage("pt", 0.70f)
            text.any { it in POLISH_CHARS } -> ResolvedLanguage("pl", 0.70f)
            else -> null
        }
    }
}
