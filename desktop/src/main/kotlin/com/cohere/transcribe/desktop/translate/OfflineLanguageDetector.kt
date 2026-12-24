package com.cohere.transcribe.desktop.translate

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ScriptLanguageResolver
import java.util.Locale

/**
 * Pure-Kotlin offline source language resolver for all 15 supported languages
 * (`zh-TW`, `zh-CN`, `en`, `ja`, `ko`, `fr`, `de`, `es`, `it`, `pt`, `nl`, `pl`, `el`, `vi`, `ar`).
 *
 * Used by local offline ONNX translation (`NLLB-200` and `M2M100`) when [CohereLanguage.AUTO]
 * is active or when a Latin-script utterance arrives under a non-Latin hint.
 */
object OfflineLanguageDetector {

    data class Detection(
        val baseCode: String,
        val isTraditionalChinese: Boolean = false,
        val confidence: Float = 0.85f
    )

    private val VIETNAMESE_CHARS = setOf(
        'ă', 'â', 'đ', 'ơ', 'ư',
        'ả', 'ấ', 'ầ', 'ẩ', 'ẫ', 'ậ', 'ắ', 'ằ', 'ẳ', 'ẵ', 'ặ',
        'ẻ', 'ẽ', 'ế', 'ề', 'ể', 'ễ', 'ệ', 'ỉ', 'ĩ', 'ị',
        'ỏ', 'ố', 'ồ', 'ổ', 'ỗ', 'ộ', 'ớ', 'ờ', 'ở', 'ỡ', 'ợ',
        'ủ', 'ũ', 'ụ', 'ứ', 'ừ', 'ử', 'ữ', 'ự', 'ỳ', 'ỷ', 'ỹ', 'ỵ'
    )

    private val POLISH_CHARS = setOf('ą', 'ć', 'ę', 'ł', 'ń', 'ś', 'ź', 'ż')
    private val GERMAN_CHARS = setOf('ä', 'ö', 'ü', 'ß')
    private val SPANISH_CHARS = setOf('ñ', '¿', '¡')
    private val PORTUGUESE_CHARS = setOf('ã', 'õ')
    private val FRENCH_CHARS = setOf('œ', 'æ', 'ç', 'ë', 'ï', 'û', 'ù')

    private val LATIN_STOPWORDS: Map<String, Set<String>> = mapOf(
        "en" to setOf(
            "the", "and", "you", "that", "this", "have", "for", "not", "with", "are",
            "from", "what", "about", "would", "there", "their", "your", "will", "can",
            "they", "how", "today", "where", "when", "we", "is", "it", "was", "been"
        ),
        "fr" to setOf(
            "je", "tu", "il", "elle", "nous", "vous", "ils", "les", "des", "une",
            "est", "pas", "pour", "dans", "avec", "mais", "sur", "sont", "cette",
            "tout", "bien", "bonjour", "merci", "être", "avoir", "très", "comme"
        ),
        "de" to setOf(
            "ich", "du", "er", "sie", "wir", "ihr", "und", "das", "ist", "nicht",
            "mit", "auf", "für", "aber", "haben", "sind", "ein", "eine", "wie",
            "kann", "guten", "morgen", "danke", "bitte", "auch", "noch", "werden"
        ),
        "es" to setOf(
            "el", "la", "los", "las", "del", "una", "por", "para", "con", "pero",
            "como", "está", "muy", "hola", "gracias", "qué", "este", "esta", "son",
            "todo", "nos", "más", "hay", "tiene", "buenos", "días", "donde"
        ),
        "it" to setOf(
            "il", "lo", "gli", "che", "non", "per", "con", "una", "sono", "della",
            "questo", "questa", "anche", "come", "più", "molto", "grazie", "ciao",
            "hanno", "casa", "dove", "quando", "tutti", "essere", "abbiamo", "buongiorno"
        ),
        "pt" to setOf(
            "não", "uma", "para", "com", "mais", "como", "mas", "são", "está",
            "muito", "você", "isso", "este", "esta", "pelo", "pela", "nosso",
            "obrigado", "obrigada", "bom", "dia", "tudo", "bem", "onde", "tem"
        ),
        "nl" to setOf(
            "het", "een", "niet", "van", "dat", "zijn", "voor", "met", "maar",
            "ook", "naar", "deze", "hebben", "wat", "wij", "jij", "hoe", "waar",
            "goed", "dank", "wel", "nog", "kan", "worden", "veel"
        ),
        "pl" to setOf(
            "nie", "się", "jest", "jak", "czy", "ale", "dla", "tak", "tylko",
            "bardzo", "tego", "ten", "mam", "mamy", "gdzie", "kiedy", "dobry",
            "dzień", "dziękuję", "proszę", "być", "może", "już"
        ),
        "vi" to setOf(
            "của", "không", "và", "là", "có", "người", "trong", "này", "được",
            "cho", "tôi", "bạn", "chúng", "một", "những", "rất", "xin", "chào",
            "cảm", "ơn", "hôm", "nay", "thế", "nào"
        )
    )

