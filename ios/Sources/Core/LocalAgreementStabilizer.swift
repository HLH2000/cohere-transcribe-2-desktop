import Foundation

public enum IOSAsrExecutionMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case dualModel = "dual_model"
    case dualPreviewCohereFinal = "dual_preview_cohere_final"
    case fastStreaming = "fast_streaming"
    case cohereOnly = "cohere_only"

    public var id: String { rawValue }

    public static func fromId(_ id: String) -> IOSAsrExecutionMode {
        allCases.first(where: { $0.rawValue == id }) ?? .dualModel
    }

    public func shortLabel(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .dualModel:
            return iosPickText(lang, zhTW: "極速雙模型（推薦預設）", en: "Turbo Dual (Default)", ja: "高速デュアル（推奨）", ko: "고속 듀얼 (기본 권장)", zhCN: "极速双模型（推荐默认）")
        case .dualPreviewCohereFinal:
            return iosPickText(lang, zhTW: "穩準雙模型（零重寫）", en: "Steady Dual (Zero-Rewrite)", ja: "安定デュアル（書換なし）", ko: "안정 듀얼 (무재작성)", zhCN: "稳准双模型（零重写）")
        case .fastStreaming:
            return iosPickText(lang, zhTW: "極速 SV", en: "Fast SV", ja: "高速 SV", ko: "고속 SV", zhCN: "极速 SV")
        case .cohereOnly:
            return iosPickText(lang, zhTW: "僅 Cohere", en: "Cohere Only", ja: "Cohere のみ", ko: "Cohere 전용", zhCN: "仅 Cohere")
        }
    }
}

public struct StabilizerSnapshot: Equatable, Sendable {
    public let stablePrefix: String
    public let tentativeSuffix: String
    public let displayText: String
}

/// Stabilizes sliding-window fast ASR hypotheses using LocalAgreement-2.
public final class LocalAgreementStabilizer {
    private var previousHypothesis: String = ""
    private var stablePrefix: String = ""

    public init() {}

    public func observe(_ hypothesis: String) -> StabilizerSnapshot {
        let clean = hypothesis.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else {
            return StabilizerSnapshot(stablePrefix: stablePrefix, tentativeSuffix: "", displayText: stablePrefix)
        }
        if !previousHypothesis.isEmpty {
            let lcp = Self.commonPrefixBoundary(previousHypothesis, clean)
            if lcp.count > stablePrefix.count {
                stablePrefix = lcp.trimmingCharacters(in: .whitespaces)
            }
        }
        previousHypothesis = clean
        if clean.hasPrefix(stablePrefix) {
            let idx = clean.index(clean.startIndex, offsetBy: stablePrefix.count)
            let tentative = String(clean[idx...]).trimmingCharacters(in: .whitespaces)
            return StabilizerSnapshot(stablePrefix: stablePrefix, tentativeSuffix: tentative, displayText: clean)
        }
        let tentative: String
        let display: String
        if !stablePrefix.isEmpty {
            let overlap = Self.commonPrefixBoundary(stablePrefix, clean)
            if clean.count <= stablePrefix.count {
                // Transient truncation/jitter: never backtrack the committed prefix
                tentative = ""
                display = stablePrefix
            } else {
                let tailStart = overlap.isEmpty ? min(clean.count, stablePrefix.count) : min(clean.count, overlap.count)
                let tailIdx = clean.index(clean.startIndex, offsetBy: tailStart)
                let rawTail = String(clean[tailIdx...]).trimmingCharacters(in: .whitespaces)
                if !overlap.isEmpty && overlap.count < stablePrefix.count {
                    let remainingPrefixLen = stablePrefix.count - overlap.count
                    if rawTail.count <= remainingPrefixLen {
                        tentative = ""
                    } else {
                        let remIdx = rawTail.index(rawTail.startIndex, offsetBy: remainingPrefixLen)
                        tentative = String(rawTail[remIdx...]).trimmingCharacters(in: .whitespaces)
                    }
                } else {
                    tentative = rawTail
                }
                display = Self.joinPrefixAndTentative(stablePrefix, tentative)
            }
        } else {
            tentative = clean
            display = clean
        }
        return StabilizerSnapshot(stablePrefix: stablePrefix, tentativeSuffix: tentative, displayText: display)
    }

