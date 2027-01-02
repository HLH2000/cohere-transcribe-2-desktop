import Foundation

/// A single user-defined hotword / terminology entry parsed from multi-line glossary text.
public struct GlossaryEntry: Equatable, Sendable {
    public let canonical: String
    public let aliases: [String]
    public let targetTerm: String?
    public let wrongTargets: [String]

    public init(
        canonical: String,
        aliases: [String] = [],
        targetTerm: String? = nil,
        wrongTargets: [String] = []
    ) {
        self.canonical = canonical
        self.aliases = aliases
        self.targetTerm = targetTerm
        self.wrongTargets = wrongTargets
    }
}

/// Cross-platform Glossary / Hotwords Biasing engine (Swift 5.0 port of `GlossaryBiasing.kt`).
public enum GlossaryBiasing {
    private static let maxPromptTerms = 24

    public static let presetVtuberAnime = """
    # VTuber / 動畫常用術語
    クライエント => クライアント -> 客戶端
    ホロライブ -> Hololive
    にじさんじ -> 彩虹社
    宝鐘マリン|宝钟玛琳 => 宝鐘マリン -> 寶鐘瑪琳
    スパチャ -> SC抖內
    推し活 -> 應援活動
    """

    public static let presetGaming = """
    # 遊戲術語
    ナーフ -> 削弱
    バフ -> 強化
    クールタイム -> 冷卻時間
    リポップ -> 重生
    ワンパン -> 一拳秒殺
    GG -> 精彩好局
    """

    public static let presetTechTerms = """
    # 技術 / 專有名詞
    wifi|wi-fi => Wi-Fi
    google meet => Google Meet
    三菱酸线肝|三磷酸线肝 => 三磷酸腺苷 -> ATP
    肾小熊囊 => 腎小球囊
    クライアント -> 客戶端
    オンデバイス -> 裝置端
    """

    public static let presetLiturgicalChant = """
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
    """

