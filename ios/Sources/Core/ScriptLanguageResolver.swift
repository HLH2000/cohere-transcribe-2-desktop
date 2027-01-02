import Foundation

public struct LanguageCandidate: Equatable, Sendable {
    public let tag: String
    public let confidence: Float

    public init(tag: String, confidence: Float) {
        self.tag = tag
        self.confidence = confidence
    }
}

public struct ResolvedLanguage: Equatable, Sendable {
    public let code: String
    public let confidence: Float

    public init(code: String, confidence: Float) {
        self.code = code
        self.confidence = confidence
    }
}

public struct ScriptRun: Equatable, Sendable {
    public let text: String
    public let isLatin: Bool

    public init(text: String, isLatin: Bool) {
        self.text = text
        self.isLatin = isLatin
    }
}

/// Script-first language resolver mirroring `ScriptLanguageResolver.kt`.
public enum ScriptLanguageResolver {
    private static let supportedBaseCodes: Set<String> = Set(
        CohereLanguage.allCases.filter { $0 != .auto }.map { $0.code }
    )

    private static let vietnameseChars: Set<Unicode.Scalar> = Set(
        "đĐăĂơƠưƯắằẳẵặẮẰẲẴẶấầẩẫậẤẦẨẪẬếềểễệẾỀỂỄỆốồổỗộỐỒỔỖỘớờởỡợỚỜỞỠỢứừửữựỨỪỬỮỰỳỷỹỵỲỶỸỴ".unicodeScalars
    )
    private static let germanChars: Set<Unicode.Scalar> = Set("äöüßÄÖÜ".unicodeScalars)
    private static let spanishChars: Set<Unicode.Scalar> = Set("ñÑ¿¡".unicodeScalars)
    private static let frenchChars: Set<Unicode.Scalar> = Set("çÇœŒ".unicodeScalars)
    private static let portugueseChars: Set<Unicode.Scalar> = Set("ãõÃÕ".unicodeScalars)
    private static let polishChars: Set<Unicode.Scalar> = Set("ąćęłńóśźżĄĆĘŁŃÓŚŹŻ".unicodeScalars)
    private static let jaLeadingParticles: Set<Character> = Set("はがをのにへでもと")

    private static let nonLatinHintSet: Set<CohereLanguage> = [.ja, .zh, .ko, .ar, .el]
    private static let multiSpaceRegex = try! NSRegularExpression(pattern: "[^\\S\\r\\n]{2,}", options: [])

    public static func containsKana(_ text: String) -> Bool { text.unicodeScalars.contains(where: isKana) }
    public static func containsHangul(_ text: String) -> Bool { text.unicodeScalars.contains(where: isHangul) }
    public static func containsArabic(_ text: String) -> Bool { text.unicodeScalars.contains(where: isArabic) }
    public static func containsGreek(_ text: String) -> Bool { text.unicodeScalars.contains(where: isGreek) }
    public static func containsCjk(_ text: String) -> Bool { text.unicodeScalars.contains(where: isCjk) }

    public static func isPureChineseCandidate(_ text: String, sourceHint: CohereLanguage) -> Bool {
        return containsCjk(text) &&
            !containsKana(text) &&
            !containsHangul(text) &&
            sourceHint != .ja &&
            sourceHint != .ko
    }

    public static func detectStrongScriptOverride(_ text: String, hint: CohereLanguage) -> ResolvedLanguage? {
        var kana = 0
        var hangul = 0
        var arabic = 0
        var greek = 0
        var vi = 0

        for s in text.unicodeScalars {
            if isKana(s) { kana += 1 }
            else if isHangul(s) { hangul += 1 }
            else if isArabic(s) { arabic += 1 }
            else if isGreek(s) { greek += 1 }
            else if vietnameseChars.contains(s) { vi += 1 }
        }

        if kana >= 1 && hint != .ja { return ResolvedLanguage(code: "ja", confidence: 0.98) }
        if hangul >= 1 && hint != .ko { return ResolvedLanguage(code: "ko", confidence: 0.98) }
        if arabic >= 2 && hint != .ar { return ResolvedLanguage(code: "ar", confidence: 0.95) }
        if greek >= 2 && hint != .el { return ResolvedLanguage(code: "el", confidence: 0.95) }
        if vi >= 2 && hint != .vi { return ResolvedLanguage(code: "vi", confidence: 0.95) }
        return nil
    }

