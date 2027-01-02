package com.cohere.transcribe.core

import java.util.Locale
import kotlin.math.abs

/**
 * A single user-defined hotword / terminology entry parsed from multi-line glossary text.
 *
 * Supported formats (full-width `＝>`, `→`, `｜` are also accepted):
 * 1. `誤聽1|誤聽2 => 原文 -> 譯文` (ASR alias alignment + translation terminology pair)
 * 2. `誤聽1|誤聽2 => 正確詞` (ASR alias alignment + canonical hotword)
 * 3. `原文 -> 譯文` or `原文 = 譯文` (translation terminology pair + canonical hotword)
 * 4. `專有名詞` (pure hotword for canonical casing and safe fuzzy ASR alignment)
 */
data class GlossaryEntry(
    val canonical: String,
    val aliases: List<String> = emptyList(),
    val targetTerm: String? = null,
    val wrongTargets: List<String> = emptyList()
)

/**
 * Cross-platform Glossary / Hotwords Biasing engine providing:
 * - Multi-format user glossary parsing with deterministic cache hash
 * - ASR post-processing alignment (exact aliases + safe edit-distance <= 1 fuzzy matching)
 * - Official Tencent Hy-MT3 Terminology Intervention prompt formatting
 * - Concise LLM terminology hint formatting (TranslateGemma, Qwen3.5, Custom OpenAI API)
 * - Post-translation term enforcement & source-conditioned wrong-target correction for NMT engines
 */
object GlossaryBiasing {
    private const val MAX_PROMPT_TERMS = 24

    val PRESET_VTUBER_ANIME: String = """
        # VTuber / 動畫常用術語
        クライエント => クライアント -> 客戶端
        ホロライブ -> Hololive
        にじさんじ -> 彩虹社
        宝鐘マリン|宝钟玛琳 => 宝鐘マリン -> 寶鐘瑪琳
        スパチャ -> SC抖內
        推し活 -> 應援活動
    """.trimIndent()

    val PRESET_GAMING: String = """
        # 遊戲術語
        ナーフ -> 削弱
        バフ -> 強化
        クールタイム -> 冷卻時間
        リポップ -> 重生
        ワンパン -> 一拳秒殺
        GG -> 精彩好局
    """.trimIndent()

    val PRESET_TECH_TERMS: String = """
        # 技術 / 專有名詞
        wifi|wi-fi => Wi-Fi
        google meet => Google Meet
        三菱酸线肝|三磷酸线肝 => 三磷酸腺苷 -> ATP
        肾小熊囊 => 腎小球囊
        クライアント -> 客戶端
        オンデバイス -> 裝置端
    """.trimIndent()