    private val WORD_SPLIT_REGEX = Regex("[^\\p{L}]+")

    fun detect(text: String, configuredSource: CohereLanguage): Detection {
        val clean = text.trim()
        if (clean.isEmpty()) {
            val fallback = if (configuredSource == CohereLanguage.AUTO) "en" else configuredSource.code
            return Detection(fallback, confidence = 0.5f)
        }

        // 1. Pure Chinese check (protects Japanese kanji sentences)
        if (ScriptLanguageResolver.isPureChineseCandidate(clean, configuredSource)) {
            val isTrad = looksTraditionalChinese(clean)
            return Detection(
                baseCode = "zh",
                isTraditionalChinese = isTrad,
                confidence = if (configuredSource == CohereLanguage.ZH) 1.0f else 0.92f
            )
        }

        // 2. Strong non-Latin script check (Kana -> ja, Hangul -> ko, Greek -> el, Arabic -> ar)
        val scriptHit = ScriptLanguageResolver.detectByScript(clean)
        if (scriptHit != null) {
            val isTrad = scriptHit.code == "zh" && looksTraditionalChinese(clean)
            return Detection(
                baseCode = scriptHit.code,
                isTraditionalChinese = isTrad,
                confidence = scriptHit.confidence
            )
        }

        // 3. Respect explicit Latin language hint when user locked sourceLanguage
        if (
            configuredSource != CohereLanguage.AUTO &&
            !ScriptLanguageResolver.isPureLatinForNonLatinHint(clean, configuredSource)
        ) {
            return Detection(
                baseCode = configuredSource.code,
                isTraditionalChinese = configuredSource == CohereLanguage.ZH && looksTraditionalChinese(clean),
                confidence = 1.0f
            )
        }

        // 4. Score across the 9 supported Latin languages
        return detectLatinLanguage(clean)
    }

