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

    public static func clean(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let range = NSRange(location: 0, length: (trimmed as NSString).length)
        let collapsed = whitespaceRegex.stringByReplacingMatches(in: trimmed, options: [], range: range, withTemplate: " ")
        guard !collapsed.isEmpty else { return "" }
        return collapsed.unicodeScalars.contains(where: { CharacterSet.alphanumerics.contains($0) }) ? collapsed : ""
    }
}

/// Smooths AUTO language detection across consecutive live segments.
public final class StickyLanguageTracker {
    public private(set) var lockedLanguage: CohereLanguage?
    private var candidateCode: String?
    private var candidateStreak: Int = 0
    private var consecutiveEmptyCount: Int = 0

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
        }
    }

    public func reset() {
        lockedLanguage = nil
        candidateCode = nil
        candidateStreak = 0
        consecutiveEmptyCount = 0
    }
}