    val PRESET_LITURGICAL_CHANT: String = """
        # 天主教聖歌 / 禮儀詞表
        Kyrie eleison -> 上主，求祢垂憐
        Christe eleison -> 基督，求祢垂憐
        Agnus Dei -> 天主的羔羊
        Sanctus -> 聖、聖、聖
        Hosanna -> 賀三納
        Alleluia -> 阿肋路亞
        Miserere -> 求主垂憐
        Requiem -> 安息彌撒
        Dies irae -> 震怒之日
        Ave Maria -> 萬福瑪利亞
        Salve Regina -> 又聖母經
        Magnificat -> 謝主曲
        Vaticano -> 梵蒂岡
        Cappella Sistina -> 西斯汀聖堂 ! 西斯廷教堂
        Gregorian -> 額我略聖歌
        Sistine Chapel -> 西斯汀聖堂 ! 西斯廷教堂
        # 梵蒂岡／教宗／義大利文禮儀專名（台灣天主教譯名）
        Papa Leone XIV -> 教宗良十四世 ! 教宗獅子十四世|教宗里昂十四世|教宗利奧十四世|獅子十四世|里昂十四世
        Leone XIV -> 良十四世 ! 獅子十四世|里昂十四世|利奧十四世
        Spirito Santo -> 聖神 ! 聖靈
        Angelus -> 三鐘經 ! 天使祈禱|天使經|安琪兒
        Santo Rosario -> 玫瑰經 ! 聖玫瑰|念珠
        Vergine Maria -> 童貞瑪利亞 ! 處女瑪麗亞|處女瑪利亞|童貞瑪麗亞
        Maria Santissima Madre di Dio -> 至聖天主之母瑪利亞 ! 上帝之母瑪利亞|至聖上帝之母
        Madre di Dio -> 天主之母 ! 上帝之母
        Piazza San Pietro -> 聖伯多祿廣場 ! 聖彼得廣場
        Basilica di San Pietro -> 聖伯多祿大殿 ! 聖彼得大教堂|聖彼得大殿
        Santa Casa di Loreto -> 洛雷托聖家堂 ! 洛雷托聖屋|洛雷托的聖屋
        Vergine Lauretana -> 洛雷托聖母 ! 勞雷塔納聖母
        Santa Messa -> 彌撒 ! 聖彌撒|神聖的彌撒
        Eucaristia -> 聖體聖事 ! 聖餐禮|感恩祭
        Giornata Mondiale della Pace -> 世界和平日
        Comunità di Sant'Egidio -> 聖艾智德團體 ! 聖埃吉迪奧社區|聖埃吉迪奧團體
        Regno dei Cieli -> 天國 ! 天堂王國
        Gesù Cristo -> 耶穌基督
        Urbi et Orbi -> 降福羅馬城及全世界
        Te Deum -> 謝主頌
    """.trimIndent()

