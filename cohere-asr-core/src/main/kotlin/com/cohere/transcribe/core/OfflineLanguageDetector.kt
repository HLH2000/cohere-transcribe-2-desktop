package com.cohere.transcribe.core

import java.io.InputStream
import java.util.Locale

/**
 * Pure-Kotlin offline source language detector for all 15 supported languages
 * (`zh-TW`, `zh-CN`, `en`, `ja`, `ko`, `fr`, `de`, `es`, `it`, `pt`, `nl`, `pl`, `el`, `vi`, `ar`).
 *
 * Replaces Google ML Kit Language Identification with zero native dependencies and sub-millisecond
 * latency across Android, Desktop (Windows/macOS/Linux), and JVM tests.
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
            "delle", "degli", "siamo", "questo", "questa", "anche", "come", "più",
            "molto", "grazie", "ciao", "hanno", "casa", "dove", "quando", "tutti",
            "essere", "abbiamo", "buongiorno", "chiesa", "città", "vaticano",
            "italia", "italiano", "italiana",
            "dio", "signore", "gesù", "gesu", "cristo", "padre", "figlio", "spirito",
            "santo", "santa", "madre", "pace", "prega", "noi", "voi", "del", "dello",
            "nel", "nello", "nella", "nei", "negli", "nelle", "al", "allo", "alla",
            "ai", "agli", "alle", "dal", "dalla", "sul", "sulla", "fratelli", "sorelle",
            "grazia", "piena", "vergine", "preghiera", "benedetta", "benedetto", "frutto",
            "tuo", "tua", "tuoi", "nostro", "nostra", "nostri", "nostre", "cieli",
            "peccatori", "adesso", "morte", "oggi", "così", "cosi", "sempre", "mondo",
            "vita", "amore", "cuore", "popolo", "popoli", "anno", "festa", "messa",
            "vangelo", "parola", "lode", "rendiamo", "chiediamo", "siete", "è", "sei",
            "mia", "mio", "tutto", "tutta", "tutte", "questi", "queste", "quella", "quello"
        ),
        "la" to setOf(
            "et", "in", "ad", "non", "est", "sunt", "qui", "quae", "quod", "cum",
            "per", "pro", "sed", "ut", "ex", "ab", "deus", "dei", "deo", "deum",
            "dominus", "domini", "domine", "dominum", "spiritus", "sanctus", "sancti",
            "sancta", "maria", "iesus", "jesus", "christus", "christe", "kyrie",
            "eleison", "amen", "alleluia", "miserere", "gloria", "pax", "pater",
            "filius", "caeli", "terra", "nobis", "meis", "tuam", "meam", "saecula",
            "saeculorum", "requiem", "dies", "irae", "agnus", "mundi", "peccata",
            "mater", "ora", "regina", "salve", "ave", "magnificat", "laudate",
            "benedicimus", "adoramus", "omnis", "ergo", "sum", "erat", "verbum",
            "principio", "semper", "tibi", "mihi", "eius", "suis", "hoc", "haec", "illa"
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

    private val LATIN_SUFFIXES = arrayOf("orum", "arum", "ibus", "ntur", "avit", "ebit", "saeclum")
    private val LATIN_SHORT_VERBAL_SUFFIXES = arrayOf("tur", "mur")
    private val WORD_SPLIT_REGEX = Regex("[^\\p{L}]+")

    fun detect(
        text: String,
        configuredSource: CohereLanguage,
        toTraditionalFn: ((String) -> String)? = null
    ): Detection {
        val clean = text.trim()
        if (clean.isEmpty()) {
            val fallback = if (configuredSource == CohereLanguage.AUTO) "en" else configuredSource.code
            return Detection(fallback, confidence = 0.5f)
        }

        // 1. Pure Chinese check (protects Japanese kanji sentences)
        if (ScriptLanguageResolver.isPureChineseCandidate(clean, configuredSource)) {
            val isTrad = looksTraditionalChinese(clean, toTraditionalFn)
            return Detection(
                baseCode = "zh",
                isTraditionalChinese = isTrad,
                confidence = if (configuredSource == CohereLanguage.ZH) 1.0f else 0.92f
            )
        }

        // 2. Strong non-Latin script check (Kana -> ja, Hangul -> ko, Greek -> el, Arabic -> ar)
        val scriptHit = ScriptLanguageResolver.detectByScript(clean)
        if (scriptHit != null) {
            val isTrad = scriptHit.code == "zh" && looksTraditionalChinese(clean, toTraditionalFn)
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
                isTraditionalChinese = configuredSource == CohereLanguage.ZH && looksTraditionalChinese(clean, toTraditionalFn),
                confidence = 1.0f
            )
        }

        // 4. Score across the 10 supported Latin-script languages (including Latin `la`)
        return detectLatinLanguage(clean)
    }

    fun detectLatinLanguage(text: String): Detection {
        val lower = text.lowercase(Locale.ROOT)
        val scores = HashMap<String, Float>(14)
        for (lang in LATIN_STOPWORDS.keys) {
            scores[lang] = 0f
        }

        var hasGermanUmlaut = false
        var hasFrEsPtMarker = false
        var hasItalianGrave = false
        for (ch in lower) {
            if (ch in VIETNAMESE_CHARS) scores["vi"] = (scores["vi"] ?: 0f) + 3.5f
            if (ch in POLISH_CHARS) scores["pl"] = (scores["pl"] ?: 0f) + 3.5f
            if (ch in GERMAN_CHARS) {
                scores["de"] = (scores["de"] ?: 0f) + 2.5f
                hasGermanUmlaut = true
            }
            if (ch in SPANISH_CHARS) {
                scores["es"] = (scores["es"] ?: 0f) + 3.0f
                hasFrEsPtMarker = true
            }
            if (ch in PORTUGUESE_CHARS) {
                scores["pt"] = (scores["pt"] ?: 0f) + 3.0f
                hasFrEsPtMarker = true
            }
            if (ch in FRENCH_CHARS) {
                scores["fr"] = (scores["fr"] ?: 0f) + 2.2f
                hasFrEsPtMarker = true
            }
            if (ch == 'ì' || ch == 'ò' || ch == 'à') {
                hasItalianGrave = true
            }
        }
        if (!hasFrEsPtMarker && hasItalianGrave) {
            scores["it"] = (scores["it"] ?: 0f) + 1.2f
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
            if (w.length >= 6 && LATIN_SUFFIXES.any { w.endsWith(it) }) {
                scores["la"] = (scores["la"] ?: 0f) + 1.4f
            } else if (w.length >= 6 && LATIN_SHORT_VERBAL_SUFFIXES.any { w.endsWith(it) }) {
                scores["la"] = (scores["la"] ?: 0f) + 1.4f
            }
            if (!hasGermanUmlaut && (w.contains("ae") || w.contains("oe")) && w.length >= 4 && !w.startsWith("ae") && w != "does" && w != "goes" && w != "shoes" && w != "people") {
                scores["la"] = (scores["la"] ?: 0f) + 0.8f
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

    fun looksTraditionalChinese(
        text: String,
        toTraditionalFn: ((String) -> String)? = null
    ): Boolean {
        val toSimp = TraditionalToSimplifiedMap.toSimplified(text)
        val diffFromSimp = countCharDiffs(text, toSimp)
        if (toTraditionalFn == null) {
            return diffFromSimp > 0
        }
        val toTrad = toTraditionalFn(text)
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
 * Lightweight character-level Traditional -> Simplified mapper derived from `opencc/STCharacters.txt`.
 * Can be initialized from either an Android asset [InputStream] via [initializeFromStream] or
 * automatically from classpath resource `opencc/STCharacters.txt` on Desktop / JVM.
 */
