import Foundation
import Accelerate

public struct IOSMarianFileSpec: Sendable {
    public let fileName: String
    public let urlString: String
    public let approxBytes: Int64
}

/// Curated 6-layer MarianMT INT8 ONNX models (`Xenova/opus-mt-*`) running natively on iOS/iPadOS
/// via the bundled `onnxruntime.xcframework`.
public enum IOSMarianModelPack: String, CaseIterable, Identifiable, Codable, Sendable {
    case enZh = "opus-mt-en-zh"
    case zhEn = "opus-mt-zh-en"
    case mulEn = "opus-mt-mul-en"
    case enMul = "opus-mt-en-mul"
    case jaEn = "opus-mt-ja-en"
    case koEn = "opus-mt-ko-en"
    case itEn = "opus-mt-it-en"
    case zhJa = "opus-mt-tc-big-zh-ja"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .enZh: return "英文 → 中文（主力推薦）"
        case .zhEn: return "中文 → 英文（主力推薦）"
        case .mulEn: return "多語言 → 英文（樞紐必備）"
        case .enMul: return "英文 → 多語言（13 語擴充）"
        case .jaEn: return "日文 → 英文（日語專精）"
        case .koEn: return "韓文 → 英文（韓語專精）"
        case .itEn: return "義大利文 → 英文（義語專精）"
        case .zhJa: return "中文 → 日文（單跳直譯）"
        }
    }

    public var subtitleZh: String {
        switch self {
        case .enZh: return "約 114 MB • 6 層極速神經翻譯 + OpenCC 繁體中文"
        case .zhEn: return "約 114 MB • 繁／簡中文極速翻成英文"
        case .mulEn: return "約 112 MB • 支援日／韓／歐語翻英，並可串接英→中"
        case .enMul: return "約 112 MB • 支援英翻中／日／法／德／西／義／越／阿等 13 語"
        case .jaEn: return "約 110 MB • 日語高精度專包，串接英→中極速日翻中"
        case .koEn: return "約 114 MB • 韓語高精度專包，串接英→中極速韓翻中"
        case .itEn: return "約 131 MB • 義語專包（修正 Vaticani 等誤譯），串接英→中"
        case .zhJa: return "約 267 MB • tc-big 直譯中→日，省去英文樞紐延遲"
        }
    }

    public var shortBadgeZh: String {
        switch self {
        case .enZh: return "MarianMT 英→中"
        case .zhEn: return "MarianMT 中→英"
        case .mulEn: return "MarianMT 多語→英"
        case .enMul: return "MarianMT 英→多語"
        case .jaEn: return "MarianMT 日→英"
        case .koEn: return "MarianMT 韓→英"
        case .itEn: return "MarianMT 義→英"
        case .zhJa: return "MarianMT 中→日"
        }
    }

    public var repoId: String {
        if self == .zhJa {
            return "client-onnx-hub/opus-mt-tc-big-zh-ja"
        }
        return "Xenova/\(rawValue)"
    }

    public var totalApproxBytes: Int64 {
        files.reduce(0) { $0 + $1.approxBytes }
    }

    public var files: [IOSMarianFileSpec] {
        let base = "https://huggingface.co/\(repoId)/resolve/main"
        if self == .zhJa {
            return [
                IOSMarianFileSpec(fileName: "encoder_model_quantized.onnx", urlString: "\(base)/onnx/encoder_model_quantized.onnx", approxBytes: 109_777_905),
                IOSMarianFileSpec(fileName: "decoder_model_merged_quantized.onnx", urlString: "\(base)/onnx/decoder_model_merged_quantized.onnx", approxBytes: 168_365_284),
                IOSMarianFileSpec(fileName: "tokenizer.json", urlString: "\(base)/tokenizer.json", approxBytes: 1_500_000)
            ]
        }
        if self == .itEn {
            return [
                IOSMarianFileSpec(fileName: "encoder_model_quantized.onnx", urlString: "\(base)/onnx/encoder_model_quantized.onnx", approxBytes: 60_773_278),
                IOSMarianFileSpec(fileName: "decoder_model_merged_quantized.onnx", urlString: "\(base)/onnx/decoder_model_merged_quantized.onnx", approxBytes: 68_147_852),
                IOSMarianFileSpec(fileName: "tokenizer.json", urlString: "\(base)/tokenizer.json", approxBytes: 7_942_314)
            ]
        }
        return [
            IOSMarianFileSpec(fileName: "encoder_model_quantized.onnx", urlString: "\(base)/onnx/encoder_model_quantized.onnx", approxBytes: 52_500_000),
            IOSMarianFileSpec(fileName: "decoder_model_merged_quantized.onnx", urlString: "\(base)/onnx/decoder_model_merged_quantized.onnx", approxBytes: 60_000_000),
            IOSMarianFileSpec(fileName: "tokenizer.json", urlString: "\(base)/tokenizer.json", approxBytes: 6_000_000)
        ]
    }

    public func directoryURL() -> URL {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        return appSupport
            .appendingPathComponent("CohereTranscribe2", isDirectory: true)
            .appendingPathComponent("marian", isDirectory: true)
            .appendingPathComponent(rawValue, isDirectory: true)
    }

    public func isDownloaded() -> Bool {
        let dir = directoryURL()
        let fm = FileManager.default
        let enc = dir.appendingPathComponent("encoder_model_quantized.onnx")
        let dec = dir.appendingPathComponent("decoder_model_merged_quantized.onnx")
        let tok = dir.appendingPathComponent("tokenizer.json")
        guard let encAttr = try? fm.attributesOfItem(atPath: enc.path),
              let decAttr = try? fm.attributesOfItem(atPath: dec.path),
              let tokAttr = try? fm.attributesOfItem(atPath: tok.path),
              let encSize = encAttr[.size] as? Int64,
              let decSize = decAttr[.size] as? Int64,
              let tokSize = tokAttr[.size] as? Int64 else {
            return false
        }
        return encSize > 10_000_000 && decSize > 10_000_000 && tokSize > 100_000
    }
}

