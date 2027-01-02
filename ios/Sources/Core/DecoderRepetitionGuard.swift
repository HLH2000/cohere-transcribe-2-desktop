import Foundation

/// Detects repetitive greedy decoding loops (single-token runs or repeated n-grams).
public enum DecoderRepetitionGuard {
    public static func detectLoopTrimLength(
        tokenIds: [Int],
        maxSingleRepeat: Int = 5,
        maxNGramSize: Int = 6,
        minNGramRepeats: Int = 3
    ) -> Int? {
        let size = tokenIds.count
        if size < maxSingleRepeat && size < 2 * minNGramRepeats { return nil }

        // 1. Single-token loop
        if maxSingleRepeat >= 3 && size >= maxSingleRepeat {
            let last = tokenIds[size - 1]
            var allSame = true
            for i in (size - maxSingleRepeat)..<(size - 1) where tokenIds[i] != last {
                allSame = false
                break
            }
            if allSame {
                if tokenIds.allSatisfy({ $0 == last }) {
                    return 0
                }
                return max(1, size - (maxSingleRepeat - 2))
            }
        }

        // 2. Contiguous n-gram loop
        let upperN = min(maxNGramSize, size / minNGramRepeats)
        if upperN >= 2 {
            for n in 2...upperN {
                let baseStart = size - n * minNGramRepeats
                var repeated = true
                for rep in 1..<minNGramRepeats {
                    let repStart = baseStart + rep * n
                    for k in 0..<n where tokenIds[baseStart + k] != tokenIds[repStart + k] {
                        repeated = false
                        break
                    }
                    if !repeated { break }
                }
                if repeated {
                    return max(1, size - n * (minNGramRepeats - 1))
                }
            }
        }
        return nil
    }
}

/// Normalizes whitespace and removes punctuation-only ASR artifacts.
public enum TranscriptSanitizer {
    private static let whitespaceRegex = try! NSRegularExpression(pattern: "\\s+", options: [])
    private static let nonSpeechTagRegex = try! NSRegularExpression(
        pattern: "^\\s*([\\[\\(（【].{0,24}[\\]\\)）】]|[♪♫♬♩🎵🎶\\s.,!?;:…~\\-—_]+)+\\s*$",
        options: []
    )
    private static let charRepeatRegex = try! NSRegularExpression(pattern: "(.)\\1{4,}", options: [])
    private static let punctSymbolRegex = try! NSRegularExpression(pattern: "[\\p{P}\\p{S}]+", options: [])

    private static let unconditionalGhostSubstrings: [String] = [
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
    ]

    private static let uncertainGhostExactPhrases: Set<String> = [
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
    ]

    public static func clean(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let range = NSRange(location: 0, length: (trimmed as NSString).length)
        let collapsed = whitespaceRegex.stringByReplacingMatches(in: trimmed, options: [], range: range, withTemplate: " ")
        guard !collapsed.isEmpty else { return "" }
        return collapsed.unicodeScalars.contains(where: { CharacterSet.alphanumerics.contains($0) }) ? collapsed : ""
    }

    public static func filterLiveTranscript(
        _ raw: String,
        avgLogProb: Float = 0,
        noSpeechProb: Float = 0,
        speechConfidence: Float = 1,
        snrDb: Float = 15,
        expectedSource: CohereLanguage = .auto,
        lockedLanguage: CohereLanguage? = nil,
        chantMode: Bool = false
    ) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let fullRange = NSRange(location: 0, length: (trimmed as NSString).length)
        let collapsed = whitespaceRegex.stringByReplacingMatches(in: trimmed, options: [], range: fullRange, withTemplate: " ")
        guard !collapsed.isEmpty else { return "" }
        let collapsedRange = NSRange(location: 0, length: (collapsed as NSString).length)
        if nonSpeechTagRegex.firstMatch(in: collapsed, options: [], range: collapsedRange) != nil {
            return ""
        }
        let cleaned = clean(collapsed)
        guard !cleaned.isEmpty else { return "" }

        let lower = cleaned.lowercased()
        let lowerRange = NSRange(location: 0, length: (lower as NSString).length)
        let strippedSpace = punctSymbolRegex.stringByReplacingMatches(in: lower, options: [], range: lowerRange, withTemplate: " ")
        let normalizedPhrase = whitespaceRegex.stringByReplacingMatches(
            in: strippedSpace.trimmingCharacters(in: .whitespacesAndNewlines),
            options: [],
            range: NSRange(location: 0, length: (strippedSpace.trimmingCharacters(in: .whitespacesAndNewlines) as NSString).length),
            withTemplate: " "
        )
        let stripped = normalizedPhrase.replacingOccurrences(of: " ", with: "")
        guard !stripped.isEmpty else { return "" }

        let noSpace = lower.replacingOccurrences(of: " ", with: "")
        if noSpace.count >= 5 {
            let nsNoSpace = noSpace as NSString
            if let match = charRepeatRegex.firstMatch(in: noSpace, options: [], range: NSRange(location: 0, length: nsNoSpace.length)) {
                if Float(match.range.length) / Float(nsNoSpace.length) >= 0.70 {
                    return ""
                }
            }
        }
        let words = lower.split(separator: " ").filter { part in
            part.unicodeScalars.contains(where: { CharacterSet.alphanumerics.contains($0) })
        }
        let minWordLoopCount = chantMode ? 5 : 4
        if words.count >= minWordLoopCount && !LiturgicalChantAligner.isLiturgicalRepetitionSafe(cleaned) {
            var freq: [Substring: Int] = [:]
            var topFreq = 0
            for w in words {
                let c = (freq[w] ?? 0) + 1
                freq[w] = c
                if c > topFreq { topFreq = c }
            }
            if topFreq >= minWordLoopCount && Float(topFreq) / Float(words.count) >= 0.75 {
                return ""
            }
        }