object TraditionalToSimplifiedMap {
    @Volatile
    private var loadedMap: Map<Int, Int>? = null

    fun initializeFromStream(stCharactersStream: InputStream) {
        if (loadedMap != null) return
        synchronized(this) {
            if (loadedMap != null) return
            loadedMap = parseReverseMap(stCharactersStream)
        }
    }

    private fun getMap(): Map<Int, Int> {
        loadedMap?.let { return it }
        synchronized(this) {
            loadedMap?.let { return it }
            val stream = TraditionalToSimplifiedMap::class.java.classLoader
                ?.getResourceAsStream("opencc/STCharacters.txt")
            val parsed = if (stream != null) {
                stream.use { parseReverseMap(it) }
            } else {
                FALLBACK_TRAD_TO_SIMP
            }
            loadedMap = parsed
            return parsed
        }
    }

    private fun parseReverseMap(stream: InputStream): Map<Int, Int> {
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
            if (tradCp !in simpSet && tradCp !in out) {
                out[tradCp] = simpCp
            }
        }
        return out
    }

    fun toSimplified(text: String): String {
        if (text.isEmpty()) return text
        val m = getMap()
        if (m.isEmpty()) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val mapped = m[cp] ?: cp
            sb.appendCodePoint(mapped)
            i += Character.charCount(cp)
        }
        return sb.toString()
    }

    private val FALLBACK_TRAD_TO_SIMP: Map<Int, Int> = mapOf(
        '讓'.code to '让'.code,
        '體'.code to '体'.code,
        '臺'.code to '台'.code,
        '灣'.code to '湾'.code,
        '這'.code to '这'.code,
        '們'.code to '们'.code,
        '時'.code to '时'.code,
        '說'.code to '说'.code,
        '譯'.code to '译'.code,
        '語'.code to '语'.code,
        '機'.code to '机'.code,
        '訊'.code to '讯'.code,
        '網'.code to '网'.code,
        '電'.code to '电'.code,
        '腦'.code to '脑'.code,
        '國'.code to '国'.code,
        '學'.code to '学'.code,
        '會'.code to '会'.code,
        '經'.code to '经'.code,
        '進'.code to '进'.code,
        '開'.code to '开'.code,
        '關'.code to '关'.code,
        '點'.code to '点'.code,
        '聽'.code to '听'.code,
        '寫'.code to '写'.code,
        '讀'.code to '读'.code,
        '氣'.code to '气'.code,
        '園'.code to '园'.code
    )
}