    public func reset() {
        previousHypothesis = ""
        stablePrefix = ""
    }

    private static func joinPrefixAndTentative(_ prefix: String, _ tentative: String) -> String {
        if prefix.isEmpty { return tentative }
        if tentative.isEmpty { return prefix }
        let sep: String
        if let pLast = prefix.last, let tFirst = tentative.first, isLatinWordChar(pLast) && isLatinWordChar(tFirst) {
            sep = " "
        } else {
            sep = ""
        }
        return prefix + sep + tentative
    }

    private static func commonPrefixBoundary(_ a: String, _ b: String) -> String {
        let aChars = Array(a)
        let bChars = Array(b)
        let maxLen = min(aChars.count, bChars.count)
        var i = 0
        while i < maxLen && aChars[i] == bChars[i] {
            i += 1
        }
        if i == 0 { return "" }
        if i < maxLen && isLatinWordChar(aChars[i - 1]) && (isLatinWordChar(aChars[i]) || isLatinWordChar(bChars[i])) {
            var lastSpace = -1
            var j = i - 1
            while j >= 0 {
                if aChars[j] == " " {
                    lastSpace = j
                    break
                }
                j -= 1
            }
            return lastSpace > 0 ? String(aChars[0..<lastSpace]) : ""
        }
        return String(aChars[0..<i])
    }

    private static func isLatinWordChar(_ c: Character) -> Bool {
        if c == "'" { return true }
        guard let scalar = c.unicodeScalars.first, c.unicodeScalars.count == 1 else { return false }
        let v = scalar.value
        let isLower = v >= 0x61 && v <= 0x7A
        let isUpper = v >= 0x41 && v <= 0x5A
        let isDigit = v >= 0x30 && v <= 0x39
        return isLower || isUpper || isDigit
    }
}

public struct DualModelReconcileOutcome: Equatable, Sendable {
    public let finalText: String
    public let shouldUpdateDisplay: Bool
    public let shouldRetranslate: Bool
    public let sourceBadge: String
}

/// Reconciles fast SenseVoice drafts with precision Cohere Transcribe 2.0 refinements.
public enum DualModelReconciler {
    private static let cohereLatinLoopRegex = try! NSRegularExpression(pattern: "\\b(te|text|the)\\b", options: [.caseInsensitive])

    public static func shouldPreferSenseVoiceFinal(
        svResult: SenseVoiceResult,
        configuredSource: CohereLanguage,
        effectiveSource: CohereLanguage
    ) -> Bool {
        if !svResult.isSpeechEvent || svResult.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || svResult.avgLogProb <= -0.75 {
            return false
        }
        if configuredSource == .zh || effectiveSource == .zh {
            return true
        }
        return configuredSource == .auto
            && (svResult.detectedLanguageCode == "zh" || svResult.detectedLanguageCode == "yue")
            && ScriptLanguageResolver.isPureChineseCandidate(svResult.text, sourceHint: .auto)
    }

    public static func looksLikeCohereNoiseOrLoop(draft: String, refined: String) -> Bool {
        if draft.isEmpty || refined.isEmpty { return false }
        var draftCjk = 0
        var draftLetters = 0
        var draftLatin = 0
        for ch in draft {
            if let s = ch.unicodeScalars.first, s.value >= 0x4E00 && s.value <= 0x9FFF {
                draftCjk += 1
            }
            if ch.isLetter { draftLetters += 1 }
            if isAsciiLatin(ch) { draftLatin += 1 }
        }
        let isPredominantlyCjk = (Float(draftCjk) / Float(max(1, draftLetters))) >= 0.60 && draftLatin <= 2
        if isPredominantlyCjk {
            let range = NSRange(refined.startIndex..., in: refined)
            let matches = cohereLatinLoopRegex.numberOfMatches(in: refined, options: [], range: range)
            if matches > 0 {
                var refinedLatin = 0
                for ch in refined where isAsciiLatin(ch) {
                    refinedLatin += 1
                }
                if refinedLatin >= 4 || matches >= 2 {
                    return true
                }
            }
        }
        if refined.count > max(24, Int(Double(draft.count) * 2.4)) {
            return true
        }
        if draft.count >= 6 && Double(refined.count) < Double(draft.count) * 0.35 {
            return true
        }
        return false
    }

