import Foundation

public struct SenseVoiceModelPaths: Equatable, Sendable {
    public let modelURL: URL
    public let tokensURL: URL

    public init(modelURL: URL, tokensURL: URL) {
        self.modelURL = modelURL
        self.tokensURL = tokensURL
    }

    public func existsAll() -> Bool {
        let fm = FileManager.default
        return fm.fileExists(atPath: modelURL.path) && fm.fileExists(atPath: tokensURL.path)
    }

    public static func resolveFromDirectory(_ dir: URL) -> SenseVoiceModelPaths? {
        let fm = FileManager.default
        let tokens = dir.appendingPathComponent("tokens.txt")
        guard fm.fileExists(atPath: tokens.path) else { return nil }
        for name in ["model.int8.onnx", "model.onnx"] {
            let candidate = dir.appendingPathComponent(name)
            if let attr = try? fm.attributesOfItem(atPath: candidate.path),
               let size = attr[.size] as? NSNumber,
               size.int64Value > 10_000_000 {
                return SenseVoiceModelPaths(modelURL: candidate, tokensURL: tokens)
            }
        }
        return nil
    }
}

public struct SenseVoiceResult: Sendable {
    public let text: String
    public let detectedLanguageCode: String
    public let emotionTag: String
    public let eventTag: String
    public let isSpeechEvent: Bool
    public let audioDurationSec: Double
    public let featureTimeMs: Int64
    public let inferenceTimeMs: Int64
    public let rtf: Double
    public let avgLogProb: Float
    public let avgMargin: Float

    public init(
        text: String,
        detectedLanguageCode: String,
        emotionTag: String,
        eventTag: String,
        isSpeechEvent: Bool,
        audioDurationSec: Double,
        featureTimeMs: Int64,
        inferenceTimeMs: Int64,
        rtf: Double,
        avgLogProb: Float = -0.25,
        avgMargin: Float = 2.0
    ) {
        self.text = text
        self.detectedLanguageCode = detectedLanguageCode
        self.emotionTag = emotionTag
        self.eventTag = eventTag
        self.isSpeechEvent = isSpeechEvent
        self.audioDurationSec = audioDurationSec
        self.featureTimeMs = featureTimeMs
        self.inferenceTimeMs = inferenceTimeMs
        self.rtf = rtf
        self.avgLogProb = avgLogProb
        self.avgMargin = avgMargin
    }
}

/// Thread-safe non-autoregressive CTC ONNX engine for SenseVoice-Small INT8 on iOS/iPadOS.
/// Uses its own independent lock so it NEVER blocks `CohereTranscribeEngine`.
public final class SenseVoiceEngine {
    public let modelPaths: SenseVoiceModelPaths
    private let session: CohereOrtSession
    private let idToToken: [String]
    private let extractor: SenseVoiceFbankExtractor
    private let langIds: [String: Int32]
    private let withItnId: Int32
    private let withoutItnId: Int32
    private let lock = NSLock()
    private var closed = false

    private static let supportedLanguages: Set<CohereLanguage> = [.auto, .zh, .en, .ja, .ko]
    private static let nonSpeechEvents: Set<String> = [
        "<|BGM|>", "<|Applause|>", "<|Laughter|>", "<|Crying|>", "<|Sneeze|>", "<|Cough|>"
    ]

    public static func isSupportedLanguage(_ language: CohereLanguage) -> Bool {
        supportedLanguages.contains(language)
    }

    public init(modelPaths: SenseVoiceModelPaths, numThreads: Int = 2, allowSpinning: Bool = false) throws {
        guard modelPaths.existsAll() else {
            throw NSError(
                domain: "com.cohere.transcribe.sensevoice",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "Missing SenseVoice model files"]
            )
        }
        self.modelPaths = modelPaths
        self.idToToken = try Self.loadTokens(from: modelPaths.tokensURL)
        self.session = try CohereOrtSession(
            modelPath: modelPaths.modelURL.path,
            numThreads: min(4, max(1, numThreads)),
            allowSpinning: allowSpinning,
            provider: .CPU
        )

