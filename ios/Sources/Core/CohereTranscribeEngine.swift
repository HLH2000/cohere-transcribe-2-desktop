import Foundation
import Accelerate

public struct ModelPaths: Equatable, Sendable {
    public let encoderURL: URL
    public let decoderURL: URL
    public let tokensURL: URL
    public let layoutName: String

    public init(encoderURL: URL, decoderURL: URL, tokensURL: URL, layoutName: String) {
        self.encoderURL = encoderURL
        self.decoderURL = decoderURL
        self.tokensURL = tokensURL
        self.layoutName = layoutName
    }

    public func existsAll() -> Bool {
        let fm = FileManager.default
        return fm.fileExists(atPath: encoderURL.path) &&
            fm.fileExists(atPath: decoderURL.path) &&
            fm.fileExists(atPath: tokensURL.path)
    }

    public static func resolveFromDirectory(_ dir: URL) -> ModelPaths? {
        let fm = FileManager.default
        var isDir: ObjCBool = false
        guard fm.fileExists(atPath: dir.path, isDirectory: &isDir), isDir.boolValue else { return nil }
        let tokens = dir.appendingPathComponent("tokens.txt")
        guard fm.fileExists(atPath: tokens.path) else { return nil }

        let candidates: [(String, String, String)] = [
            ("cohere-encoder.int8.onnx", "cohere-decoder.int8.onnx", "sherpa-onnx Nano INT8"),
            ("encoder.int8.onnx", "decoder.int8.onnx", "Cohere 2.0 INT8"),
            ("cohere-encoder.onnx", "cohere-decoder.onnx", "sherpa-onnx Nano FP32"),
            ("encoder.onnx", "decoder.onnx", "Cohere 2.0 ONNX")
        ]
        for (encName, decName, label) in candidates {
            let enc = dir.appendingPathComponent(encName)
            let dec = dir.appendingPathComponent(decName)
            if fm.fileExists(atPath: enc.path) && fm.fileExists(atPath: dec.path) {
                return ModelPaths(encoderURL: enc, decoderURL: dec, tokensURL: tokens, layoutName: label)
            }
        }
        return nil
    }
}

public struct SessionConfig: Sendable {
    public let numThreads: Int
    public let allowSpinning: Bool
    public let provider: CohereOrtProvider

    public init(
        numThreads: Int = 4,
        allowSpinning: Bool = false,
        provider: CohereOrtProvider = .CPU
    ) {
        self.numThreads = numThreads
        self.allowSpinning = allowSpinning
        self.provider = provider
    }
}

public struct ModelMetadataInfo: Equatable, Sendable {
    public let layoutName: String
    public let encoderInputName: String
    public let crossKOutputName: String
    public let crossVOutputName: String
    public let cacheShape: [Int64]
    public let maxSeqLen: Int
    public let vocabSize: Int
    public let providerLabel: String
}

public struct TranscriptionResult: Sendable {
    public let text: String
    public let audioDurationSec: Double
    public let inferenceTimeMs: Int64
    public let rtf: Double
    public let chunkCount: Int
    public let tokenCount: Int
    public let modelInfo: ModelMetadataInfo
    public let featureTimeMs: Int64
    public let encoderTimeMs: Int64
    public let decoderTimeMs: Int64
    public let firstTokenLatencyMs: Int64
    public let avgLogProb: Float
    public let noSpeechProb: Float

    public init(
        text: String,
        audioDurationSec: Double,
        inferenceTimeMs: Int64,
        rtf: Double,
        chunkCount: Int,
        tokenCount: Int,
        modelInfo: ModelMetadataInfo,
        featureTimeMs: Int64,
        encoderTimeMs: Int64,
        decoderTimeMs: Int64,
        firstTokenLatencyMs: Int64,
        avgLogProb: Float = 0,
        noSpeechProb: Float = 0
    ) {
        self.text = text
        self.audioDurationSec = audioDurationSec
        self.inferenceTimeMs = inferenceTimeMs
        self.rtf = rtf
        self.chunkCount = chunkCount
        self.tokenCount = tokenCount
        self.modelInfo = modelInfo
        self.featureTimeMs = featureTimeMs
        self.encoderTimeMs = encoderTimeMs
        self.decoderTimeMs = decoderTimeMs
        self.firstTokenLatencyMs = firstTokenLatencyMs
        self.avgLogProb = avgLogProb
        self.noSpeechProb = noSpeechProb
    }
}