    private static func isAsciiLatin(_ ch: Character) -> Bool {
        guard let s = ch.unicodeScalars.first, ch.unicodeScalars.count == 1 else { return false }
        let v = s.value
        return (v >= 0x61 && v <= 0x7A) || (v >= 0x41 && v <= 0x5A)
    }

    public static func reconcile(
        draftText: String,
        draftIsSpeech: Bool,
        cohereText: String,
        cohereAvgLogProb: Float,
        cohereNoSpeechProb: Float,
        draftAvgLogProb: Float = -0.35,
        draftDetectedLang: String = "auto",
        configuredSource: CohereLanguage = .auto
    ) -> DualModelReconcileOutcome {
        let draft = draftText.trimmingCharacters(in: .whitespacesAndNewlines)
        let refined = cohereText.trimmingCharacters(in: .whitespacesAndNewlines)

        if refined.isEmpty && (!draftIsSpeech || draft.isEmpty) {
            return DualModelReconcileOutcome(
                finalText: "",
                shouldUpdateDisplay: !draft.isEmpty,
                shouldRetranslate: false,
                sourceBadge: "Dual-Guard"
            )
        }
        if cohereNoSpeechProb >= 0.65 && !draftIsSpeech {
            return DualModelReconcileOutcome(
                finalText: "",
                shouldUpdateDisplay: !draft.isEmpty,
                shouldRetranslate: false,
                sourceBadge: "Dual-Guard"
            )
        }

        // Language-aware ZH protection: avoid replacing strong SenseVoice Chinese with Cohere BGM/loop artifacts
        let isZhDraft = (draftDetectedLang == "zh" || draftDetectedLang == "yue" || configuredSource == .zh)
            && ScriptLanguageResolver.isPureChineseCandidate(draft, sourceHint: configuredSource)
        if isZhDraft && !draft.isEmpty && draftIsSpeech {
            let cohereBad = refined.isEmpty
                || looksLikeCohereNoiseOrLoop(draft: draft, refined: refined)
                || (draftAvgLogProb > -0.55 && cohereAvgLogProb < -0.60)
                || (draftAvgLogProb > -0.65 && cohereAvgLogProb < -0.75)
            if cohereBad {
                return DualModelReconcileOutcome(
                    finalText: draft,
                    shouldUpdateDisplay: false,
                    shouldRetranslate: false,
                    sourceBadge: "SenseVoice 中文優先"
                )
            }
        }

        if !refined.isEmpty && cohereAvgLogProb > -2.5 {
            let changedSubstantively = normalizeForDiff(draft) != normalizeForDiff(refined)
            return DualModelReconcileOutcome(
                finalText: refined,
                shouldUpdateDisplay: changedSubstantively,
                shouldRetranslate: changedSubstantively,
                sourceBadge: "Cohere 精修"
            )
        }
        if !draft.isEmpty && draftIsSpeech {
            return DualModelReconcileOutcome(
                finalText: draft,
                shouldUpdateDisplay: false,
                shouldRetranslate: false,
                sourceBadge: "SenseVoice"
            )
        }
        return DualModelReconcileOutcome(
            finalText: "",
            shouldUpdateDisplay: !draft.isEmpty,
            shouldRetranslate: false,
            sourceBadge: "Dual-Guard"
        )
    }

    public static func normalizeForDiff(_ text: String) -> String {
        var out = ""
        for ch in text.lowercased() {
            if ch.isLetter || ch.isNumber {
                out.append(ch)
            }
        }
        return out
    }
}

/// Deduplicates repeated words/characters introduced by hard-split audio overlap (~288 ms carryover).
public enum BoundaryOverlapStitcher {
    private struct WordSpan {
        let start: Int
        let end: Int
        let norm: String
    }