    public static func parse(_ raw: String) -> [GlossaryEntry] {
        guard !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return [] }
        var entries: [GlossaryEntry] = []
        for rawLine in raw.components(separatedBy: .newlines) {
            let trimmed = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty || trimmed.hasPrefix("#") || trimmed.hasPrefix("//") { continue }
            let normalizedLine = trimmed
                .replacingOccurrences(of: "＝>", with: "=>")
                .replacingOccurrences(of: "⇒", with: "=>")
                .replacingOccurrences(of: "→", with: "->")
                .replacingOccurrences(of: "｜", with: "|")
                .replacingOccurrences(of: "！", with: "!")

            if let arrowRange = normalizedLine.range(of: "=>") {
                let left = String(normalizedLine[..<arrowRange.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
                let right = String(normalizedLine[arrowRange.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
                let aliases = left.split(separator: "|")
                    .map { String($0).trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty }
                if let mapRange = right.range(of: "->") {
                    let canonical = String(right[..<mapRange.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
                    let (target, wrongs) = parseTargetAndWrongTargets(String(right[mapRange.upperBound...]))
                    if !canonical.isEmpty {
                        entries.append(GlossaryEntry(
                            canonical: canonical,
                            aliases: aliases.filter { $0 != canonical },
                            targetTerm: target,
                            wrongTargets: wrongs
                        ))
                    }
                } else if !right.isEmpty {
                    entries.append(GlossaryEntry(
                        canonical: right,
                        aliases: aliases.filter { $0 != right },
                        targetTerm: nil
                    ))
                }
            } else if let mapRange = normalizedLine.range(of: "->") {
                let canonical = String(normalizedLine[..<mapRange.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
                let (target, wrongs) = parseTargetAndWrongTargets(String(normalizedLine[mapRange.upperBound...]))
                if !canonical.isEmpty {
                    entries.append(GlossaryEntry(canonical: canonical, aliases: [], targetTerm: target, wrongTargets: wrongs))
                }
            } else if let eqRange = normalizedLine.range(of: "=") {
                let canonical = String(normalizedLine[..<eqRange.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
                let (target, wrongs) = parseTargetAndWrongTargets(String(normalizedLine[eqRange.upperBound...]))
                if !canonical.isEmpty {
                    entries.append(GlossaryEntry(canonical: canonical, aliases: [], targetTerm: target, wrongTargets: wrongs))
                }
            } else {
                entries.append(GlossaryEntry(canonical: normalizedLine, aliases: [], targetTerm: nil))
            }
        }
        return entries
    }

    private static func parseTargetAndWrongTargets(_ rawRight: String) -> (String?, [String]) {
        let trimmed = rawRight.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let bangRange = trimmed.range(of: "!") else {
            return (trimmed.isEmpty ? nil : trimmed, [])
        }
        let targetRaw = String(trimmed[..<bangRange.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
        let target: String? = targetRaw.isEmpty ? nil : targetRaw
        var seen = Set<String>()
        var wrongs: [String] = []
        for part in trimmed[bangRange.upperBound...].split(separator: "|") {
            let w = String(part).trimmingCharacters(in: .whitespacesAndNewlines)
            if !w.isEmpty && w != target && seen.insert(w).inserted {
                wrongs.append(w)
            }
        }
        return (target, wrongs)
    }

    public static func glossaryHash(_ entries: [GlossaryEntry]) -> String {
        guard !entries.isEmpty else { return "" }
        var h: UInt64 = 1125899906842597
        for e in entries {
            let target = e.targetTerm ?? ""
            let line = "\(e.canonical)\u{01}\(e.aliases.joined(separator: ","))\u{01}\(target)\u{01}\(e.wrongTargets.joined(separator: ","))\n"
            for u in line.utf16 {
                h = h &* 31 &+ UInt64(u)
            }
        }
        return String(h & 0xFFFFFFFFFFFF, radix: 16)
    }

    public static func applyAsrAlignment(text: String, entries: [GlossaryEntry]) -> String {
        guard !text.isEmpty, !entries.isEmpty else { return text }
        var result = text

        // Step 1: Exact alias replacement (longest alias first)
        var aliasPairs: [(String, String)] = []
        for e in entries {
            for alias in e.aliases {
                if !alias.isEmpty && alias != e.canonical {
                    aliasPairs.append((alias, e.canonical))
                }
            }
        }
        aliasPairs.sort { $0.0.count > $1.0.count }
        for (alias, canonical) in aliasPairs {
            result = replaceTerm(result, term: alias, replacement: canonical)
        }

        // Step 2a: Safe fuzzy Latin alignment (len >= 5 or hyphenated, Levenshtein <= 1)
        var latinCanonicals: [String] = []
        var seenLatin = Set<String>()
        for e in entries {
            let c = e.canonical
            if isPureLatinTerm(c) && (c.count >= 5 || c.contains("-")) && !seenLatin.contains(c) {
                seenLatin.insert(c)
                latinCanonicals.append(c)
            }
        }
        if !latinCanonicals.isEmpty {
            for canon in latinCanonicals {
                if canon.contains("-") {
                    let compact = canon.replacingOccurrences(of: "-", with: "")
                    if compact.count >= 4 {
                        result = replaceTerm(result, term: compact, replacement: canon)
                    }
                }
                result = replaceTerm(result, term: canon, replacement: canon)
            }
            if let tokenRegex = try? NSRegularExpression(pattern: "[A-Za-z0-9][A-Za-z0-9\\-']{3,}", options: []) {
                let ns = result as NSString
                let matches = tokenRegex.matches(in: result, options: [], range: NSRange(location: 0, length: ns.length))
                if !matches.isEmpty {
                    var rebuilt = result
                    for m in matches.reversed() {
                        let tok = ns.substring(with: m.range)
                        let lowerTok = tok.lowercased()
                        var replacement = tok
                        for canon in latinCanonicals {
                            if canon.contains(" ") { continue }
                            let lowerCanon = canon.lowercased()
                            if lowerTok == lowerCanon {
                                replacement = canon
                                break
                            }
                            if lowerCanon.count >= 5 && lowerTok.count >= 5 && abs(lowerTok.count - lowerCanon.count) <= 1 {
                                if levenshteinAtMostOne(lowerTok, lowerCanon) {
                                    replacement = canon
                                    break
                                }
                            }
                        }
                        if replacement != tok, let range = Range(m.range, in: rebuilt) {
                            rebuilt.replaceSubrange(range, with: replacement)
                        }
                    }
                    result = rebuilt
                }
            }
        }

        // Step 2b: Safe CJK / Katakana fuzzy alignment (len >= 3, same-length Hamming distance == 1)
        var cjkCanonicals: [String] = []
        var seenCjk = Set<String>()
        for e in entries {
            let c = e.canonical
            if !isPureLatinTerm(c) && c.count >= 3 && !c.contains(where: { $0.isWhitespace }) && !seenCjk.contains(c) {
                seenCjk.insert(c)
                cjkCanonicals.append(c)
            }
        }
        cjkCanonicals.sort { $0.count > $1.count }
        if !cjkCanonicals.isEmpty {
            result = applyCjkFuzzyWindow(result, canonicals: cjkCanonicals)
        }

        return result
    }

    public static func matchTranslationTerms(sourceText: String, entries: [GlossaryEntry]) -> [(String, String)] {
        guard !sourceText.isEmpty, !entries.isEmpty else { return [] }
        var matched: [(String, String)] = []
        var seen = Set<String>()
        for e in entries {
            guard let rawTarget = e.targetTerm else { continue }
            let target = rawTarget.trimmingCharacters(in: .whitespacesAndNewlines)
            if target.isEmpty || e.canonical.isEmpty { continue }
            let key = "\(e.canonical)\u{01}\(target)"
            if seen.contains(key) { continue }
            if containsTerm(sourceText, term: e.canonical) {
                seen.insert(key)
                matched.append((e.canonical, target))
                if matched.count >= maxPromptTerms { break }
            }
        }
        return matched
    }

    /// Official Tencent Hy-MT3 Terminology Intervention prompt template verified against
    /// `Tencent-Hunyuan/Hy-MT3/README_CN.md`.
    public static func buildHyMt3TerminologyPrompt(
        text: String,
        targetLangCode: String,
        englishTargetName: String,
        matchedTerms: [(String, String)]
    ) -> String {
        let code = targetLangCode.lowercased()
        let isZhTw = code == "zh-tw" || code == "zh-hant"
        let isZhCn = code == "zh-cn" || code == "zh-hans" || code == "zh"

        if matchedTerms.isEmpty {
            if isZhTw {
                return "将以下文本翻译为繁体中文，注意只需要输出翻译后的结果，不要额外解释：\n\n\(text)"
            }
            if isZhCn {
                return "将以下文本翻译为中文，注意只需要输出翻译后的结果，不要额外解释：\n\n\(text)"
            }
            return "Translate the following text into \(englishTargetName). Note that you should only output the translated result without any additional explanation:\n\n\(text)"
        }

        var out = ""
        if isZhTw || isZhCn {
            out += "参考下面的翻译：\n"
            for (src, tgt) in matchedTerms {
                out += "\(src) 翻译成 \(tgt)\n"
            }
            let tgtLabel = isZhTw ? "繁体中文" : "中文"
            out += "将以下文本翻译为\(tgtLabel)，注意只需要输出翻译后的结果，不要额外解释：\n\n\(text)"
        } else {
            out += "Reference the following translations:\n"
            for (src, tgt) in matchedTerms {
                out += "\(src) translates to \(tgt)\n"
            }
            out += "\nTranslate the following text into \(englishTargetName). Note that you must ONLY output the translated result without any additional explanation:\n\n\(text)"
        }
        return out
    }

    public static func buildLlmTerminologyHint(_ matchedTerms: [(String, String)]) -> String {
        guard !matchedTerms.isEmpty else { return "" }
        let pairs = matchedTerms.map { "\($0.0) -> \($0.1)" }.joined(separator: "; ")
        return "Use these exact term translations: \(pairs)."
    }

    public static func applyPostTranslationGlossary(
        sourceText: String,
        translatedText: String,
        entries: [GlossaryEntry]
    ) -> String {
        guard !translatedText.isEmpty, !entries.isEmpty else { return translatedText }
        var result = translatedText
        for e in entries {
            let trimmedTarget = e.targetTerm?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !trimmedTarget.isEmpty {
                if e.canonical != trimmedTarget && containsTerm(sourceText, term: e.canonical) && containsTerm(result, term: e.canonical) {
                    result = replaceTerm(result, term: e.canonical, replacement: trimmedTarget)
                }
                for alias in e.aliases {
                    if !alias.isEmpty && alias != trimmedTarget && containsTerm(result, term: alias) {
                        result = replaceTerm(result, term: alias, replacement: trimmedTarget)
                    }
                }
            } else {
                for alias in e.aliases {
                    if !alias.isEmpty && alias != e.canonical && containsTerm(result, term: alias) {
                        result = replaceTerm(result, term: alias, replacement: e.canonical)
                    }
                }
                if isPureLatinTerm(e.canonical) && containsTerm(result, term: e.canonical) {
                    result = replaceTerm(result, term: e.canonical, replacement: e.canonical)
                }
            }
        }
        return applyWrongTargetCorrections(sourceText: sourceText, text: result, entries: entries)
    }

    public static func preserveTargetTermsAfterOpenCc(
        sourceText: String,
        convertedText: String,
        entries: [GlossaryEntry],
        toTraditionalFn: (String) -> String
    ) -> String {
        guard !convertedText.isEmpty, !entries.isEmpty else { return convertedText }
        var result = convertedText
        for e in entries {
            guard let rawTarget = e.targetTerm else { continue }
            let target = rawTarget.trimmingCharacters(in: .whitespacesAndNewlines)
            if target.isEmpty || !containsTerm(sourceText, term: e.canonical) { continue }
            let openCcTarget = toTraditionalFn(target)
            if openCcTarget != target && result.contains(openCcTarget) {
                result = result.replacingOccurrences(of: openCcTarget, with: target)
            }
        }
        return applyWrongTargetCorrections(sourceText: sourceText, text: result, entries: entries)
    }

    private static func applyWrongTargetCorrections(
        sourceText: String,
        text: String,
        entries: [GlossaryEntry]
    ) -> String {
        guard !text.isEmpty, !sourceText.isEmpty, !entries.isEmpty else { return text }
        var result = text
        for e in entries {
            guard let rawTarget = e.targetTerm else { continue }
            let desired = rawTarget.trimmingCharacters(in: .whitespacesAndNewlines)
            if desired.isEmpty || e.wrongTargets.isEmpty { continue }
            let sourceHit = containsTerm(sourceText, term: e.canonical) ||
                e.aliases.contains { !$0.isEmpty && containsTerm(sourceText, term: $0) }
            guard sourceHit else { continue }
            for wrong in e.wrongTargets.sorted(by: { $0.count > $1.count }) {
                if !wrong.isEmpty && wrong != desired && containsTerm(result, term: wrong) {
                    result = replaceTerm(result, term: wrong, replacement: desired)
                }
            }
        }
        return result
    }

    private static func applyCjkFuzzyWindow(_ text: String, canonicals: [String]) -> String {
        let chars = Array(text)
        let canonArrays = canonicals.map { Array($0) }
        var out: [Character] = []
        out.reserveCapacity(chars.count)
        var i = 0
        while i < chars.count {
            var matched = false
            for idx in 0..<canonArrays.count {
                let canonChars = canonArrays[idx]
                let len = canonChars.count
                if i + len > chars.count { continue }
                var diff = 0
                var allCompatible = true
                for k in 0..<len {
                    let c = chars[i + k]
                    let t = canonChars[k]
                    guard let scalar = c.unicodeScalars.first, !c.isWhitespace, scalar.value >= 0x3000 else {
                        allCompatible = false
                        break
                    }
                    if c != t {
                        diff += 1
                        if diff > 1 { break }
                    }
                }
                if allCompatible && (diff == 0 || diff == 1) {
                    out.append(contentsOf: canonChars)
                    i += len
                    matched = true
                    break
                }
            }
            if !matched {
                out.append(chars[i])
                i += 1
            }
        }
        return String(out)
    }

    private static func containsTerm(_ text: String, term: String) -> Bool {
        guard !term.isEmpty, !text.isEmpty else { return false }
        if isPureLatinTerm(term) {
            let escaped = NSRegularExpression.escapedPattern(for: term)
            let pattern = "(?i)(?<![A-Za-z0-9])\(escaped)(?![A-Za-z0-9])"
            if let regex = try? NSRegularExpression(pattern: pattern, options: []) {
                let range = NSRange(location: 0, length: (text as NSString).length)
                return regex.firstMatch(in: text, options: [], range: range) != nil
            }
        }
        return text.contains(term)
    }

    private static func replaceTerm(_ text: String, term: String, replacement: String) -> String {
        guard !term.isEmpty, !text.isEmpty else { return text }
        if isPureLatinTerm(term) {
            let escaped = NSRegularExpression.escapedPattern(for: term)
            let pattern = "(?i)(?<![A-Za-z0-9])\(escaped)(?![A-Za-z0-9])"
            if let regex = try? NSRegularExpression(pattern: pattern, options: []) {
                let escapedRepl = NSRegularExpression.escapedTemplate(for: replacement)
                let range = NSRange(location: 0, length: (text as NSString).length)
                return regex.stringByReplacingMatches(in: text, options: [], range: range, withTemplate: escapedRepl)
            }
        }
        return text.replacingOccurrences(of: term, with: replacement)
    }

    private static func isPureLatinTerm(_ term: String) -> Bool {
        guard !term.isEmpty else { return false }
        var hasAlnum = false
        for s in term.unicodeScalars {
            if s.value >= 0x0080 { return false }
            if (s.value >= 0x41 && s.value <= 0x5A) || (s.value >= 0x61 && s.value <= 0x7A) || (s.value >= 0x30 && s.value <= 0x39) {
                hasAlnum = true
            }
        }
        return hasAlnum
    }

    private static func levenshteinAtMostOne(_ a: String, _ b: String) -> Bool {
        let aChars = Array(a)
        let bChars = Array(b)
        let lenA = aChars.count
        let lenB = bChars.count
        if abs(lenA - lenB) > 1 { return false }
        if lenA == lenB {
            var diffs = 0
            for i in 0..<lenA {
                if aChars[i] != bChars[i] {
                    diffs += 1
                    if diffs > 1 { return false }
                }
            }
            return diffs == 1
        }
        let shorter = lenA < lenB ? aChars : bChars
        let longer = lenA < lenB ? bChars : aChars
        var i = 0
        var j = 0
        var skipped = false
        while i < shorter.count && j < longer.count {
            if shorter[i] == longer[j] {
                i += 1
                j += 1
            } else if !skipped {
                skipped = true
                j += 1
            } else {
                return false
            }
        }
        return true
    }
}