    public static func isPureLatinForNonLatinHint(_ text: String, hint: CohereLanguage) -> Bool {
        guard nonLatinHintSet.contains(hint) else { return false }
        if containsCjk(text) || containsKana(text) || containsHangul(text) || containsArabic(text) || containsGreek(text) {
            return false
        }
        var asciiLetters = 0
        for s in text.unicodeScalars where isAsciiLetter(s) {
            asciiLetters += 1
            if asciiLetters >= 3 { return true }
        }
        return false
    }

    public static func detectByScript(_ text: String) -> ResolvedLanguage? {
        var hasKana = false
        var hasHangul = false
        var hasArabic = false
        var hasGreek = false
        var hasVi = false

        for s in text.unicodeScalars {
            if isKana(s) { hasKana = true }
            else if isHangul(s) { hasHangul = true }
            else if isArabic(s) { hasArabic = true }
            else if isGreek(s) { hasGreek = true }
            else if vietnameseChars.contains(s) { hasVi = true }
        }

        if hasKana { return ResolvedLanguage(code: "ja", confidence: 0.98) }
        if hasHangul { return ResolvedLanguage(code: "ko", confidence: 0.98) }
        if hasArabic { return ResolvedLanguage(code: "ar", confidence: 0.95) }
        if hasGreek { return ResolvedLanguage(code: "el", confidence: 0.95) }
        if hasVi { return ResolvedLanguage(code: "vi", confidence: 0.95) }
        return nil
    }

    public static func resolve(
        text: String,
        hint: CohereLanguage,
        candidates: [LanguageCandidate]
    ) -> ResolvedLanguage {
        if let override = detectStrongScriptOverride(text, hint: hint) {
            return override
        }
        if hint != .auto && !isPureLatinForNonLatinHint(text, hint: hint) {
            return ResolvedLanguage(code: hint.code, confidence: 1.0)
        }
        if let byScript = detectByScript(text) {
            return byScript
        }

        let valid = candidates.compactMap { cand -> ResolvedLanguage? in
            let t = cand.tag.trimmingCharacters(in: .whitespacesAndNewlines)
            if t.isEmpty || t.caseInsensitiveCompare("und") == .orderedSame || t.lowercased().contains("-latn") {
                return nil
            }
            let base = t.split(separator: "-", maxSplits: 1).first.map(String.init)?.lowercased() ?? ""
            guard !base.isEmpty else { return nil }
            return ResolvedLanguage(code: base, confidence: min(1.0, max(0.0, cand.confidence)))
        }

        if containsCjk(text) {
            let topCjk = valid.first(where: { $0.code == "ja" || $0.code == "zh" || $0.code == "cmn" })
            if let top = topCjk, top.code == "ja", top.confidence >= 0.55 {
                return ResolvedLanguage(code: "ja", confidence: top.confidence)
            }
            return ResolvedLanguage(code: "zh", confidence: 0.85)
        }

        if !valid.isEmpty {
            let maxConf = valid.map(\.confidence).max() ?? 0
            if let bestSupported = valid
                .filter({ supportedBaseCodes.contains($0.code) && $0.confidence >= maxConf - 0.05 })
                .max(by: { $0.confidence < $1.confidence }) {
                return bestSupported
            }
            if let best = valid.max(by: { $0.confidence < $1.confidence }) {
                return best
            }
        }

        return detectEuropeanDiacritics(text) ?? ResolvedLanguage(code: "en", confidence: 0.55)
    }