    fun parse(raw: String): List<GlossaryEntry> {
        if (raw.isBlank()) return emptyList()
        val entries = ArrayList<GlossaryEntry>()
        for (rawLine in raw.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) continue
            val normalizedLine = trimmed
                .replace("＝>", "=>")
                .replace("⇒", "=>")
                .replace("→", "->")
                .replace("｜", "|")
                .replace("！", "!")

            if (normalizedLine.contains("=>")) {
                val left = normalizedLine.substringBefore("=>").trim()
                val right = normalizedLine.substringAfter("=>").trim()
                val aliases = left.split("|")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                if (right.contains("->")) {
                    val canonical = right.substringBefore("->").trim()
                    val (target, wrongTargets) = parseTargetAndWrongTargets(right.substringAfter("->"))
                    if (canonical.isNotEmpty()) {
                        entries.add(GlossaryEntry(canonical, aliases.filterNot { it == canonical }, target, wrongTargets))
                    }
                } else if (right.isNotEmpty()) {
                    entries.add(GlossaryEntry(right, aliases.filterNot { it == right }, null))
                }
            } else if (normalizedLine.contains("->")) {
                val canonical = normalizedLine.substringBefore("->").trim()
                val (target, wrongTargets) = parseTargetAndWrongTargets(normalizedLine.substringAfter("->"))
                if (canonical.isNotEmpty()) {
                    entries.add(GlossaryEntry(canonical, emptyList(), target, wrongTargets))
                }
            } else if (normalizedLine.contains("=")) {
                val canonical = normalizedLine.substringBefore("=").trim()
                val (target, wrongTargets) = parseTargetAndWrongTargets(normalizedLine.substringAfter("="))
                if (canonical.isNotEmpty()) {
                    entries.add(GlossaryEntry(canonical, emptyList(), target, wrongTargets))
                }
            } else {
                entries.add(GlossaryEntry(normalizedLine, emptyList(), null))
            }
        }
        return entries
    }

    private fun parseTargetAndWrongTargets(rawRight: String): Pair<String?, List<String>> {
        val trimmed = rawRight.trim()
        if (!trimmed.contains("!")) {
            return trimmed.ifEmpty { null } to emptyList()
        }
        val target = trimmed.substringBefore("!").trim().ifEmpty { null }
        val wrongs = trimmed.substringAfter("!")
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != target }
            .distinct()
        return target to wrongs
    }

    fun glossaryHash(entries: List<GlossaryEntry>): String {
        if (entries.isEmpty()) return ""
        var h = 1125899906842597L
        for (e in entries) {
            val line = "${e.canonical}\u0001${e.aliases.joinToString(",")}\u0001${e.targetTerm.orEmpty()}\u0001${e.wrongTargets.joinToString(",")}\n"
            for (ch in line) {
                h = 31L * h + ch.code.toLong()
            }
        }
        return java.lang.Long.toHexString(h and 0xFFFFFFFFFFFFL)
    }

    fun applyAsrAlignment(text: String, entries: List<GlossaryEntry>): String {
        if (text.isEmpty() || entries.isEmpty()) return text
        var result = text

        // Step 1: Exact alias replacement (longest alias first)
        val aliasPairs = ArrayList<Pair<String, String>>()
        for (e in entries) {
            for (alias in e.aliases) {
                if (alias.isNotEmpty() && alias != e.canonical) {
                    aliasPairs.add(alias to e.canonical)
                }
            }
        }
        aliasPairs.sortByDescending { it.first.length }
        for ((alias, canonical) in aliasPairs) {
            result = replaceTerm(result, alias, canonical)
        }

        // Step 2: Safe fuzzy alignment against canonical terms
        // 2a. Latin tokens (length >= 5, Levenshtein <= 1, case-insensitive canonical casing)
        val latinCanonicals = entries
            .map { it.canonical }
            .filter { isPureLatinTerm(it) && (it.length >= 5 || it.contains('-')) }
            .distinct()
        if (latinCanonicals.isNotEmpty()) {
            // Also normalize exact compact forms like "wifi" -> "Wi-Fi"
            for (canon in latinCanonicals) {
                if (canon.contains('-')) {
                    val compact = canon.replace("-", "")
                    if (compact.length >= 4) {
                        result = replaceTerm(result, compact, canon)
                    }
                }
                result = replaceTerm(result, canon, canon)
            }
            val tokenRegex = Regex("[A-Za-z0-9][A-Za-z0-9\\-']{3,}")
            result = tokenRegex.replace(result) { m ->
                val tok = m.value
                val lowerTok = tok.lowercase(Locale.ROOT)
                var replacement = tok
                for (canon in latinCanonicals) {
                    if (canon.contains(' ')) continue
                    val lowerCanon = canon.lowercase(Locale.ROOT)
                    if (lowerTok == lowerCanon) {
                        replacement = canon
                        break
                    }
                    if (lowerCanon.length >= 5 && lowerTok.length >= 5 && abs(lowerTok.length - lowerCanon.length) <= 1) {
                        if (levenshteinAtMostOne(lowerTok, lowerCanon)) {
                            replacement = canon
                            break
                        }
                    }
                }
                replacement
            }
        }

        // 2b. CJK / Katakana canonical terms (length >= 3, same-length Hamming distance == 1)
        val cjkCanonicals = entries
            .map { it.canonical }
            .filter { !isPureLatinTerm(it) && it.length >= 3 && it.none { c -> c.isWhitespace() } }
            .distinct()
            .sortedByDescending { it.length }
        if (cjkCanonicals.isNotEmpty()) {
            result = applyCjkFuzzyWindow(result, cjkCanonicals)
        }

        return result
    }

    fun matchTranslationTerms(sourceText: String, entries: List<GlossaryEntry>): List<Pair<String, String>> {
        if (sourceText.isEmpty() || entries.isEmpty()) return emptyList()
        val matched = ArrayList<Pair<String, String>>()
        val seen = HashSet<String>()
        for (e in entries) {
            val target = e.targetTerm?.trim().orEmpty()
            if (target.isEmpty() || e.canonical.isEmpty()) continue
            val key = "${e.canonical}\u0001$target"
            if (key in seen) continue
            if (containsTerm(sourceText, e.canonical)) {
                seen.add(key)
                matched.add(e.canonical to target)
                if (matched.size >= MAX_PROMPT_TERMS) break
            }
        }
        return matched
    }

    /**
     * Official Tencent Hy-MT3 Terminology Intervention prompt template verified against
     * `Tencent-Hunyuan/Hy-MT3/README_CN.md`.
     */
    fun buildHyMt3TerminologyPrompt(
        text: String,
        targetLangCode: String,
        englishTargetName: String,
        matchedTerms: List<Pair<String, String>>
    ): String {
        val code = targetLangCode.lowercase(Locale.ROOT)
        val isZhTw = code == "zh-tw" || code == "zh-hant"
        val isZhCn = code == "zh-cn" || code == "zh-hans" || code == "zh"

        if (matchedTerms.isEmpty()) {
            return when {
                isZhTw -> "将以下文本翻译为繁体中文，注意只需要输出翻译后的结果，不要额外解释：\n\n$text"
                isZhCn -> "将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\n$text"
                else -> "Translate the following text into $englishTargetName. Note that you should only output the translated result without any additional explanation:\n\n$text"
            }
        }

        val sb = StringBuilder()
        if (isZhTw || isZhCn) {
            sb.append("参考下面的翻译：\n")
            for ((src, tgt) in matchedTerms) {
                sb.append(src).append(" 翻译成 ").append(tgt).append('\n')
            }
            val tgtLabel = if (isZhTw) "繁体中文" else "中文"
            sb.append("将以下文本翻译为").append(tgtLabel)
                .append("，注意只需要输出翻译后的结果，不要额外解释：\n\n")
                .append(text)
        } else {
            sb.append("Reference the following translations:\n")
            for ((src, tgt) in matchedTerms) {
                sb.append(src).append(" translates to ").append(tgt).append('\n')
            }
            sb.append("\nTranslate the following text into ").append(englishTargetName)
                .append(". Note that you must ONLY output the translated result without any additional explanation:\n\n")
                .append(text)
        }
        return sb.toString()
    }

    fun buildLlmTerminologyHint(matchedTerms: List<Pair<String, String>>): String {
        if (matchedTerms.isEmpty()) return ""
        val pairs = matchedTerms.joinToString("; ") { "${it.first} -> ${it.second}" }
        return "Use these exact term translations: $pairs."
    }

    fun applyPostTranslationGlossary(
        sourceText: String,
        translatedText: String,
        entries: List<GlossaryEntry>
    ): String {
        if (translatedText.isEmpty() || entries.isEmpty()) return translatedText
        var result = translatedText
        for (e in entries) {
            val desired = e.targetTerm?.trim().takeIf { !it.isNullOrEmpty() }
            if (desired != null) {
                if (e.canonical != desired && containsTerm(sourceText, e.canonical) && containsTerm(result, e.canonical)) {
                    result = replaceTerm(result, e.canonical, desired)
                }
                for (alias in e.aliases) {
                    if (alias.isNotEmpty() && alias != desired && containsTerm(result, alias)) {
                        result = replaceTerm(result, alias, desired)
                    }
                }
            } else {
                // Pure hotword: fix leaked aliases and enforce canonical Latin casing
                for (alias in e.aliases) {
                    if (alias.isNotEmpty() && alias != e.canonical && containsTerm(result, alias)) {
                        result = replaceTerm(result, alias, e.canonical)
                    }
                }
                if (isPureLatinTerm(e.canonical) && containsTerm(result, e.canonical)) {
                    result = replaceTerm(result, e.canonical, e.canonical)
                }
            }
        }
        return applyWrongTargetCorrections(sourceText, result, entries)
    }

    /**
     * Re-applies explicit user `targetTerm` values verbatim after OpenCC conversion so a user's
     * chosen Traditional/custom spelling is never altered, and runs source-conditioned wrong-target
     * corrections (e.g. `Spirito Santo` + `聖靈` -> `聖神`).
     */
    fun preserveTargetTermsAfterOpenCc(
        sourceText: String,
        convertedText: String,
        entries: List<GlossaryEntry>,
        toTraditionalFn: (String) -> String
    ): String {
        if (convertedText.isEmpty() || entries.isEmpty()) return convertedText
        var result = convertedText
        for (e in entries) {
            val target = e.targetTerm?.trim().orEmpty()
            if (target.isEmpty() || !containsTerm(sourceText, e.canonical)) continue
            val openCcTarget = toTraditionalFn(target)
            if (openCcTarget != target && result.contains(openCcTarget)) {
                result = result.replace(openCcTarget, target)
            }
        }
        return applyWrongTargetCorrections(sourceText, result, entries)
    }

    private fun applyWrongTargetCorrections(
        sourceText: String,
        text: String,
        entries: List<GlossaryEntry>
    ): String {
        if (text.isEmpty() || sourceText.isEmpty() || entries.isEmpty()) return text
        var result = text
        for (e in entries) {
            val desired = e.targetTerm?.trim().takeIf { !it.isNullOrEmpty() } ?: continue
            if (e.wrongTargets.isEmpty()) continue
            val sourceHit = containsTerm(sourceText, e.canonical) ||
                e.aliases.any { it.isNotEmpty() && containsTerm(sourceText, it) }
            if (!sourceHit) continue
            for (wrong in e.wrongTargets.sortedByDescending { it.length }) {
                if (wrong.isNotEmpty() && wrong != desired && containsTerm(result, wrong)) {
                    result = replaceTerm(result, wrong, desired)
                }
            }
        }
        return result
    }

    private fun applyCjkFuzzyWindow(text: String, canonicals: List<String>): String {
        val chars = text.toCharArray()
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < chars.size) {
            var matched = false
            for (canon in canonicals) {
                val len = canon.length
                if (i + len > chars.size) continue
                var diff = 0
                var allCompatibleScript = true
                for (k in 0 until len) {
                    val c = chars[i + k]
                    val t = canon[k]
                    if (c.isWhitespace() || c.code < 0x3000) {
                        allCompatibleScript = false
                        break
                    }
                    if (c != t) {
                        diff++
                        if (diff > 1) break
                    }
                }
                if (allCompatibleScript && diff == 1) {
                    sb.append(canon)
                    i += len
                    matched = true
                    break
                } else if (allCompatibleScript && diff == 0) {
                    sb.append(canon)
                    i += len
                    matched = true
                    break
                }
            }
            if (!matched) {
                sb.append(chars[i])
                i++
            }
        }
        return sb.toString()
    }

    private fun containsTerm(text: String, term: String): Boolean {
        if (term.isEmpty() || text.isEmpty()) return false
        return if (isPureLatinTerm(term)) {
            val regex = Regex("(?i)(?<![A-Za-z0-9])${Regex.escape(term)}(?![A-Za-z0-9])")
            regex.containsMatchIn(text)
        } else {
            text.contains(term)
        }
    }

    private fun replaceTerm(text: String, term: String, replacement: String): String {
        if (term.isEmpty() || text.isEmpty()) return text
        return if (isPureLatinTerm(term)) {
            val regex = Regex("(?i)(?<![A-Za-z0-9])${Regex.escape(term)}(?![A-Za-z0-9])")
            regex.replace(text) { replacement }
        } else {
            text.replace(term, replacement)
        }
    }

    private fun isPureLatinTerm(term: String): Boolean {
        if (term.isEmpty()) return false
        return term.all { it.code < 0x0080 } && term.any { it.isLetterOrDigit() }
    }

    private fun levenshteinAtMostOne(a: String, b: String): Boolean {
        val lenA = a.length
        val lenB = b.length
        if (abs(lenA - lenB) > 1) return false
        if (lenA == lenB) {
            var diffs = 0
            for (i in 0 until lenA) {
                if (a[i] != b[i]) {
                    diffs++
                    if (diffs > 1) return false
                }
            }
            return diffs == 1
        }
        val shorter = if (lenA < lenB) a else b
        val longer = if (lenA < lenB) b else a
        var i = 0
        var j = 0
        var skipped = false
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++
                j++
            } else if (!skipped) {
                skipped = true
                j++
            } else {
                return false
            }
        }
        return true
    }
}