    public static func deduplicateLeadingOverlap(previousText: String, nextText: String) -> String {
        let prev = previousText.trimmingCharacters(in: .whitespacesAndNewlines)
        let next = nextText.trimmingCharacters(in: .whitespacesAndNewlines)
        if prev.isEmpty || next.isEmpty { return next }

        let nextHasSpaces = next.contains(" ")
        let prevHasSpaces = prev.contains(" ")
        let nextCjkCount = next.reduce(0) { acc, ch in acc + (isCjk(ch) ? 1 : 0) }
        let useCjkMode = nextCjkCount > 0 && (!nextHasSpaces || nextCjkCount >= next.count / 3)

        if !useCjkMode && prevHasSpaces {
            let prevWords = extractNormalizedWords(prev)
            let nextSpans = extractWordSpans(next)
            if !prevWords.isEmpty && !nextSpans.isEmpty {
                let maxK = min(4, min(prevWords.count, nextSpans.count))
                for k in stride(from: maxK, through: 1, by: -1) {
                    var matched = true
                    for i in 0..<k {
                        if prevWords[prevWords.count - k + i] != nextSpans[i].norm {
                            matched = false
                            break
                        }
                    }
                    if matched {
                        if k == nextSpans.count {
                            return nextSpans.count <= 2 ? "" : next
                        }
                        let chars = Array(next)
                        let tailStart = nextSpans[k].start
                        return String(chars[tailStart...]).trimmingCharacters(in: .whitespaces)
                    }
                }
            }
            return next
        }

        // CJK character-level suffix/prefix overlap (1..6 non-punctuation chars)
        let prevNorm = prev.lowercased().filter { $0.isLetter || $0.isNumber }
        if prevNorm.isEmpty { return next }
        let nextChars = Array(next)
        var nextPositions: [Int] = []
        var nextNormChars: [Character] = []
        for i in 0..<nextChars.count {
            let ch = nextChars[i]
            if ch.isLetter || ch.isNumber {
                nextPositions.append(i)
                nextNormChars.append(contentsOf: String(ch).lowercased())
            }
        }
        if nextNormChars.isEmpty { return next }
        let prevNormChars = Array(prevNorm)
        let maxK = min(6, min(prevNormChars.count, nextNormChars.count))
        for k in stride(from: maxK, through: 1, by: -1) {
            var matched = true
            for i in 0..<k {
                if prevNormChars[prevNormChars.count - k + i] != nextNormChars[i] {
                    matched = false
                    break
                }
            }
            if matched {
                if k == nextNormChars.count {
                    return nextNormChars.count <= 4 ? "" : next
                }
                if k == 1 && !isCjk(nextNormChars[0]) { continue }
                let cutIdx = nextPositions[k]
                var tail = String(nextChars[cutIdx...])
                let trimSet: Set<Character> = [" ", "\t", "\n", "\r", "，", "。", "、", "；", ";", ","]
                while let first = tail.first, trimSet.contains(first) {
                    tail.removeFirst()
                }
                return tail
            }
        }
        return next
    }

    private static func extractNormalizedWords(_ text: String) -> [String] {
        var out: [String] = []
        var buf = ""
        for ch in text {
            if ch.isWhitespace {
                if !buf.isEmpty {
                    out.append(buf)
                    buf = ""
                }
            } else if ch.isLetter || ch.isNumber || ch == "'" {
                buf.append(contentsOf: String(ch).lowercased())
            }
        }
        if !buf.isEmpty { out.append(buf) }
        return out
    }

    private static func extractWordSpans(_ text: String) -> [WordSpan] {
        let chars = Array(text)
        var out: [WordSpan] = []
        var i = 0
        while i < chars.count {
            while i < chars.count && chars[i].isWhitespace { i += 1 }
            if i >= chars.count { break }
            let start = i
            var norm = ""
            while i < chars.count && !chars[i].isWhitespace {
                let ch = chars[i]
                if ch.isLetter || ch.isNumber || ch == "'" {
                    norm.append(contentsOf: String(ch).lowercased())
                }
                i += 1
            }
            if !norm.isEmpty {
                out.append(WordSpan(start: start, end: i, norm: norm))
            }
        }
        return out
    }

    private static func isCjk(_ ch: Character) -> Bool {
        guard let scalar = ch.unicodeScalars.first else { return false }
        let code = scalar.value
        return (code >= 0x3040 && code <= 0x9FFF) ||
            (code >= 0xAC00 && code <= 0xD7AF) ||
            (code >= 0xF900 && code <= 0xFAFF)
    }
}

/// Non-canceling clause-level incremental translation cache (thread-safe).
public final class IncrementalClauseTranslator {
    private let maxEntries: Int
    private let lock = NSLock()
    private var cacheMap: [String: String] = [:]
    private var cacheOrder: [String] = []