public enum IOSMarianRoutePlan: Equatable, Sendable {
    case sameLanguage
    case direct(pack: IOSMarianModelPack, prefixTag: String?)
    case pivotViaEnglish(firstPack: IOSMarianModelPack, secondPack: IOSMarianModelPack, secondPrefixTag: String?)
    case missingPacks(recommended: [IOSMarianModelPack], unsupportedReason: String?)
}

/// Low-level MarianMT INT8 ONNX seq2seq inference session using `CohereOrtSession` + Accelerate SIMD argmax.
public final class IOSMarianOnnxSession {
    private static let maxEncoderTokens = 256

    private let encoderSession: CohereOrtSession
    private let decoderSession: CohereOrtSession
    private let tokenizer: SentencePieceUnigramTokenizer
    private let lock = NSLock()
    private var closed = false

    private let numLayers: Int
    private let numHeads: Int64
    private let headDim: Int64

    private let decPastDecKNames: [String]
    private let decPastDecVNames: [String]
    private let decPastEncKNames: [String]
    private let decPastEncVNames: [String]
    private let decoderOutputNames: [String]

    private let emptyPastTensor: CohereOrtTensor
    private let useCacheFalseTensor: CohereOrtTensor
    private let useCacheTrueTensor: CohereOrtTensor
    private let singleStepShape: [NSNumber] = [1, 1]

    public let label: String

    public init(directoryURL: URL, numThreads: Int = 4, label: String = "MarianMT 離線") throws {
        let encURL = directoryURL.appendingPathComponent("encoder_model_quantized.onnx")
        let decURL = directoryURL.appendingPathComponent("decoder_model_merged_quantized.onnx")
        let tokURL = directoryURL.appendingPathComponent("tokenizer.json")

        self.label = label
        self.tokenizer = try SentencePieceUnigramTokenizer.fromFile(url: tokURL)
        self.encoderSession = try CohereOrtSession(
            modelPath: encURL.path,
            numThreads: numThreads,
            allowSpinning: false,
            provider: .CPU
        )
        do {
            self.decoderSession = try CohereOrtSession(
                modelPath: decURL.path,
                numThreads: numThreads,
                allowSpinning: false,
                provider: .CPU
            )
        } catch {
            encoderSession.close()
            throw error
        }

        let pastKeyInputs = decoderSession.inputNames.filter {
            $0.hasPrefix("past_key_values.") && $0.hasSuffix(".decoder.key")
        }
        guard !pastKeyInputs.isEmpty else {
            encoderSession.close()
            decoderSession.close()
            throw NSError(
                domain: "com.cohere.transcribe.marian",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "MarianMT decoder missing past_key_values.*.decoder.key"]
            )
        }
        self.numLayers = pastKeyInputs.count
        let kvShape = decoderSession.inputShapesByName["past_key_values.0.decoder.key"] ?? []
        self.numHeads = kvShape.count >= 2 && kvShape[1].int64Value > 0 ? kvShape[1].int64Value : 8
        self.headDim = kvShape.count >= 4 && kvShape[3].int64Value > 0 ? kvShape[3].int64Value : 64

        self.decPastDecKNames = (0..<numLayers).map { "past_key_values.\($0).decoder.key" }
        self.decPastDecVNames = (0..<numLayers).map { "past_key_values.\($0).decoder.value" }
        self.decPastEncKNames = (0..<numLayers).map { "past_key_values.\($0).encoder.key" }
        self.decPastEncVNames = (0..<numLayers).map { "past_key_values.\($0).encoder.value" }