        if unconditionalGhostSubstrings.contains(where: { lower.contains($0) }) {
            return ""
        }

        let isUncertain: Bool
        if chantMode {
            isUncertain = avgLogProb < -1.40 || noSpeechProb >= 0.55 || speechConfidence < 0.45
        } else {
            isUncertain = snrDb < 8.5 || avgLogProb < -0.50 || noSpeechProb >= 0.12 || speechConfidence < 0.75
        }
        if isUncertain && (uncertainGhostExactPhrases.contains(normalizedPhrase) || uncertainGhostExactPhrases.contains(stripped)) {
            return ""
        }

        if stripped.count <= 2 && (avgLogProb < -0.75 || (!chantMode && snrDb < 6.0) || noSpeechProb >= 0.20) {
            return ""
        }

        let refLang: CohereLanguage? = expectedSource != .auto ? expectedSource : lockedLanguage
        if let refLang, stripped.count <= 6 {
            let isCrossScriptUncertain = avgLogProb < -0.55 || (!chantMode && snrDb < 8.0) || speechConfidence < 0.80
            if isCrossScriptUncertain {
                let unexpectedArabic = refLang != .ar && ScriptLanguageResolver.containsArabic(cleaned)
                let unexpectedGreek = refLang != .el && ScriptLanguageResolver.containsGreek(cleaned)
                let unexpectedHangul = refLang != .ko && ScriptLanguageResolver.containsHangul(cleaned)
                if unexpectedArabic || unexpectedGreek || unexpectedHangul {
                    return ""
                }
            }
        }

        return cleaned
    }
}

/// Smooths AUTO language detection across consecutive live segments.
public final class StickyLanguageTracker {
    public private(set) var lockedLanguage: CohereLanguage?
    private var candidateCode: String?
    private var candidateStreak: Int = 0
    private var consecutiveEmptyCount: Int = 0
    private var consecutiveLowConfCount: Int = 0

    public init() {}

    public func effectiveLanguage(configured: CohereLanguage) -> CohereLanguage {
        if configured != .auto { return configured }
        return lockedLanguage ?? .auto
    }

    @discardableResult
    public func observe(
        configured: CohereLanguage,
        detectedCode: String,
        confidence: Float,
        textLength: Int
    ) -> CohereLanguage? {
        if configured != .auto {
            reset()
            return nil
        }

        let normalized = detectedCode.lowercased()
            .split(separator: "-", maxSplits: 1)
            .first.map(String.init)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

        guard let mapped = CohereLanguage.allCases.first(where: {
            $0 != .auto && $0.code.caseInsensitiveCompare(normalized) == .orderedSame
        }) else {
            return lockedLanguage
        }

        consecutiveEmptyCount = 0
        if confidence >= 0.70 {
            consecutiveLowConfCount = 0
        }

        if mapped == lockedLanguage {
            candidateCode = nil
            candidateStreak = 0
            return lockedLanguage
        }

        if lockedLanguage == nil {
            if confidence >= 0.85 && textLength >= 10 {
                lockedLanguage = mapped
                candidateCode = nil
                candidateStreak = 0
                return lockedLanguage
            }
            if confidence >= 0.65 && textLength >= 3 {
                if candidateCode == mapped.code {
                    candidateStreak += 1
                } else {
                    candidateCode = mapped.code
                    candidateStreak = 1
                }
                if candidateStreak >= 2 {
                    lockedLanguage = mapped
                    candidateCode = nil
                    candidateStreak = 0
                }
            }
        } else {
            if confidence >= 0.85 && textLength >= 8 {
                if candidateCode == mapped.code {
                    candidateStreak += 1
                } else {
                    candidateCode = mapped.code
                    candidateStreak = 1
                }
                if candidateStreak >= 2 {
                    lockedLanguage = mapped
                    candidateCode = nil
                    candidateStreak = 0
                }
            } else {
                candidateCode = nil
                candidateStreak = 0
            }
        }

        return lockedLanguage
    }

    public func onEmptyOrBlankResult() {
        consecutiveEmptyCount += 1
        if consecutiveEmptyCount >= 3 {
            lockedLanguage = nil
            candidateCode = nil
            candidateStreak = 0
            consecutiveLowConfCount = 0
        }
    }

    @discardableResult
    public func onLowConfidenceResult(avgLogProb: Float) -> Bool {
        guard lockedLanguage != nil else {
            consecutiveLowConfCount = 0
            return false
        }
        if avgLogProb < -0.95 {
            consecutiveLowConfCount += 1
            if consecutiveLowConfCount >= 2 {
                lockedLanguage = nil
                candidateCode = nil
                candidateStreak = 0
                consecutiveLowConfCount = 0
                return true
            }
        } else if avgLogProb >= -0.85 {
            consecutiveLowConfCount = 0
        }
        return false
    }

    public func reset() {
        lockedLanguage = nil
        candidateCode = nil
        candidateStreak = 0
        consecutiveEmptyCount = 0
        consecutiveLowConfCount = 0
    }
}