    public static func normalizeForTranslation(_ text: String) -> String {
        let scalars = Array(text.unicodeScalars)
        guard scalars.count >= 2 else { return text }
        var out = String.UnicodeScalarView()
        out.reserveCapacity(scalars.count + 8)
        for i in 0..<scalars.count {
            let ch = scalars[i]
            if i > 0 {
                let prev = scalars[i - 1]
                let needSpace = (isAsciiLetter(prev) && isEastAsianScript(ch)) ||
                    (isEastAsianScript(prev) && isAsciiLetter(ch))
                if needSpace {
                    out.append(" ")
                }
            }
            out.append(ch)
        }
        let joined = String(out)
        let range = NSRange(location: 0, length: (joined as NSString).length)
        return multiSpaceRegex
            .stringByReplacingMatches(in: joined, options: [], range: range, withTemplate: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func countLeakedSourceScriptChars(
        sourceText: String,
        translatedText: String,
        tgtCode: String
    ) -> Int {
        let tgtBase = normalizeBaseLang(tgtCode)
        var leaked = 0
        if tgtBase != "ja" && containsKana(sourceText) {
            leaked += translatedText.unicodeScalars.filter(isKana).count
        }
        if tgtBase != "ko" && containsHangul(sourceText) {
            leaked += translatedText.unicodeScalars.filter(isHangul).count
        }
        if tgtBase != "ar" && containsArabic(sourceText) {
            leaked += translatedText.unicodeScalars.filter(isArabic).count
        }
        if tgtBase != "el" && containsGreek(sourceText) {
            leaked += translatedText.unicodeScalars.filter(isGreek).count
        }
        if tgtBase != "zh" && tgtBase != "ja" && containsCjk(sourceText) {
            leaked += translatedText.unicodeScalars.filter(isCjk).count
        }
        return leaked
    }

    public static func letterDigitSkeleton(_ text: String) -> String {
        var out = String.UnicodeScalarView()
        for s in text.unicodeScalars where CharacterSet.alphanumerics.contains(s) {
            for low in String(s).lowercased().unicodeScalars {
                out.append(low)
            }
        }
        return String(out)
    }

    public static func hasTargetScript(_ text: String, tgtCode: String) -> Bool {
        switch normalizeBaseLang(tgtCode) {
        case "zh": return containsCjk(text)
        case "ja": return containsKana(text) || containsCjk(text)
        case "ko": return containsHangul(text)
        case "ar": return containsArabic(text)
        case "el": return containsGreek(text)
        default: return text.unicodeScalars.contains(where: { CharacterSet.letters.contains($0) })
        }
    }

    public static func looksUntranslated(
        sourceText: String,
        translatedText: String,
        srcCode: String,
        tgtCode: String
    ) -> Bool {
        let srcBase = normalizeBaseLang(srcCode)
        let tgtBase = normalizeBaseLang(tgtCode)
        if srcBase == tgtBase { return false }
        let trimmedOut = translatedText.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmedOut.isEmpty { return true }
        let trimmedSrc = sourceText.trimmingCharacters(in: .whitespacesAndNewlines)
        let srcHasLetter = trimmedSrc.unicodeScalars.contains(where: { CharacterSet.letters.contains($0) })
        if trimmedOut.caseInsensitiveCompare(trimmedSrc) == .orderedSame && srcHasLetter {
            return true
        }
        if srcHasLetter {
            let srcSkel = letterDigitSkeleton(trimmedSrc)
            let outSkel = letterDigitSkeleton(trimmedOut)
            if !srcSkel.isEmpty && srcSkel == outSkel {
                return true
            }
        }
        if tgtBase != "ja" && containsKana(trimmedSrc) && containsKana(trimmedOut) { return true }
        if tgtBase != "ko" && containsHangul(trimmedSrc) && containsHangul(trimmedOut) { return true }
        if tgtBase != "ar" && containsArabic(trimmedSrc) && containsArabic(trimmedOut) { return true }
        if tgtBase != "el" && containsGreek(trimmedSrc) && containsGreek(trimmedOut) { return true }
        if tgtBase != "zh" && tgtBase != "ja" && containsCjk(trimmedSrc) {
            let outCjkCount = trimmedOut.unicodeScalars.filter(isCjk).count
            let outLetterCount = trimmedOut.unicodeScalars.filter { CharacterSet.letters.contains($0) }.count
            if outCjkCount >= 2 || (outCjkCount > 0 && outCjkCount * 2 >= outLetterCount) {
                return true
            }
        }
        if ["zh", "ja", "ko", "ar", "el"].contains(tgtBase) {
            let srcLatin = trimmedSrc.unicodeScalars.filter(isAsciiLetter).count
            let outLatin = trimmedOut.unicodeScalars.filter(isAsciiLetter).count
            if srcLatin >= 2 && !hasTargetScript(trimmedOut, tgtCode: tgtBase) && outLatin >= 2 && outLatin * 2 >= srcLatin {
                return true
            }
        }
        return false
    }

    public static func stripLeadingJapaneseTopicParticle(_ text: String) -> String {
        let trimmedStart = String(text.drop(while: { $0.isWhitespace }))
        guard let first = trimmedStart.first, jaLeadingParticles.contains(first) else { return text }
        let remainder = String(trimmedStart.dropFirst().drop(while: { $0.isWhitespace }))
        let jaChars = remainder.unicodeScalars.filter { isKana($0) || isCjk($0) }.count
        return jaChars >= 2 ? remainder : text
    }

    public static func splitForHttpChunks(_ text: String, maxChars: Int = 280) -> [String] {
        let limitSize = max(1, maxChars)
        let chars = Array(text)
        if chars.count <= limitSize { return [text] }
        var chunks: [String] = []
        var start = 0
        while start < chars.count {
            let remaining = chars.count - start
            if remaining <= limitSize {
                chunks.append(String(chars[start...]))
                break
            }
            let limit = start + limitSize
            let splitEnd = findBestChunkEnd(chars, start: start, limit: limit)
            chunks.append(String(chars[start..<splitEnd]))
            start = splitEnd
        }
        return chunks
    }

    private static func findBestChunkEnd(_ chars: [Character], start: Int, limit: Int) -> Int {
        for i in stride(from: limit - 1, through: start, by: -1) where chars[i] == "\n" {
            return i + 1
        }
        for i in stride(from: limit - 1, through: start, by: -1) {
            let ch = chars[i]
            if ch == "。" || ch == "！" || ch == "？" { return i + 1 }
            if (ch == "." || ch == "!" || ch == "?") && i + 1 < chars.count && chars[i + 1] == " " {
                return (i + 2 <= limit) ? (i + 2) : (i + 1)
            }
        }
        for i in stride(from: limit - 1, through: start, by: -1) {
            let ch = chars[i]
            if ch == "、" { return i + 1 }
            if ch == "," && i + 1 < chars.count && chars[i + 1] == " " {
                return (i + 2 <= limit) ? (i + 2) : (i + 1)
            }
        }
        for i in stride(from: limit - 1, through: start, by: -1) where chars[i] == " " {
            return i + 1
        }
        return limit
    }

    private static func normalizeBaseLang(_ code: String) -> String {
        let base = code.lowercased().split(separator: "-", maxSplits: 1).first.map(String.init) ?? ""
        return base == "cmn" ? "zh" : base
    }

    private static func isAsciiLetter(_ s: Unicode.Scalar) -> Bool {
        (s.value >= 0x61 && s.value <= 0x7A) || (s.value >= 0x41 && s.value <= 0x5A)
    }

    private static func isKana(_ s: Unicode.Scalar) -> Bool {
        let v = s.value
        return (v >= 0x3040 && v <= 0x309F) || (v >= 0x30A0 && v <= 0x30FF) || (v >= 0xFF66 && v <= 0xFF9F)
    }

    private static func isHangul(_ s: Unicode.Scalar) -> Bool {
        let v = s.value
        return (v >= 0xAC00 && v <= 0xD7AF) || (v >= 0x1100 && v <= 0x11FF) || (v >= 0x3130 && v <= 0x318F)
    }

    private static func isArabic(_ s: Unicode.Scalar) -> Bool {
        let v = s.value
        return (v >= 0x0600 && v <= 0x06FF) || (v >= 0x0750 && v <= 0x077F)
    }

    private static func isGreek(_ s: Unicode.Scalar) -> Bool {
        let v = s.value
        return (v >= 0x0370 && v <= 0x03FF) || (v >= 0x1F00 && v <= 0x1FFF)
    }

    private static func isCjk(_ s: Unicode.Scalar) -> Bool {
        s.value >= 0x4E00 && s.value <= 0x9FFF
    }

    private static func isEastAsianScript(_ s: Unicode.Scalar) -> Bool {
        isCjk(s) || isKana(s) || isHangul(s)
    }

    private static let latinStopwords: Set<String> = [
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
    ]
    private static let italianStopwords: Set<String> = [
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
    ]
    private static let englishStopwords: Set<String> = [
        "the", "and", "you", "that", "this", "have", "for", "not", "with", "are",
        "from", "what", "about", "would", "there", "their", "your", "will", "can",
        "they", "how", "today", "where", "when", "we", "is", "it", "was", "been"
    ]
    private static let frenchStopwords: Set<String> = [
        "je", "tu", "il", "elle", "nous", "vous", "ils", "les", "des", "une",
        "est", "pas", "pour", "dans", "avec", "mais", "sur", "sont", "cette",
        "tout", "bien", "bonjour", "merci", "être", "avoir", "très", "comme"
    ]
    private static let germanStopwords: Set<String> = [
        "ich", "du", "er", "sie", "wir", "ihr", "und", "das", "ist", "nicht",
        "mit", "auf", "für", "aber", "haben", "sind", "ein", "eine", "wie",
        "kann", "guten", "morgen", "danke", "bitte", "auch", "noch", "werden"
    ]
    private static let spanishStopwords: Set<String> = [
        "el", "la", "los", "las", "del", "una", "por", "para", "con", "pero",
        "como", "está", "muy", "hola", "gracias", "qué", "este", "esta", "son",
        "todo", "nos", "más", "hay", "tiene", "buenos", "días", "donde"
    ]
    private static let latinSuffixes = ["orum", "arum", "ibus", "ntur", "avit", "ebit", "saeclum", "tur", "mur"]

    public static func looksLikeLatin(_ text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 4 else { return false }
        if containsCjk(trimmed) || containsKana(trimmed) || containsHangul(trimmed) || containsArabic(trimmed) || containsGreek(trimmed) {
            return false
        }
        let lower = trimmed.lowercased()
        if lower.unicodeScalars.contains(where: { vietnameseChars.contains($0) || polishChars.contains($0) || spanishChars.contains($0) || portugueseChars.contains($0) || frenchChars.contains($0) }) {
            return false
        }
        let hasGermanUmlaut = lower.unicodeScalars.contains(where: { germanChars.contains($0) })
        if hasGermanUmlaut { return false }

        var laScore: Float = 0
        var itScore: Float = 0
        var enScore: Float = 0.25
        var frScore: Float = 0
        var deScore: Float = 0
        var esScore: Float = 0

        if lower.contains("ì") || lower.contains("ò") || lower.contains("à") {
            itScore += 1.2
        }

        let words = lower.split(whereSeparator: { !$0.isLetter }).map(String.init)
        guard !words.isEmpty else { return false }
        for w in words {
            if latinStopwords.contains(w) { laScore += 1.5 }
            if italianStopwords.contains(w) { itScore += 1.5 }
            if englishStopwords.contains(w) { enScore += 1.5 }
            if frenchStopwords.contains(w) { frScore += 1.5 }
            if germanStopwords.contains(w) { deScore += 1.5 }
            if spanishStopwords.contains(w) { esScore += 1.5 }
            if w.count >= 6 && latinSuffixes.contains(where: { w.hasSuffix($0) }) {
                laScore += 1.4
            }
            if (w.contains("ae") || w.contains("oe")) && w.count >= 4 && !w.hasPrefix("ae") && w != "does" && w != "goes" && w != "shoes" && w != "people" {
                laScore += 0.8
            }
        }
        let bestOther = max(itScore, enScore, frScore, deScore, esScore)
        return laScore >= 1.5 && laScore > bestOther
    }

    private static func detectEuropeanDiacritics(_ text: String) -> ResolvedLanguage? {
        if text.unicodeScalars.contains(where: { germanChars.contains($0) }) { return ResolvedLanguage(code: "de", confidence: 0.70) }
        if text.unicodeScalars.contains(where: { spanishChars.contains($0) }) { return ResolvedLanguage(code: "es", confidence: 0.70) }
        if text.unicodeScalars.contains(where: { frenchChars.contains($0) }) { return ResolvedLanguage(code: "fr", confidence: 0.70) }
        if text.unicodeScalars.contains(where: { portugueseChars.contains($0) }) { return ResolvedLanguage(code: "pt", confidence: 0.70) }
        if text.unicodeScalars.contains(where: { polishChars.contains($0) }) { return ResolvedLanguage(code: "pl", confidence: 0.70) }
        return nil
    }
}