        var outs = ["logits"]
        for layer in 0..<numLayers {
            outs.append("present.\(layer).decoder.key")
            outs.append("present.\(layer).decoder.value")
            outs.append("present.\(layer).encoder.key")
            outs.append("present.\(layer).encoder.value")
        }
        self.decoderOutputNames = outs

        self.emptyPastTensor = try CohereOrtTensor(
            floatData: Data(),
            shape: [1, NSNumber(value: numHeads), 0, NSNumber(value: headDim)]
        )
        var falseByte: UInt8 = 0
        var trueByte: UInt8 = 1
        self.useCacheFalseTensor = try CohereOrtTensor(boolData: Data(bytes: &falseByte, count: 1), shape: [1])
        self.useCacheTrueTensor = try CohereOrtTensor(boolData: Data(bytes: &trueByte, count: 1), shape: [1])

        // Prime ORT CPU arena with a 2-token warm-up
        _ = try? translateChunk("Hi", targetPrefixTag: nil, maxNewTokens: 2)
    }

    public func translateChunk(_ text: String, targetPrefixTag: String? = nil, maxNewTokens: Int = 96) throws -> String {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else {
            throw NSError(domain: "com.cohere.transcribe.marian", code: 3, userInfo: [NSLocalizedDescriptionKey: "MarianMT session closed"])
        }

        let rawIds = tokenizer.encode(text, targetPrefixTag: targetPrefixTag)
        guard !rawIds.isEmpty else { return "" }

        let capped = Array(rawIds.prefix(Self.maxEncoderTokens - 1))
        let eosId = tokenizer.eosId
        let padId = tokenizer.padId
        let unkId = tokenizer.unkId

        var encIds = capped.map { Int64($0) }
        encIds.append(Int64(eosId))
        let encLen = encIds.count
        let encMask = Array(repeating: Int64(1), count: encLen)

        let encIdsData = encIds.withUnsafeBufferPointer { Data(buffer: $0) }
        let encMaskData = encMask.withUnsafeBufferPointer { Data(buffer: $0) }
        let encShape: [NSNumber] = [1, NSNumber(value: encLen)]

        let encIdsTensor = try CohereOrtTensor(int64Data: encIdsData, shape: encShape)
        let encMaskTensor = try CohereOrtTensor(int64Data: encMaskData, shape: encShape)

        let encOut = try encoderSession.run(
            withInputs: ["input_ids": encIdsTensor, "attention_mask": encMaskTensor],
            outputNames: ["last_hidden_state"]
        )
        let encHidden = encOut[0]

        let tokenBudget = min(maxNewTokens, max(20, capped.count * 3 + 16))

        // Prefill step: input_ids = [padId] (decoder_start_token_id)
        var startId = Int64(padId)
        let startTensor = try CohereOrtTensor(int64Data: Data(bytes: &startId, count: MemoryLayout<Int64>.size), shape: singleStepShape)

        var decInputs = [String: CohereOrtTensor](minimumCapacity: numLayers * 4 + 4)
        decInputs["encoder_attention_mask"] = encMaskTensor
        decInputs["input_ids"] = startTensor
        decInputs["encoder_hidden_states"] = encHidden
        decInputs["use_cache_branch"] = useCacheFalseTensor
        for layer in 0..<numLayers {
            decInputs[decPastDecKNames[layer]] = emptyPastTensor
            decInputs[decPastDecVNames[layer]] = emptyPastTensor
            decInputs[decPastEncKNames[layer]] = emptyPastTensor
            decInputs[decPastEncVNames[layer]] = emptyPastTensor
        }

        let prefillOutputs = try decoderSession.run(withInputs: decInputs, outputNames: decoderOutputNames)
        var nextId = argmaxExcluding(prefillOutputs[0], padId: padId, unkId: unkId)

        // Extract cached cross-attention K/V tensors from prefill (index layout: 1 + layer*4 + {0:decK, 1:decV, 2:encK, 3:encV})
        var crossKeys: [CohereOrtTensor] = []
        var crossVals: [CohereOrtTensor] = []
        crossKeys.reserveCapacity(numLayers)
        crossVals.reserveCapacity(numLayers)
        for layer in 0..<numLayers {
            let base = 1 + layer * 4
            crossKeys.append(prefillOutputs[base + 2])
            crossVals.append(prefillOutputs[base + 3])
        }

        var currentOutputs = prefillOutputs
        var generated: [Int] = []
        generated.reserveCapacity(min(tokenBudget, 96))

        for step in 0..<tokenBudget {
            if nextId == eosId { break }
            generated.append(nextId)

            if let trimLen = DecoderRepetitionGuard.detectLoopTrimLength(tokenIds: generated) {
                if generated.count > trimLen {
                    generated.removeSubrange(trimLen..<generated.count)
                }
                break
            }
            if step == tokenBudget - 1 { break }

            var tokId = Int64(nextId)
            let stepTensor = try CohereOrtTensor(int64Data: Data(bytes: &tokId, count: MemoryLayout<Int64>.size), shape: singleStepShape)

            decInputs.removeAll(keepingCapacity: true)
            decInputs["encoder_attention_mask"] = encMaskTensor
            decInputs["input_ids"] = stepTensor
            decInputs["encoder_hidden_states"] = encHidden
            decInputs["use_cache_branch"] = useCacheTrueTensor
            for layer in 0..<numLayers {
                let base = 1 + layer * 4
                decInputs[decPastDecKNames[layer]] = currentOutputs[base]
                decInputs[decPastDecVNames[layer]] = currentOutputs[base + 1]
                decInputs[decPastEncKNames[layer]] = crossKeys[layer]
                decInputs[decPastEncVNames[layer]] = crossVals[layer]
            }

            currentOutputs = try decoderSession.run(withInputs: decInputs, outputNames: decoderOutputNames)
            nextId = argmaxExcluding(currentOutputs[0], padId: padId, unkId: unkId)
        }

        return tokenizer.decode(generated)
    }

    private func argmaxExcluding(_ logitsTensor: CohereOrtTensor, padId: Int, unkId: Int) -> Int {
        let shape = logitsTensor.shape
        guard shape.count >= 3, let ptr = logitsTensor.floatBytes else { return tokenizer.eosId }
        let seqLen = shape[1].intValue
        let vocab = shape[2].intValue
        guard vocab > 0 else { return tokenizer.eosId }

        let basePtr = ptr.advanced(by: max(0, seqLen - 1) * vocab)
        var maxVal: Float = -Float.infinity
        var maxIdx: vDSP_Length = 0
        vDSP_maxvi(basePtr, 1, &maxVal, &maxIdx, vDSP_Length(vocab))
        let topIdx = Int(maxIdx)
        if topIdx != padId && topIdx != unkId {
            return topIdx
        }

        // Rare fallback if pad/unk won argmax: linear scan skipping padId & unkId
        var bestIdx = tokenizer.eosId
        var bestVal: Float = -Float.infinity
        for i in 0..<vocab where i != padId && i != unkId {
            let v = basePtr[i]
            if v > bestVal {
                bestVal = v
                bestIdx = i
            }
        }
        return bestIdx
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

/// Primary iOS/iPadOS offline MarianMT INT8 ONNX manager with resumable downloads,
/// 2-session LRU pool (Jetsam-friendly), automatic English pivoting, and LRU cache.
public final class IOSMarianOnnxTranslator: ObservableObject {
    private static let maxLoadedSessions = 2
    private static let maxCacheEntries = 256
    private static let maxCharsPerChunk = 240

    @Published public private(set) var installedPacks: Set<IOSMarianModelPack> = []
    @Published public private(set) var activeDownloadPack: IOSMarianModelPack?
    @Published public private(set) var downloadFraction: Double = 0
    @Published public private(set) var downloadStatusText: String = ""
    @Published public private(set) var lastError: String?
    @Published public private(set) var isBatchDownloading: Bool = false
    @Published public private(set) var batchCompletedCount: Int = 0
    @Published public private(set) var batchTotalCount: Int = IOSMarianModelPack.allCases.count
    @Published public private(set) var batchCurrentPackName: String = ""
    @Published public private(set) var batchError: String?

    public var isAllPacksInstalled: Bool {
        IOSMarianModelPack.allCases.allSatisfy { installedPacks.contains($0) }
    }

    private let sessionLock = NSLock()
    private var loadedSessions: [IOSMarianModelPack: IOSMarianOnnxSession] = [:]
    private var sessionLruOrder: [IOSMarianModelPack] = []
    private var cachedInstalledPacks: Set<IOSMarianModelPack> = []

    private let cacheLock = NSLock()
    private var cacheMap: [String: TranslationOutput] = [:]
    private var cacheOrder: [String] = []

    private var downloadTask: Task<Void, Never>?

    public var hasAnyInstalledPack: Bool {
        sessionLock.lock()
        defer { sessionLock.unlock() }
        return !cachedInstalledPacks.isEmpty
    }

    public init() {
        let initial = Set(IOSMarianModelPack.allCases.filter { $0.isDownloaded() })
        self.installedPacks = initial
        self.cachedInstalledPacks = initial
    }

    @MainActor
    public func refreshInstalledPacks() {
        let fresh = Set(IOSMarianModelPack.allCases.filter { $0.isDownloaded() })
        sessionLock.lock()
        cachedInstalledPacks = fresh
        sessionLock.unlock()
        installedPacks = fresh
    }

    public func evictAllSessions() {
        sessionLock.lock()
        let old = Array(loadedSessions.values)
        loadedSessions.removeAll()
        sessionLruOrder.removeAll()
        sessionLock.unlock()
        for s in old { s.close() }
    }

    @MainActor
    public func cancelDownload() {
        downloadTask?.cancel()
        downloadTask = nil
        activeDownloadPack = nil
        isBatchDownloading = false
        downloadFraction = 0
        downloadStatusText = "已取消下載"
    }

    @MainActor
    public func cancelAllBatchDownloads() {
        cancelDownload()
        batchError = "已取消批次下載"
    }

    private func performPackDownload(_ pack: IOSMarianModelPack) async throws {
        let dir = pack.directoryURL()
        let fm = FileManager.default
        try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        let totalExpected = max(Int64(1), pack.totalApproxBytes)
        var completedBefore: Int64 = 0

        for spec in pack.files {
            try Task.checkCancellation()
            let finalURL = dir.appendingPathComponent(spec.fileName)
            let minValid: Int64 = spec.fileName.hasSuffix(".onnx") ? 10_000_000 : 100_000
            if let attr = try? fm.attributesOfItem(atPath: finalURL.path),
               let sz = attr[.size] as? Int64, sz >= minValid {
                completedBefore += sz
                continue
            }

            guard let url = URL(string: spec.urlString) else {
                throw NSError(domain: "com.cohere.transcribe.marian", code: 10, userInfo: [NSLocalizedDescriptionKey: "無效的下載網址"])
            }
            await MainActor.run {
                self.downloadStatusText = "下載 \(pack.shortBadgeZh)：\(spec.fileName)"
            }

            let (bytes, response) = try await URLSession.shared.bytes(from: url)
            if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                throw NSError(domain: "com.cohere.transcribe.marian", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "下載失敗 (\(spec.fileName))：HTTP \(http.statusCode)"])
            }

            let partURL = dir.appendingPathComponent("\(spec.fileName).part")
            if fm.fileExists(atPath: partURL.path) { try? fm.removeItem(at: partURL) }
            fm.createFile(atPath: partURL.path, contents: nil)
            let handle = try FileHandle(forWritingTo: partURL)
            defer { try? handle.close() }

            var chunk = Data()
            chunk.reserveCapacity(128 * 1024)
            var writtenForFile: Int64 = 0
            var lastEmit = DispatchTime.now().uptimeNanoseconds

            for try await byte in bytes {
                try Task.checkCancellation()
                chunk.append(byte)
                if chunk.count >= 128 * 1024 {
                    try handle.write(contentsOf: chunk)
                    writtenForFile += Int64(chunk.count)
                    chunk.removeAll(keepingCapacity: true)

                    let now = DispatchTime.now().uptimeNanoseconds
                    if now - lastEmit >= 180_000_000 {
                        lastEmit = now
                        let frac = min(1.0, Double(completedBefore + writtenForFile) / Double(totalExpected))
                        await MainActor.run {
                            self.downloadFraction = frac
                            self.downloadStatusText = "\(pack.shortBadgeZh) • \(Int(frac * 100))%"
                        }
                    }
                }
            }
            if !chunk.isEmpty {
                try handle.write(contentsOf: chunk)
                writtenForFile += Int64(chunk.count)
            }
            try handle.close()

            if fm.fileExists(atPath: finalURL.path) { try fm.removeItem(at: finalURL) }
            try fm.moveItem(at: partURL, to: finalURL)
            completedBefore += writtenForFile
        }
    }

    @MainActor
    public func downloadPack(_ pack: IOSMarianModelPack) {
        guard activeDownloadPack == nil && !isBatchDownloading else { return }
        activeDownloadPack = pack
        downloadFraction = 0
        downloadStatusText = "準備下載 \(pack.shortBadgeZh)..."
        lastError = nil

        downloadTask = Task.detached(priority: .userInitiated) { [weak self] in
            guard let self else { return }
            do {
                try await self.performPackDownload(pack)
                await MainActor.run {
                    self.activeDownloadPack = nil
                    self.downloadFraction = 1.0
                    self.downloadStatusText = "\(pack.shortBadgeZh) 已就緒"
                    self.refreshInstalledPacks()
                }
            } catch is CancellationError {
                await MainActor.run {
                    self.activeDownloadPack = nil
                    self.downloadStatusText = "下載已取消"
                }
            } catch {
                await MainActor.run {
                    self.activeDownloadPack = nil
                    self.lastError = error.localizedDescription
                    self.downloadStatusText = "下載失敗"
                }
            }
        }
    }

    @MainActor
    public func downloadAllPacks() {
        guard activeDownloadPack == nil && !isBatchDownloading else { return }
        isBatchDownloading = true
        batchCompletedCount = 0
        batchTotalCount = IOSMarianModelPack.allCases.count
        batchCurrentPackName = ""
        batchError = nil
        lastError = nil

        downloadTask = Task.detached(priority: .userInitiated) { [weak self] in
            guard let self else { return }
            let packs = IOSMarianModelPack.allCases
            var done = 0
            do {
                for pack in packs {
                    try Task.checkCancellation()
                    if pack.isDownloaded() {
                        done += 1
                        let c = done
                        await MainActor.run {
                            self.batchCompletedCount = c
                        }
                        continue
                    }
                    await MainActor.run {
                        self.activeDownloadPack = pack
                        self.downloadFraction = 0
                        self.batchCurrentPackName = pack.shortBadgeZh
                    }
                    try await self.performPackDownload(pack)
                    done += 1
                    let c = done
                    await MainActor.run {
                        self.batchCompletedCount = c
                        self.refreshInstalledPacks()
                    }
                }
                await MainActor.run {
                    self.activeDownloadPack = nil
                    self.isBatchDownloading = false
                    self.batchCurrentPackName = ""
                    self.downloadFraction = 1.0
                    self.refreshInstalledPacks()
                }
            } catch is CancellationError {
                await MainActor.run {
                    self.activeDownloadPack = nil
                    self.isBatchDownloading = false
                    self.batchError = "已取消批次下載"
                }
            } catch {
                await MainActor.run {
                    self.activeDownloadPack = nil
                    self.isBatchDownloading = false
                    self.batchError = error.localizedDescription
                    self.lastError = error.localizedDescription
                }
            }
        }
    }

    @MainActor
    public func deleteAllPacks() {
        for pack in IOSMarianModelPack.allCases {
            deletePack(pack)
        }
    }

    @MainActor
    public func deletePack(_ pack: IOSMarianModelPack) {
        sessionLock.lock()
        let old = loadedSessions.removeValue(forKey: pack)
        sessionLruOrder.removeAll { $0 == pack }
        sessionLock.unlock()
        old?.close()

        try? FileManager.default.removeItem(at: pack.directoryURL())
        clearCache()
        refreshInstalledPacks()
    }

    public func warmUp(sourceHint: CohereLanguage, targetLanguage: TargetLanguage, numThreads: Int) {
        let installed = Set(IOSMarianModelPack.allCases.filter { $0.isDownloaded() })
        guard !installed.isEmpty else { return }
        let srcBase = sourceHint == .auto ? (targetLanguage == .en ? "zh" : "en") : sourceHint.code
        let tgtBase = Self.normalizeBase(targetLanguage.code)
        let plan = Self.planRoute(sourceBase: srcBase, targetBase: tgtBase, targetLanguage: targetLanguage, installedPacks: installed)
        Task.detached(priority: .utility) { [weak self] in
            guard let self else { return }
            switch plan {
            case .direct(let pack, _):
                _ = try? self.getOrLoadSession(pack: pack, numThreads: numThreads)
            case .pivotViaEnglish(let first, let second, _):
                _ = try? self.getOrLoadSession(pack: first, numThreads: numThreads)
                _ = try? self.getOrLoadSession(pack: second, numThreads: numThreads)
            default:
                break
            }
        }
    }

    public func translate(
        text: String,
        sourceLanguage: CohereLanguage,
        targetLanguage: TargetLanguage,
        convertChineseToTraditional: Bool,
        isInterim: Bool = false,
        numThreads: Int = 4,
        bypassCache: Bool = false,
        glossaryHash: String = ""
    ) async throws -> TranslationOutput {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else {
            return TranslationOutput(translatedText: "", detectedSourceLanguageCode: sourceLanguage.code, usedBackendLabel: "MarianMT 離線", detectedConfidence: 0)
        }

        let detected = IOSOfflineLanguageDetector.detectBaseCode(clean, configuredSource: sourceLanguage)
        let srcBase = detected.code
        let tgtBase = Self.normalizeBase(targetLanguage.code)

        let forceTwFlag = targetLanguage == .zhTW || convertChineseToTraditional
        let cacheKey = "\(srcBase)\u{1F}\(targetLanguage.code)\u{1F}\(forceTwFlag)\u{1F}\(glossaryHash)\u{1F}\(clean)"
        if !bypassCache, let cached = getCache(cacheKey) {
            return cached
        }

        let installed = Set(IOSMarianModelPack.allCases.filter { $0.isDownloaded() })
        let plan = Self.planRoute(sourceBase: srcBase, targetBase: tgtBase, targetLanguage: targetLanguage, installedPacks: installed)

        let result: TranslationOutput = try await Task.detached(priority: .userInitiated) { [weak self] in
            guard let self else { throw CancellationError() }
            switch plan {
            case .sameLanguage:
                let outText = (targetLanguage == .zhTW)
                    ? OpenCcBundleLoader.shared.toTraditional(clean)
                    : clean
                return TranslationOutput(
                    translatedText: outText,
                    detectedSourceLanguageCode: srcBase,
                    usedBackendLabel: targetLanguage == .zhTW ? "OpenCC 繁中轉換" : "原語言直出",
                    detectedConfidence: detected.confidence
                )

            case .missingPacks(let recommended, let unsupportedReason):
                let msg = unsupportedReason ?? {
                    let names = recommended.map(\.shortBadgeZh).joined(separator: " + ")
                    return "尚未下載所需 MarianMT 語言包（\(names)），請至「模型與設定」下載"
                }()
                throw NSError(domain: "com.cohere.transcribe.marian", code: 20, userInfo: [NSLocalizedDescriptionKey: msg])

            case .direct(let pack, let prefixTag):
                let session = try self.getOrLoadSession(pack: pack, numThreads: numThreads)
                let rawOut = try self.runChunked(session: session, text: clean, prefixTag: prefixTag, targetBase: tgtBase, isInterim: isInterim)
                let finalText = (targetLanguage == .zhTW)
                    ? OpenCcBundleLoader.shared.toTraditional(rawOut)
                    : rawOut
                let badge = (srcBase == "la") ? "\(pack.shortBadgeZh) (拉丁備援)" : pack.shortBadgeZh
                return TranslationOutput(
                    translatedText: finalText,
                    detectedSourceLanguageCode: srcBase,
                    usedBackendLabel: badge,
                    detectedConfidence: detected.confidence
                )

            case .pivotViaEnglish(let firstPack, let secondPack, let secondPrefixTag):
                let s1 = try self.getOrLoadSession(pack: firstPack, numThreads: numThreads)
                let enPivot = try self.runChunked(session: s1, text: clean, prefixTag: nil, targetBase: "en", isInterim: isInterim)
                guard !enPivot.isEmpty else {
                    return TranslationOutput(translatedText: "", detectedSourceLanguageCode: srcBase, usedBackendLabel: "MarianMT 樞紐", detectedConfidence: detected.confidence)
                }
                let s2 = try self.getOrLoadSession(pack: secondPack, numThreads: numThreads)
                let rawOut = try self.runChunked(session: s2, text: enPivot, prefixTag: secondPrefixTag, targetBase: tgtBase, isInterim: isInterim)
                let finalText = (targetLanguage == .zhTW)
                    ? OpenCcBundleLoader.shared.toTraditional(rawOut)
                    : rawOut
                let badge = (srcBase == "la")
                    ? "MarianMT 樞紐 (la→en→\(tgtBase), 拉丁備援)"
                    : "MarianMT 樞紐 (\(srcBase)→en→\(tgtBase))"
                return TranslationOutput(
                    translatedText: finalText,
                    detectedSourceLanguageCode: srcBase,
                    usedBackendLabel: badge,
                    detectedConfidence: detected.confidence
                )
            }
        }.value

        if !bypassCache && !isInterim && !result.translatedText.isEmpty {
            putCache(cacheKey, result)
        }
        return result
    }

    private func runChunked(
        session: IOSMarianOnnxSession,
        text: String,
        prefixTag: String?,
        targetBase: String,
        isInterim: Bool
    ) throws -> String {
        let normalized = ScriptLanguageResolver.normalizeForTranslation(text)
        let chunks = ScriptLanguageResolver.splitForHttpChunks(normalized, maxChars: Self.maxCharsPerChunk)
        let maxTokens = isInterim ? 48 : 112
        var combined = ""
        for chunk in chunks {
            let trimmed = chunk.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty { continue }
            let part = try session.translateChunk(trimmed, targetPrefixTag: prefixTag, maxNewTokens: maxTokens)
            if !part.isEmpty {
                if !combined.isEmpty && targetBase != "zh" && targetBase != "ja" {
                    combined.append(" ")
                }
                combined.append(part)
            }
        }
        return combined.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func getOrLoadSession(pack: IOSMarianModelPack, numThreads: Int) throws -> IOSMarianOnnxSession {
        sessionLock.lock()
        if let existing = loadedSessions[pack] {
            sessionLruOrder.removeAll { $0 == pack }
            sessionLruOrder.append(pack)
            sessionLock.unlock()
            return existing
        }
        sessionLock.unlock()

        let created = try IOSMarianOnnxSession(
            directoryURL: pack.directoryURL(),
            numThreads: min(4, max(2, numThreads)),
            label: pack.shortBadgeZh
        )

        var evicted: IOSMarianOnnxSession?
        sessionLock.lock()
        loadedSessions[pack] = created
        sessionLruOrder.removeAll { $0 == pack }
        sessionLruOrder.append(pack)
        if sessionLruOrder.count > Self.maxLoadedSessions {
            let oldest = sessionLruOrder.removeFirst()
            evicted = loadedSessions.removeValue(forKey: oldest)
        }
        sessionLock.unlock()
        evicted?.close()
        return created
    }

    private func getCache(_ key: String) -> TranslationOutput? {
        cacheLock.lock()
        defer { cacheLock.unlock() }
        return cacheMap[key]
    }

    private func putCache(_ key: String, _ val: TranslationOutput) {
        cacheLock.lock()
        defer { cacheLock.unlock() }
        if cacheMap[key] == nil {
            cacheOrder.append(key)
            if cacheOrder.count > Self.maxCacheEntries, let oldest = cacheOrder.first {
                cacheOrder.removeFirst()
                cacheMap.removeValue(forKey: oldest)
            }
        }
        cacheMap[key] = val
    }

    private func clearCache() {
        cacheLock.lock()
        defer { cacheLock.unlock() }
        cacheMap.removeAll()
        cacheOrder.removeAll()
    }

    public static func enMulTargetTag(_ targetLanguage: TargetLanguage) -> String? {
        switch targetLanguage {
        case .zhTW: return ">>cmn_Hant<<"
        case .zhCN: return ">>cmn_Hans<<"
        case .ja: return ">>jpn<<"
        case .fr: return ">>fra<<"
        case .de: return ">>deu<<"
        case .es: return ">>spa<<"
        case .it: return ">>ita<<"
        case .pt: return ">>por<<"
        case .nl: return ">>nld<<"
        case .pl: return ">>pol<<"
        case .el: return ">>ell<<"
        case .vi: return ">>vie<<"
        case .ar: return ">>ara<<"
        case .en, .ko, .la: return nil
        }
    }

    public static func normalizeBase(_ code: String) -> String {
        let base = code.lowercased().split(separator: "-", maxSplits: 1).first.map(String.init) ?? code.lowercased()
        return base == "cmn" ? "zh" : base
    }

    public static func planRoute(
        sourceBase: String,
        targetBase: String,
        targetLanguage: TargetLanguage,
        installedPacks: Set<IOSMarianModelPack>
    ) -> IOSMarianRoutePlan {
        let src = normalizeBase(sourceBase)
        let tgt = normalizeBase(targetBase)
        if src == tgt { return .sameLanguage }
        if tgt == "la" {
            return .missingPacks(recommended: [], unsupportedReason: "MarianMT 不支援拉丁文目標輸出，將改用 Google 線上直譯或本機 Qwen3.5")
        }

        if src == "en" {
            if tgt == "zh" {
                if installedPacks.contains(.enZh) { return .direct(pack: .enZh, prefixTag: nil) }
                if installedPacks.contains(.enMul) { return .direct(pack: .enMul, prefixTag: enMulTargetTag(targetLanguage)) }
                return .missingPacks(recommended: [.enZh], unsupportedReason: nil)
            }
            if tgt == "ko" {
                return .missingPacks(recommended: [], unsupportedReason: "MarianMT 暫無英→韓專包，輸出韓文將自動改用 Apple 離線或線上翻譯")
            }
            if let tag = enMulTargetTag(targetLanguage) {
                if installedPacks.contains(.enMul) { return .direct(pack: .enMul, prefixTag: tag) }
                return .missingPacks(recommended: [.enMul], unsupportedReason: nil)
            }
        }

        if tgt == "en" {
            let preferred: IOSMarianModelPack = switch src {
            case "zh": .zhEn
            case "ja": .jaEn
            case "ko": .koEn
            case "it": .itEn
            default: .mulEn
            }
            if installedPacks.contains(preferred) { return .direct(pack: preferred, prefixTag: nil) }
            if installedPacks.contains(.mulEn) { return .direct(pack: .mulEn, prefixTag: nil) }
            return .missingPacks(recommended: [preferred], unsupportedReason: nil)
        }

        if tgt == "ko" {
            return .missingPacks(recommended: [], unsupportedReason: "MarianMT 暫無英→韓專包，輸出韓文將自動改用 Apple 離線或線上翻譯")
        }

        if src == "zh" && tgt == "ja" && installedPacks.contains(.zhJa) {
            return .direct(pack: .zhJa, prefixTag: nil)
        }

        let firstPreferred: IOSMarianModelPack = switch src {
        case "zh": .zhEn
        case "ja": .jaEn
        case "ko": .koEn
        case "it": .itEn
        default: .mulEn
        }
        let firstInstalled: IOSMarianModelPack? = installedPacks.contains(firstPreferred)
            ? firstPreferred
            : (installedPacks.contains(.mulEn) ? .mulEn : nil)

        let secondChoice: (IOSMarianModelPack, String?)? = {
            if tgt == "zh" && installedPacks.contains(.enZh) {
                return (.enZh, nil)
            }
            if installedPacks.contains(.enMul), let tag = enMulTargetTag(targetLanguage) {
                return (.enMul, tag)
            }
            return nil
        }()

        if let first = firstInstalled, let second = secondChoice {
            return .pivotViaEnglish(firstPack: first, secondPack: second.0, secondPrefixTag: second.1)
        }

        var missing: [IOSMarianModelPack] = []
        if firstInstalled == nil { missing.append(firstPreferred) }
        if secondChoice == nil { missing.append(tgt == "zh" ? .enZh : .enMul) }
        return .missingPacks(recommended: missing, unsupportedReason: nil)
    }
}