/// Thread-safe on-device inference engine for Cohere Transcribe 2.0 (Nano 450M & Full 2.1B ONNX).
/// Uses `CohereOrtSession` with zero-copy 5D GQA KV-cache tensor handoff across decode steps.
public final class CohereTranscribeEngine {
    public let modelPaths: ModelPaths
    public let metadata: ModelMetadataInfo

    private let encoderSession: CohereOrtSession
    private let decoderSession: CohereOrtSession
    private let tokenizer: CohereTokenizer
    private let featureExtractor = CohereMelFeatureExtractor()
    private let lock = NSLock()
    private var closed = false

    private let encoderInputName: String
    private let crossKOutName: String
    private let crossVOutName: String

    private let decTokensName: String
    private let decSelfKInName: String
    private let decSelfVInName: String
    private let decCrossKInName: String
    private let decCrossVInName: String
    private let decOffsetInName: String
    private let decLogitsOutName: String
    private let decSelfKOutName: String
    private let decSelfVOutName: String

    private let cacheShape: [Int64]
    private let cacheShapeNumbers: [NSNumber]
    private let zeroCacheData: Data
    private let maxSeqLen: Int
    private let singleTokenShape: [NSNumber] = [1, 1]
    private let scalarOffsetShape: [NSNumber] = []

    public init(modelPaths: ModelPaths, sessionConfig: SessionConfig = SessionConfig()) throws {
        guard modelPaths.existsAll() else {
            throw NSError(
                domain: "com.cohere.transcribe.engine",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: "Missing Cohere model files in \(modelPaths.encoderURL.deletingLastPathComponent().path)"]
            )
        }
        self.modelPaths = modelPaths
        self.tokenizer = try CohereTokenizer.fromFile(url: modelPaths.tokensURL)

        let enc = try CohereOrtSession(
            modelPath: modelPaths.encoderURL.path,
            numThreads: sessionConfig.numThreads,
            allowSpinning: sessionConfig.allowSpinning,
            provider: sessionConfig.provider
        )
        let dec: CohereOrtSession
        do {
            dec = try CohereOrtSession(
                modelPath: modelPaths.decoderURL.path,
                numThreads: sessionConfig.numThreads,
                allowSpinning: sessionConfig.allowSpinning,
                provider: sessionConfig.provider
            )
        } catch {
            enc.close()
            throw error
        }

        self.encoderSession = enc
        self.decoderSession = dec