    internal fun detectLatinLanguage(text: String): Detection {
        val lower = text.lowercase(Locale.ROOT)
        val scores = HashMap<String, Float>(12)
        for (lang in LATIN_STOPWORDS.keys) {
            scores[lang] = 0f
        }

        for (ch in lower) {
            if (ch in VIETNAMESE_CHARS) scores["vi"] = (scores["vi"] ?: 0f) + 3.5f
            if (ch in POLISH_CHARS) scores["pl"] = (scores["pl"] ?: 0f) + 3.5f
            if (ch in GERMAN_CHARS) scores["de"] = (scores["de"] ?: 0f) + 2.5f
            if (ch in SPANISH_CHARS) scores["es"] = (scores["es"] ?: 0f) + 3.0f
            if (ch in PORTUGUESE_CHARS) scores["pt"] = (scores["pt"] ?: 0f) + 3.0f
            if (ch in FRENCH_CHARS) scores["fr"] = (scores["fr"] ?: 0f) + 2.2f
        }

        if (lower.contains("c'est") || lower.contains("j'ai") || lower.contains("n'est") || lower.contains("qu'")) {
            scores["fr"] = (scores["fr"] ?: 0f) + 3.0f
        }
        if (lower.contains("ij")) {
            scores["nl"] = (scores["nl"] ?: 0f) + 0.8f
        }

        val words = lower.split(WORD_SPLIT_REGEX).filter { it.isNotEmpty() }
        for (w in words) {
            for ((lang, stopSet) in LATIN_STOPWORDS) {
                if (w in stopSet) {
                    scores[lang] = (scores[lang] ?: 0f) + 1.5f
                }
            }
        }

        // Slight tie-breaker preference for English when no markers match
        scores["en"] = (scores["en"] ?: 0f) + 0.25f

        var bestLang = "en"
        var bestScore = -1f
        var secondScore = -1f
        for ((lang, sc) in scores) {
            if (sc > bestScore) {
                secondScore = bestScore
                bestScore = sc
                bestLang = lang
            } else if (sc > secondScore) {
                secondScore = sc
            }
        }

        val margin = (bestScore - secondScore).coerceAtLeast(0f)
        val conf = (0.55f + (margin / 8f).coerceAtMost(0.40f))
        return Detection(baseCode = bestLang, confidence = conf)
    }

    internal fun looksTraditionalChinese(text: String): Boolean {
        val toSimp = TraditionalToSimplifiedMap.toSimplified(text)
        val toTrad = OpenCcResourceLoader.toTraditional(text)
        // If converting to simplified changes more characters than converting to traditional, it's Traditional
        val diffFromSimp = countCharDiffs(text, toSimp)
        val diffFromTrad = countCharDiffs(text, toTrad)
        return diffFromSimp > 0 && diffFromSimp >= diffFromTrad
    }

    private fun countCharDiffs(a: String, b: String): Int {
        val n = minOf(a.length, b.length)
        var d = kotlin.math.abs(a.length - b.length)
        for (i in 0 until n) {
            if (a[i] != b[i]) d++
        }
        return d
    }
}

/**
 * Lightweight character-level Traditional -> Simplified mapper derived from bundled `opencc/STCharacters.txt`.
 * Ensures models trained primarily on Simplified Chinese (`M2M100 __zh__`) accurately encode Traditional Chinese input.
 */
object TraditionalToSimplifiedMap {
    private val map: Map<Int, Int> by lazy { loadReverseMap() }

    private fun loadReverseMap(): Map<Int, Int> {
        val stream = TraditionalToSimplifiedMap::class.java.classLoader
            .getResourceAsStream("opencc/STCharacters.txt")
            ?: return emptyMap()
        val simpSet = HashSet<Int>(8192)
        val pairs = ArrayList<Pair<Int, Int>>(8192)

        stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val keyStr = line.substring(0, tab).trim()
                if (keyStr.codePointCount(0, keyStr.length) != 1) continue
                val simpCp = keyStr.codePointAt(0)
                simpSet.add(simpCp)

                val targets = line.substring(tab + 1).trim().split(' ')
                for (t in targets) {
                    if (t.isNotEmpty() && t.codePointCount(0, t.length) == 1) {
                        val tradCp = t.codePointAt(0)
                        if (tradCp != simpCp) {
                            pairs.add(tradCp to simpCp)
                        }
                    }
                }
            }
        }

        val out = HashMap<Int, Int>(pairs.size)
        for ((tradCp, simpCp) in pairs) {
            // Do not overwrite characters that are valid standalone simplified characters
            if (tradCp !in simpSet && tradCp !in out) {
                out[tradCp] = simpCp
            }
        }
        return out
    }

    fun toSimplified(text: String): String {
        if (text.isEmpty()) return text
        val m = map
        if (m.isEmpty()) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            sb.appendCodePoint(m[cp] ?: cp)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }
}