    private static let clauseDelimiters: Set<Character> = [
        "。", "！", "？", "!", "?", "；", ";"
    ]

    public init(maxEntries: Int = 96) {
        self.maxEntries = maxEntries
    }

    public func clear() {
        lock.lock()
        cacheMap.removeAll()
        cacheOrder.removeAll()
        lock.unlock()
    }

    public func cachedCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return cacheMap.count
    }

    public func makeClauseKey(src: String, tgt: String, backend: String, text: String, glossaryHash: String = "") -> String {
        "\(src.lowercased())|\(tgt.lowercased())|\(backend)|\(glossaryHash)|\(text)"
    }

    public func getClause(_ key: String) -> String? {
        lock.lock()
        defer { lock.unlock() }
        return cacheMap[key]
    }

    public func putClause(_ key: String, value: String) {
        lock.lock()
        defer { lock.unlock() }
        if cacheMap[key] == nil {
            cacheOrder.append(key)
            if cacheOrder.count > maxEntries, let evicted = cacheOrder.first {
                cacheOrder.removeFirst()
                cacheMap.removeValue(forKey: evicted)
            }
        }
        cacheMap[key] = value
    }

    public func isClauseBoundaryEnded(_ clause: String) -> Bool {
        guard let last = clause.trimmingCharacters(in: .whitespacesAndNewlines).last else { return false }
        return Self.clauseDelimiters.contains(last)
    }

    public func joinClauses(_ parts: [String], tgtCode: String) -> String {
        guard !parts.isEmpty else { return "" }
        let tgt = tgtCode.lowercased()
        let isCjk = tgt.hasPrefix("zh") || tgt.hasPrefix("ja") || tgt.hasPrefix("yue")
        return parts.joined(separator: isCjk ? "" : " ")
    }

    public static func splitIntoClauses(_ text: String) -> [String] {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return [] }

        let chars = Array(clean)
        var raw: [String] = []
        var current = ""
        for i in 0..<chars.count {
            let ch = chars[i]
            current.append(ch)
            let isDelim = clauseDelimiters.contains(ch)
            let nextIsSpaceOrEnd = (i + 1 >= chars.count) || chars[i + 1].isWhitespace || isCjkChar(ch)
            if isDelim && nextIsSpaceOrEnd {
                let piece = current.trimmingCharacters(in: .whitespacesAndNewlines)
                if !piece.isEmpty { raw.append(piece) }
                current = ""
            }
        }
        let tail = current.trimmingCharacters(in: .whitespacesAndNewlines)
        if !tail.isEmpty { raw.append(tail) }
        if raw.count <= 1 { return raw }

        var merged: [String] = []
        for part in raw {
            if let prev = merged.last, isTooShort(prev) {
                merged.removeLast()
                let sep = prev.last.map(isCjkChar) == true ? "" : " "
                merged.append(prev + sep + part)
            } else {
                merged.append(part)
            }
        }
        if merged.count >= 2, let last = merged.last, isTooShort(last) {
            merged.removeLast()
            let prev = merged.removeLast()
            let sep = prev.last.map(isCjkChar) == true ? "" : " "
            merged.append(prev + sep + last)
        }
        return merged
    }

    private static func isTooShort(_ clause: String) -> Bool {
        let cjkCount = clause.filter(isCjkChar).count
        if cjkCount > 0 { return cjkCount < 4 }
        let words = clause.components(separatedBy: .whitespacesAndNewlines).filter { part in
            part.contains(where: { $0.isLetter || $0.isNumber })
        }
        return words.count < 3
    }

    private static func isCjkChar(_ ch: Character) -> Bool {
        guard let scalar = ch.unicodeScalars.first else { return false }
        let v = scalar.value
        let r1 = v >= 0x3000 && v <= 0x9FFF
        let r2 = v >= 0xAC00 && v <= 0xD7AF
        let r3 = v >= 0xF900 && v <= 0xFAFF
        let r4 = v >= 0xFF00 && v <= 0xFFEF
        return r1 || r2 || r3 || r4
    }
}

/// Pure-Swift 16 kHz mono PCM16 WAV reader for reproducible E2E benchmarking.
public enum WavBenchmarkReader {
    public static func readPcm16Mono16k(url: URL) throws -> [Float] {
        let data = try Data(contentsOf: url)
        return try readPcm16Mono16k(data: data)
    }