        let encInputs = enc.inputNames
        let encOutputs = enc.outputNames
        guard !encInputs.isEmpty, encOutputs.count >= 2 else {
            enc.close()
            dec.close()
            throw NSError(
                domain: "com.cohere.transcribe.engine",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "Encoder must have >= 1 input and >= 2 outputs (cross_k, cross_v)"]
            )
        }
        self.encoderInputName = encInputs[0]
        self.crossKOutName = encOutputs.first(where: { $0.contains("cross_k") }) ?? encOutputs[0]
        self.crossVOutName = encOutputs.first(where: { $0.contains("cross_v") }) ?? encOutputs[1]

        let decInputs = dec.inputNames
        let decOutputs = dec.outputNames
        guard decInputs.count >= 6, decOutputs.count >= 3 else {
            enc.close()
            dec.close()
            throw NSError(
                domain: "com.cohere.transcribe.engine",
                code: 3,
                userInfo: [NSLocalizedDescriptionKey: "Decoder must have >= 6 inputs and >= 3 outputs"]
            )
        }
        self.decTokensName = decInputs.first(where: { $0.contains("token") }) ?? decInputs[0]
        self.decSelfKInName = decInputs.first(where: { $0.contains("self_k") }) ?? decInputs[1]
        self.decSelfVInName = decInputs.first(where: { $0.contains("self_v") }) ?? decInputs[2]
        self.decCrossKInName = decInputs.first(where: { $0.contains("cross_k") }) ?? decInputs[3]
        self.decCrossVInName = decInputs.first(where: { $0.contains("cross_v") }) ?? decInputs[4]
        self.decOffsetInName = decInputs.first(where: { $0.contains("offset") }) ?? decInputs[5]
        self.decLogitsOutName = decOutputs[0]
        self.decSelfKOutName = decOutputs[1]
        self.decSelfVOutName = decOutputs[2]

        guard let rawShapeNums = dec.inputShapesByName[decSelfKInName], rawShapeNums.count == 5 else {
            let found = dec.inputShapesByName[decSelfKInName] ?? []
            enc.close()
            dec.close()
            throw NSError(
                domain: "com.cohere.transcribe.engine",
                code: 4,
                userInfo: [NSLocalizedDescriptionKey: "Expected 5D self KV cache shape for '\(decSelfKInName)', got \(found)"]
            )
        }
        let resolvedShape = rawShapeNums.map { max(Int64(1), $0.int64Value) }
        self.cacheShape = resolvedShape
        self.cacheShapeNumbers = resolvedShape.map { NSNumber(value: $0) }
        self.maxSeqLen = Int(resolvedShape[3])

        let elementCount = resolvedShape.reduce(Int64(1)) { $0 * $1 }
        guard elementCount > 0 && elementCount <= Int64(Int32.max) else {
            enc.close()
            dec.close()
            throw NSError(
                domain: "com.cohere.transcribe.engine",
                code: 5,
                userInfo: [NSLocalizedDescriptionKey: "Invalid KV cache buffer element count: \(elementCount)"]
            )
        }
        self.zeroCacheData = Data(count: Int(elementCount) * MemoryLayout<Float>.size)

        self.metadata = ModelMetadataInfo(
            layoutName: modelPaths.layoutName,
            encoderInputName: encoderInputName,
            crossKOutputName: crossKOutName,
            crossVOutputName: crossVOutName,
            cacheShape: resolvedShape,
            maxSeqLen: maxSeqLen,
            vocabSize: tokenizer.vocabSize,
            providerLabel: enc.activeProviderLabel
        )
    }

    public func transcribe(
        audioSamples: [Float],
        language: CohereLanguage = .auto,
        mode: TranscriptMode = .clean,
        onPartialText: ((String) -> Void)? = nil,
        isCancelled: (() -> Bool)? = nil,
        onFirstToken: ((Int64) -> Void)? = nil,
        onChunkProgress: ((Int, Int) -> Void)? = nil,
        enableRepetitionGuard: Bool = false,
        maxTokensCap: Int? = nil,
        enableConfidenceGuard: Bool = true,
        chantMode: Bool = false
    ) throws -> TranscriptionResult {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else {
            throw NSError(
                domain: "com.cohere.transcribe.engine",
                code: 6,
                userInfo: [NSLocalizedDescriptionKey: "CohereTranscribeEngine has already been closed"]
            )
        }

        let startNs = DispatchTime.now().uptimeNanoseconds
        let durationSec = Double(audioSamples.count) / Double(featureExtractor.sampleRate)
        let chunks = CohereAudioChunker.splitIntoChunks(waveform: audioSamples, sampleRate: featureExtractor.sampleRate)
        if chunks.isEmpty {
            return TranscriptionResult(
                text: "",
                audioDurationSec: durationSec,
                inferenceTimeMs: 0,
                rtf: 0,
                chunkCount: 0,
                tokenCount: 0,
                modelInfo: metadata,
                featureTimeMs: 0,
                encoderTimeMs: 0,
                decoderTimeMs: 0,
                firstTokenLatencyMs: 0
            )
        }

        let promptIds = try tokenizer.buildV2PromptIds(language: language, mode: mode)
        let eosId = tokenizer.eosId
        let noSpeechId = tokenizer.noSpeechId
        var chunkTexts: [String] = []
        var totalTokens = 0
        var featureTimeNs: UInt64 = 0
        var encoderTimeNs: UInt64 = 0
        var decoderTimeNs: UInt64 = 0
        var firstTokenLatencyMs: Int64 = 0
        var weightedLogProbSum: Double = 0
        var maxNoSpeechProb: Float = 0

        for (chunkIdx, chunk) in chunks.enumerated() {
            if isCancelled?() == true { break }

            let featStart = DispatchTime.now().uptimeNanoseconds
            let mel = featureExtractor.extract(chunk)
            featureTimeNs += DispatchTime.now().uptimeNanoseconds - featStart

            if !mel.hasSignal || mel.numFrames < 2 {
                onChunkProgress?(chunkIdx + 1, chunks.count)
                continue
            }

            let prefix = chunkTexts.isEmpty ? "" : chunkTexts.joined(separator: " ") + " "
            let metrics = try decodeChunk(
                mel: mel,
                promptIds: promptIds,
                eosId: eosId,
                noSpeechId: noSpeechId,
                transcribeStartNs: startNs,
                captureFirstToken: firstTokenLatencyMs == 0,
                onFirstToken: { ttft in
                    if firstTokenLatencyMs == 0 {
                        firstTokenLatencyMs = ttft
                        onFirstToken?(ttft)
                    }
                },
                onPartialTokens: onPartialText.map { callback in
                    { partialIds in
                        let partial = self.tokenizer.decodeIds(partialIds)
                        if !partial.isEmpty {
                            callback(prefix + partial)
                        }
                    }
                },
                isCancelled: isCancelled,
                enableRepetitionGuard: enableRepetitionGuard,
                maxTokensCap: maxTokensCap,
                enableConfidenceGuard: enableConfidenceGuard,
                chantMode: chantMode
            )

            encoderTimeNs += metrics.encoderNs
            decoderTimeNs += metrics.decoderNs
            if metrics.noSpeechProb > maxNoSpeechProb {
                maxNoSpeechProb = metrics.noSpeechProb
            }
            let rejected = enableConfidenceGuard && Self.shouldRejectChunk(
                tokenCount: metrics.tokenIds.count,
                avgLogProb: metrics.avgLogProb,
                noSpeechProb: metrics.noSpeechProb,
                chantMode: chantMode
            )
            if !rejected && !metrics.tokenIds.isEmpty {
                totalTokens += metrics.tokenIds.count
                weightedLogProbSum += Double(metrics.avgLogProb) * Double(metrics.tokenIds.count)
                let decoded = tokenizer.decodeIds(metrics.tokenIds).trimmingCharacters(in: .whitespacesAndNewlines)
                if !decoded.isEmpty {
                    chunkTexts.append(decoded)
                    onPartialText?(chunkTexts.joined(separator: " "))
                }
            }
            onChunkProgress?(chunkIdx + 1, chunks.count)
            if chunkIdx < chunks.count - 1 && isCancelled?() == true { break }
        }

        let elapsedMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - startNs) / 1_000_000))
        let rtf = durationSec > 0 ? (Double(elapsedMs) / 1000.0) / durationSec : 0
        let featureMs = Int64(featureTimeNs / 1_000_000)
        let encoderMs = encoderTimeNs > 0 ? max(Int64(1), Int64(encoderTimeNs / 1_000_000)) : 0
        let decoderMs = decoderTimeNs > 0 ? max(Int64(1), Int64(decoderTimeNs / 1_000_000)) : 0
        let overallAvgLogProb: Float = totalTokens > 0 ? Float(weightedLogProbSum / Double(totalTokens)) : 0

        return TranscriptionResult(
            text: chunkTexts.joined(separator: " "),
            audioDurationSec: durationSec,
            inferenceTimeMs: elapsedMs,
            rtf: rtf,
            chunkCount: chunks.count,
            tokenCount: totalTokens,
            modelInfo: metadata,
            featureTimeMs: featureMs,
            encoderTimeMs: encoderMs,
            decoderTimeMs: decoderMs,
            firstTokenLatencyMs: firstTokenLatencyMs,
            avgLogProb: overallAvgLogProb,
            noSpeechProb: maxNoSpeechProb
        )
    }

    private func decodeChunk(
        mel: MelFeatures,
        promptIds: [Int64],
        eosId: Int,
        noSpeechId: Int?,
        transcribeStartNs: UInt64,
        captureFirstToken: Bool,
        onFirstToken: ((Int64) -> Void)?,
        onPartialTokens: (([Int]) -> Void)?,
        isCancelled: (() -> Bool)?,
        enableRepetitionGuard: Bool,
        maxTokensCap: Int?,
        enableConfidenceGuard: Bool,
        chantMode: Bool = false
    ) throws -> (tokenIds: [Int], encoderNs: UInt64, decoderNs: UInt64, avgLogProb: Float, noSpeechProb: Float) {
        let encStart = DispatchTime.now().uptimeNanoseconds
        let melData = mel.data.withUnsafeBufferPointer { Data(buffer: $0) }
        let melTensor = try CohereOrtTensor(
            floatData: melData,
            shape: [1, NSNumber(value: mel.numMels), NSNumber(value: mel.numFrames)]
        )
        let encOutputs = try encoderSession.run(
            withInputs: [encoderInputName: melTensor],
            outputNames: [crossKOutName, crossVOutName]
        )
        let encoderNs = DispatchTime.now().uptimeNanoseconds - encStart
        let crossK = encOutputs[0]
        let crossV = encOutputs[1]

        let decStart = DispatchTime.now().uptimeNanoseconds
        let promptData = promptIds.withUnsafeBufferPointer { Data(buffer: $0) }
        let prefillTokens = try CohereOrtTensor(
            int64Data: promptData,
            shape: [1, NSNumber(value: promptIds.count)]
        )
        let initK = try CohereOrtTensor(floatData: zeroCacheData, shape: cacheShapeNumbers)
        let initV = try CohereOrtTensor(floatData: zeroCacheData, shape: cacheShapeNumbers)
        var zeroOffset: Int64 = 0
        let initOffset = try CohereOrtTensor(
            int64Data: Data(bytes: &zeroOffset, count: MemoryLayout<Int64>.size),
            shape: scalarOffsetShape
        )

        var currentOutputs = try decoderSession.run(
            withInputs: [
                decTokensName: prefillTokens,
                decSelfKInName: initK,
                decSelfVInName: initV,
                decCrossKInName: crossK,
                decCrossVInName: crossV,
                decOffsetInName: initOffset
            ],
            outputNames: [decLogitsOutName, decSelfKOutName, decSelfVOutName]
        )

        let prefillLogits = currentOutputs[0]
        let logitsShape = prefillLogits.shape
        guard logitsShape.count >= 3, let prefillPtr = prefillLogits.floatBytes else {
            throw NSError(
                domain: "com.cohere.transcribe.engine",
                code: 7,
                userInfo: [NSLocalizedDescriptionKey: "Unexpected decoder prefill logits shape: \(logitsShape)"]
            )
        }
        let seqLen = logitsShape[1].intValue
        let vocabSize = logitsShape[2].intValue
        var stats = argmaxWithLogProb(ptr: prefillPtr, position: max(0, seqLen - 1), vocabSize: vocabSize, noSpeechId: noSpeechId)
        let prefillNoSpeechProb = stats.noSpeechProb

        let prefillNoSpeechLimit: Float = chantMode ? 0.78 : 0.60
        if let noSpeechId, (stats.bestId == noSpeechId || (enableConfidenceGuard && prefillNoSpeechProb >= prefillNoSpeechLimit)) {
            let decoderNs = DispatchTime.now().uptimeNanoseconds - decStart
            return ([], encoderNs, decoderNs, -5.0, prefillNoSpeechProb)
        }

        var nextId = stats.bestId

        let rawBudget = max(32, Int(Double(mel.numFrames) / 100.0 * 12.0))
        let cappedBudget = maxTokensCap.map { min(rawBudget, max(8, $0)) } ?? rawBudget
        let maxNewTokens = max(1, min(cappedBudget, maxSeqLen - promptIds.count))
        var outputIds: [Int] = []
        outputIds.reserveCapacity(min(maxNewTokens, 128))
        var sumLogProb: Double = 0
        var currentOffset = Int64(promptIds.count)
        var firstTokenRecorded = !captureFirstToken

        for _ in 0..<maxNewTokens {
            if nextId == eosId || (noSpeechId != nil && nextId == noSpeechId) || isCancelled?() == true { break }
            if !firstTokenRecorded {
                firstTokenRecorded = true
                let ttftMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - transcribeStartNs) / 1_000_000))
                onFirstToken?(ttftMs)
            }
            outputIds.append(nextId)
            sumLogProb += Double(stats.bestLogProb)

            if enableRepetitionGuard, let trimLen = DecoderRepetitionGuard.detectLoopTrimLength(
                tokenIds: outputIds,
                minNGramRepeats: chantMode ? 4 : 3
            ) {
                if outputIds.count > trimLen {
                    outputIds.removeSubrange(trimLen..<outputIds.count)
                }
                break
            }

            if let onPartialTokens, (outputIds.count % 4 == 0 || outputIds.count == 1) {
                onPartialTokens(outputIds)
            }

            let selfK = currentOutputs[1]
            let selfV = currentOutputs[2]
            var singleTok = Int64(nextId)
            var stepOff = currentOffset
            let stepTokenTensor = try CohereOrtTensor(
                int64Data: Data(bytes: &singleTok, count: MemoryLayout<Int64>.size),
                shape: singleTokenShape
            )
            let stepOffsetTensor = try CohereOrtTensor(
                int64Data: Data(bytes: &stepOff, count: MemoryLayout<Int64>.size),
                shape: scalarOffsetShape
            )

            let nextOutputs = try decoderSession.run(
                withInputs: [
                    decTokensName: stepTokenTensor,
                    decSelfKInName: selfK,
                    decSelfVInName: selfV,
                    decCrossKInName: crossK,
                    decCrossVInName: crossV,
                    decOffsetInName: stepOffsetTensor
                ],
                outputNames: [decLogitsOutName, decSelfKOutName, decSelfVOutName]
            )
            currentOutputs = nextOutputs
            currentOffset += 1

            guard let stepPtr = currentOutputs[0].floatBytes else { break }
            stats = argmaxWithLogProb(ptr: stepPtr, position: 0, vocabSize: vocabSize, noSpeechId: nil)
            nextId = stats.bestId
        }

        let decoderNs = DispatchTime.now().uptimeNanoseconds - decStart
        let avgLogProb: Float = outputIds.isEmpty ? 0 : Float(sumLogProb / Double(outputIds.count))
        return (outputIds, encoderNs, decoderNs, avgLogProb, prefillNoSpeechProb)
    }

    private func argmaxWithLogProb(
        ptr: UnsafePointer<Float>,
        position: Int,
        vocabSize: Int,
        noSpeechId: Int?
    ) -> (bestId: Int, bestLogProb: Float, noSpeechProb: Float) {
        guard vocabSize > 0 else { return (0, 0, 0) }
        let basePtr = ptr.advanced(by: position * vocabSize)
        var maxVal: Float = -Float.infinity
        var maxIdx: vDSP_Length = 0
        vDSP_maxvi(basePtr, 1, &maxVal, &maxIdx, vDSP_Length(vocabSize))

        var sumExp: Double = 0
        for i in 0..<vocabSize {
            sumExp += exp(Double(basePtr[i] - maxVal))
        }
        let safeSum = max(1e-12, sumExp)
        let bestLogProb = Float(-log(safeSum))
        let noSpeechProb: Float
        if let noSpeechId, noSpeechId >= 0 && noSpeechId < vocabSize {
            let diff = Double(basePtr[noSpeechId] - maxVal)
            noSpeechProb = min(1, max(0, Float(exp(diff) / safeSum)))
        } else {
            noSpeechProb = 0
        }
        return (Int(maxIdx), bestLogProb, noSpeechProb)
    }

    public static func shouldRejectChunk(
        tokenCount: Int,
        avgLogProb: Float,
        noSpeechProb: Float,
        chantMode: Bool = false
    ) -> Bool {
        if tokenCount <= 0 { return true }
        if chantMode {
            if noSpeechProb >= 0.78 { return true }
            if avgLogProb < -1.80 { return true }
            return false
        }
        if noSpeechProb >= 0.60 { return true }
        if noSpeechProb >= 0.35 && avgLogProb < -0.95 { return true }
        if avgLogProb < -1.35 { return true }
        if tokenCount <= 3 && (avgLogProb < -1.25 || (avgLogProb < -1.00 && noSpeechProb >= 0.15)) { return true }
        return false
    }

    public func close() {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else { return }
        closed = true
        decoderSession.close()
        encoderSession.close()
    }

    deinit {
        close()
    }
}