        let meta = session.customMetadata
        guard let negMeanStr = meta["neg_mean"], let invStdStr = meta["inv_stddev"] else {
            session.close()
            throw NSError(
                domain: "com.cohere.transcribe.sensevoice",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "SenseVoice model missing neg_mean or inv_stddev metadata"]
            )
        }
        let lfrM = Int(meta["lfr_window_size"] ?? "") ?? 7
        let lfrN = Int(meta["lfr_window_shift"] ?? "") ?? 6
        let normSamples = Int(meta["normalize_samples"] ?? "") ?? 0
        let negMean = Self.parseFloatCsv(negMeanStr)
        let invStd = Self.parseFloatCsv(invStdStr)

        self.extractor = SenseVoiceFbankExtractor(
            negMean: negMean,
            invStddev: invStd,
            lfrWindowSize: lfrM,
            lfrWindowShift: lfrN,
            normalizeSamples: normSamples
        )
        self.langIds = [
            "auto": Int32(meta["lang_auto"] ?? "") ?? 0,
            "zh": Int32(meta["lang_zh"] ?? "") ?? 3,
            "en": Int32(meta["lang_en"] ?? "") ?? 4,
            "yue": Int32(meta["lang_yue"] ?? "") ?? 7,
            "ja": Int32(meta["lang_ja"] ?? "") ?? 11,
            "ko": Int32(meta["lang_ko"] ?? "") ?? 12,
            "nospeech": Int32(meta["lang_nospeech"] ?? "") ?? 13
        ]
        self.withItnId = Int32(meta["with_itn"] ?? "") ?? 14
        self.withoutItnId = Int32(meta["without_itn"] ?? "") ?? 15
    }

    public func transcribe(
        audioSamples: [Float],
        language: CohereLanguage = .auto,
        useItn: Bool = true
    ) throws -> SenseVoiceResult {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else {
            throw NSError(
                domain: "com.cohere.transcribe.sensevoice",
                code: 3,
                userInfo: [NSLocalizedDescriptionKey: "SenseVoiceEngine already closed"]
            )
        }

        let startNs = DispatchTime.now().uptimeNanoseconds
        let durationSec = Double(audioSamples.count) / Double(extractor.sampleRate)

        let featStartNs = DispatchTime.now().uptimeNanoseconds
        let feats = extractor.extract(normalizedAudio: audioSamples)
        let featMs = Int64((DispatchTime.now().uptimeNanoseconds - featStartNs) / 1_000_000)

        guard feats.numFrames > 0 else {
            return SenseVoiceResult(
                text: "",
                detectedLanguageCode: "nospeech",
                emotionTag: "",
                eventTag: "<|BGM|>",
                isSpeechEvent: false,
                audioDurationSec: durationSec,
                featureTimeMs: featMs,
                inferenceTimeMs: 0,
                rtf: 0
            )
        }

        let xData = feats.data.withUnsafeBufferPointer { Data(buffer: $0) }
        var lenVal = Int32(feats.numFrames)
        let langKey = Self.mapLanguage(language)
        var langVal = langIds[langKey] ?? langIds["auto"] ?? 0
        var normVal = useItn ? withItnId : withoutItnId

        let xShape: [NSNumber] = [1, NSNumber(value: feats.numFrames), NSNumber(value: feats.featureDim)]
        let vecShape: [NSNumber] = [1]

        let xTensor = try CohereOrtTensor(floatData: xData, shape: xShape)
        let lenTensor = try CohereOrtTensor(int32Data: Data(bytes: &lenVal, count: 4), shape: vecShape)
        let langTensor = try CohereOrtTensor(int32Data: Data(bytes: &langVal, count: 4), shape: vecShape)
        let normTensor = try CohereOrtTensor(int32Data: Data(bytes: &normVal, count: 4), shape: vecShape)

        let outName = session.outputNames.first ?? "logits"
        let outputs = try session.run(
            withInputs: [
                "x": xTensor,
                "x_length": lenTensor,
                "language": langTensor,
                "text_norm": normTensor
            ],
            outputNames: [outName]
        )
        guard let logits = outputs.first, let ptr = logits.floatBytes, logits.shape.count >= 3 else {
            throw NSError(
                domain: "com.cohere.transcribe.sensevoice",
                code: 4,
                userInfo: [NSLocalizedDescriptionKey: "Invalid SenseVoice logits output"]
            )
        }

        let totalFrames = logits.shape[1].intValue
        let vocabSize = logits.shape[2].intValue
        var ids = [Int](repeating: 0, count: totalFrames)
        var frameBestVals = [Float](repeating: 0, count: totalFrames)
        var frameMargins = [Float](repeating: 0, count: totalFrames)
        for t in 0..<totalFrames {
            let base = t * vocabSize
            var bestIdx = 0
            var bestVal = ptr[base]
            var secondVal = -Float.greatestFiniteMagnitude
            for v in 1..<vocabSize {
                let candidate = ptr[base + v]
                if candidate > bestVal {
                    secondVal = bestVal
                    bestVal = candidate
                    bestIdx = v
                } else if candidate > secondVal {
                    secondVal = candidate
                }
            }
            ids[t] = bestIdx
            frameBestVals[t] = bestVal
            frameMargins[t] = secondVal > -Float.greatestFiniteMagnitude * 0.5 ? (bestVal - secondVal) : 0
        }

        let langTag = ids.count > 0 ? tokenAt(ids[0]) : ""
        let emotionTag = ids.count > 1 ? tokenAt(ids[1]) : ""
        let eventTag = ids.count > 2 ? tokenAt(ids[2]) : ""
        let detectedLang = Self.parseLangTag(langTag)

        var piece = ""
        piece.reserveCapacity(ids.count * 2)
        var prevId = -1
        var logProbSum: Float = 0
        var marginSum: Float = 0
        var emittedCount: Int = 0
        if ids.count > 4 {
            for i in 4..<ids.count {
                let tid = ids[i]
                if tid != 0 && tid != prevId {
                    let tok = tokenAt(tid)
                    if !(tok.hasPrefix("<|") && tok.hasSuffix("|>")) {
                        piece.append(tok)
                        let base = i * vocabSize
                        let maxVal = frameBestVals[i]
                        var sumExp: Float = 0
                        for v in 0..<vocabSize {
                            sumExp += expf(ptr[base + v] - maxVal)
                        }
                        let logProb = -logf(max(sumExp, 1e-12))
                        logProbSum += logProb
                        marginSum += frameMargins[i]
                        emittedCount += 1
                    }
                }
                prevId = tid
            }
        }
        let avgLogProb: Float = emittedCount > 0 ? (logProbSum / Float(emittedCount)) : -1.5
        let avgMargin: Float = emittedCount > 0 ? (marginSum / Float(emittedCount)) : 0.0
        let text = piece.replacingOccurrences(of: "\u{2581}", with: " ").trimmingCharacters(in: .whitespacesAndNewlines)
        let contentChars = text.filter { $0.isLetter || $0.isNumber }.count
        let isNonSpeech = Self.nonSpeechEvents.contains(eventTag) || detectedLang == "nospeech"
        let isSpeech = !isNonSpeech || contentChars >= 4

        let elapsedMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - startNs) / 1_000_000))
        let rtf = durationSec > 0 ? (Double(elapsedMs) / 1000.0) / durationSec : 0

        return SenseVoiceResult(
            text: (detectedLang == "nospeech" && contentChars < 3) ? "" : text,
            detectedLanguageCode: detectedLang,
            emotionTag: emotionTag,
            eventTag: eventTag,
            isSpeechEvent: isSpeech,
            audioDurationSec: durationSec,
            featureTimeMs: featMs,
            inferenceTimeMs: elapsedMs,
            rtf: rtf,
            avgLogProb: avgLogProb,
            avgMargin: avgMargin
        )
    }

    public func close() {
        lock.lock()
        defer { lock.unlock() }
        if !closed {
            closed = true
            session.close()
        }
    }

    private func tokenAt(_ id: Int) -> String {
        if id >= 0 && id < idToToken.count { return idToToken[id] }
        return ""
    }

    private static func mapLanguage(_ lang: CohereLanguage) -> String {
        switch lang {
        case .zh: return "zh"
        case .en: return "en"
        case .ja: return "ja"
        case .ko: return "ko"
        default: return "auto"
        }
    }

    private static func parseLangTag(_ tag: String) -> String {
        if tag.hasPrefix("<|") && tag.hasSuffix("|>") && tag.count > 4 {
            let start = tag.index(tag.startIndex, offsetBy: 2)
            let end = tag.index(tag.endIndex, offsetBy: -2)
            return String(tag[start..<end]).lowercased()
        }
        return "auto"
    }

    private static func parseFloatCsv(_ raw: String) -> [Float] {
        raw.split(separator: ",").compactMap { Float($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
    }

    private static func loadTokens(from url: URL) throws -> [String] {
        let content = try String(contentsOf: url, encoding: .utf8)
        var map: [Int: String] = [:]
        var maxId = -1
        for rawLine in content.components(separatedBy: .newlines) {
            let line = rawLine.trimmingCharacters(in: CharacterSet(charactersIn: "\r\n"))
            if line.isEmpty { continue }
            guard let spaceIdx = line.lastIndex(of: " "), spaceIdx > line.startIndex else { continue }
            let tok = String(line[line.startIndex..<spaceIdx])
            let idStart = line.index(after: spaceIdx)
            let idStr = String(line[idStart...]).trimmingCharacters(in: .whitespaces)
            guard let id = Int(idStr) else { continue }
            map[id] = tok
            if id > maxId { maxId = id }
        }
        guard maxId >= 0 else {
            throw NSError(
                domain: "com.cohere.transcribe.sensevoice",
                code: 5,
                userInfo: [NSLocalizedDescriptionKey: "Empty or invalid SenseVoice tokens.txt"]
            )
        }
        var arr = [String](repeating: "", count: maxId + 1)
        for (k, v) in map {
            arr[k] = v
        }
        return arr
    }
}