    public static func readPcm16Mono16k(data: Data) throws -> [Float] {
        guard data.count >= 44 else {
            throw NSError(domain: "com.cohere.transcribe.wav", code: 1, userInfo: [NSLocalizedDescriptionKey: "WAV too short"])
        }
        let bytes = [UInt8](data)
        guard bytes[0] == 0x52, bytes[1] == 0x49, bytes[2] == 0x46, bytes[3] == 0x46,
              bytes[8] == 0x57, bytes[9] == 0x41, bytes[10] == 0x56, bytes[11] == 0x45 else {
            throw NSError(domain: "com.cohere.transcribe.wav", code: 2, userInfo: [NSLocalizedDescriptionKey: "Invalid RIFF/WAVE header"])
        }
        var pos = 12
        var channels = 1
        var bitsPerSample = 16
        var dataStart = -1
        var dataLen = 0
        while pos + 8 <= bytes.count {
            let id0 = bytes[pos]
            let id1 = bytes[pos + 1]
            let id2 = bytes[pos + 2]
            let id3 = bytes[pos + 3]
            let chunkSize = readUInt32LE(bytes, offset: pos + 4)
            let bodyStart = pos + 8
            if id0 == 0x66 && id1 == 0x6D && id2 == 0x74 && id3 == 0x20 && bodyStart + 16 <= bytes.count {
                channels = Int(readUInt16LE(bytes, offset: bodyStart + 2))
                bitsPerSample = Int(readUInt16LE(bytes, offset: bodyStart + 14))
            } else if id0 == 0x64 && id1 == 0x61 && id2 == 0x74 && id3 == 0x61 {
                dataStart = bodyStart
                dataLen = min(Int(chunkSize), bytes.count - bodyStart)
                break
            }
            let padded = Int(chunkSize) + (Int(chunkSize) % 2)
            pos = bodyStart + padded
        }
        guard dataStart >= 0, bitsPerSample == 16, channels >= 1 else {
            throw NSError(domain: "com.cohere.transcribe.wav", code: 3, userInfo: [NSLocalizedDescriptionKey: "Unsupported WAV format"])
        }
        let frameBytes = channels * 2
        let frameCount = dataLen / frameBytes
        var out = [Float](repeating: 0, count: frameCount)
        for i in 0..<frameCount {
            let off = dataStart + i * frameBytes
            let raw = Int16(bitPattern: readUInt16LE(bytes, offset: off))
            out[i] = Float(raw) / 32768.0
        }
        return out
    }

    public static func loadBundled(preset: String) throws -> (samples: [Float], label: String) {
        let name: String
        let label: String
        switch preset {
        case "ja":
            name = "bench_ja"
            label = "內建日文語音 (7.2s)"
        case "zh":
            name = "bench_zh"
            label = "內建中文語音 (5.6s)"
        default:
            name = "bench_en"
            label = "內建英文語音 (7.2s)"
        }
        let bundles: [Bundle] = [Bundle(for: OpenCcBundleLoader.self), Bundle.main]
        for b in bundles {
            if let url = b.url(forResource: name, withExtension: "wav", subdirectory: "benchmark") {
                return (try readPcm16Mono16k(url: url), label)
            }
            if let url = b.url(forResource: name, withExtension: "wav") {
                return (try readPcm16Mono16k(url: url), label)
            }
        }
        throw NSError(
            domain: "com.cohere.transcribe.wav",
            code: 4,
            userInfo: [NSLocalizedDescriptionKey: "Missing bundled benchmark WAV: \(name).wav"]
        )
    }

    private static func readUInt16LE(_ b: [UInt8], offset: Int) -> UInt16 {
        UInt16(b[offset]) | (UInt16(b[offset + 1]) << 8)
    }

    private static func readUInt32LE(_ b: [UInt8], offset: Int) -> UInt32 {
        let b0 = UInt32(b[offset])
        let b1 = UInt32(b[offset + 1]) << 8
        let b2 = UInt32(b[offset + 2]) << 16
        let b3 = UInt32(b[offset + 3]) << 24
        return b0 | b1 | b2 | b3
    }
}
