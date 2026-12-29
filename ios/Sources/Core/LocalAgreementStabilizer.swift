import Foundation

public enum IOSAsrExecutionMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case dualModel = "dual_model"
    case fastStreaming = "fast_streaming"
    case cohereOnly = "cohere_only"

    public var id: String { rawValue }

    public static func fromId(_ id: String) -> IOSAsrExecutionMode {
        allCases.first(where: { $0.rawValue == id }) ?? .dualModel
    }

    public func shortLabel(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .dualModel:
            return iosPickText(lang, zhTW: "雙模型", en: "Dual-Model", ja: "デュアル", ko: "듀얼 모델", zhCN: "双模型")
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
        let tentative: String
        if clean.hasPrefix(stablePrefix) {
            let idx = clean.index(clean.startIndex, offsetBy: stablePrefix.count)
            tentative = String(clean[idx...]).trimmingCharacters(in: .whitespaces)
        } else {
            tentative = clean
        }
        return StabilizerSnapshot(stablePrefix: stablePrefix, tentativeSuffix: tentative, displayText: clean)
    }

    public func reset() {
        previousHypothesis = ""
        stablePrefix = ""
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
    public static func reconcile(
        draftText: String,
        draftIsSpeech: Bool,
        cohereText: String,
        cohereAvgLogProb: Float,
        cohereNoSpeechProb: Float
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
        if !refined.isEmpty && cohereAvgLogProb > -2.5 {
            let changedSubstantively = normalizeForDiff(draft) != normalizeForDiff(refined)
            let changedText = draft != refined
            return DualModelReconcileOutcome(
                finalText: refined,
                shouldUpdateDisplay: changedText,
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

/// Non-canceling clause-level incremental translation cache (thread-safe).
public final class IncrementalClauseTranslator {
    private let maxEntries: Int
    private let lock = NSLock()
    private var cacheMap: [String: String] = [:]
    private var cacheOrder: [String] = []

    private static let clauseDelimiters: Set<Character> = [
        "。", "！", "？", "!", "?", "；", ";", "，", ","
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

    public func makeClauseKey(src: String, tgt: String, backend: String, text: String) -> String {
        "\(src.lowercased())|\(tgt.lowercased())|\(backend)|\(text)"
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
            let isNumericComma = ch == "," && i > 0 && i + 1 < chars.count && chars[i - 1].isNumber && chars[i + 1].isNumber
            if isDelim && !isNumericComma && nextIsSpaceOrEnd {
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
