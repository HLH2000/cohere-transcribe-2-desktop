import Foundation
import UIKit

public struct LiveSubtitleLine: Identifiable, Equatable, Sendable {
    public let id: String
    public let originalText: String
    public let translatedText: String
    public let latencyMs: Int64
    public let rtf: Double
    public let sourceMode: InputMode
    public let reason: String

    public init(
        id: String = UUID().uuidString,
        originalText: String,
        translatedText: String,
        latencyMs: Int64,
        rtf: Double,
        sourceMode: InputMode,
        reason: String
    ) {
        self.id = id
        self.originalText = originalText
        self.translatedText = translatedText
        self.latencyMs = latencyMs
        self.rtf = rtf
        self.sourceMode = sourceMode
        self.reason = reason
    }
}

public struct LiveSubtitleState: Equatable, Sendable {
    public var isRunning: Bool = false
    public var isPaused: Bool = false
    public var isBroadcastConnected: Bool = false
    public var activeMode: InputMode = .systemAudio
    public var vadBackendName: String = ""
    public var vadSpeechProb: Float = 0
    public var isVadSpeaking: Bool = false
    public var autoVadStatus: String = ""
    public var audioLevel: Float = 0
    public var interimOriginal: String = ""
    public var interimTranslated: String = ""
    public var latestOriginal: String = ""
    public var latestTranslated: String = ""
    public var latestLatencyMs: Int64 = 0
    public var latestTtftMs: Int64 = 0
    public var latestRtf: Double = 0
    public var stickyAutoLangCode: String = ""
    public var statusText: String = "待命中"
    public var errorMessage: String?
    public var noHistoryMode: Bool = false
    public var recentLines: [LiveSubtitleLine] = []
}

public enum IOSBenchmarkStatus: String, Sendable {
    case measured
    case notInstalled
    case failed
}

public struct IOSAsrBenchmarkEntry: Identifiable, Sendable {
    public let id: String
    public let engineId: String
    public let engineName: String
    public let status: IOSBenchmarkStatus
    public let asrMs: Int64
    public let ttftMs: Int64
    public let rtf: Double
    public let transcript: String
    public let note: String

    public init(
        id: String = UUID().uuidString,
        engineId: String,
        engineName: String,
        status: IOSBenchmarkStatus,
        asrMs: Int64 = 0,
        ttftMs: Int64 = 0,
        rtf: Double = 0,
        transcript: String = "",
        note: String = ""
    ) {
        self.id = id
        self.engineId = engineId
        self.engineName = engineName
        self.status = status
        self.asrMs = asrMs
        self.ttftMs = ttftMs
        self.rtf = rtf
        self.transcript = transcript
        self.note = note
    }
}

public struct IOSBenchmarkEntry: Identifiable, Sendable {
    public let id: String
    public let backend: IOSTranslatorBackend
    public let engineName: String
    public let status: IOSBenchmarkStatus
    public let avgLatencyMs: Int64
    public let charsPerSec: Double
    public let sampleTranslation: String
    public let note: String
    public let e2eLatencyMs: Int64

    public init(
        id: String = UUID().uuidString,
        backend: IOSTranslatorBackend,
        engineName: String,
        status: IOSBenchmarkStatus,
        avgLatencyMs: Int64 = 0,
        charsPerSec: Double = 0,
        sampleTranslation: String = "",
        note: String = "",
        e2eLatencyMs: Int64 = 0
    ) {
        self.id = id
        self.backend = backend
        self.engineName = engineName
        self.status = status
        self.avgLatencyMs = avgLatencyMs
        self.charsPerSec = charsPerSec
        self.sampleTranslation = sampleTranslation
        self.note = note
        self.e2eLatencyMs = e2eLatencyMs
    }
}

public struct IOSAsrBenchmarkReport: Sendable {
    public let timestamp: Date
    public let audioLabel: String
    public let audioDurationSec: Double
    public let decodeAndVadMs: Int64
    public let entries: [IOSAsrBenchmarkEntry]
    public let recommendedMode: IOSAsrExecutionMode
    public let recommendationReason: String
    public let runNumber: Int
}

public struct IOSBenchmarkReport: Sendable {
    public let timestamp: Date
    public let targetLanguage: TargetLanguage
    public let entries: [IOSBenchmarkEntry]
    public let recommendedBackend: IOSTranslatorBackend?
    public let recommendationReason: String
    public let audioLabel: String
    public let audioDurationSec: Double
    public let decodeAndVadMs: Int64
    public let asrResults: [IOSAsrBenchmarkEntry]
    public let asrTranscript: String
    public let cacheBypassed: Bool
    public let runNumber: Int
}

@MainActor
public final class IOSEngineHub: ObservableObject {
    public let prefs = IOSPreferences()
    public let downloadManager = IOSModelDownloadManager()
    public let marianTranslator = IOSMarianOnnxTranslator()
    public let qwenTranslator = IOSQwenLocalTranslator()
    public let appleTranslator = AppleTranslationCoordinator()
    public let pipManager = PiPSubtitleManager()
    public let historyRepo = IOSHistoryRepository()

    public private(set) lazy var translationRouter = IOSTranslationRouter(
        appleCoordinator: appleTranslator,
        marianTranslator: marianTranslator,
        qwenTranslator: qwenTranslator
    )
    public private(set) lazy var liveController = IOSLiveController(hub: self)

    @Published public var loadedEngine: CohereTranscribeEngine?
    @Published public var loadedModelVariant: IOSModelVariant?
    @Published public var activeProviderLabel: String = ""
    @Published public var isModelLoading: Bool = false
    @Published public var modelStatusMessage: String = "尚未載入模型"
    @Published public var memoryWarningBanner: String?

    @Published public var senseVoiceEngine: SenseVoiceEngine?
    @Published public var isSenseVoiceDownloaded: Bool = IOSSenseVoicePack.isDownloaded()
    @Published public var isSenseVoiceDownloading: Bool = false
    @Published public var senseVoiceDownloadProgress: Double = 0
    @Published public var isSenseVoiceLoading: Bool = false
    @Published public var senseVoiceError: String?
    private var senseVoiceDownloadTask: Task<Void, Never>?

    @Published public var liveState = LiveSubtitleState()
    @Published public var historyItems: [IOSHistoryItem] = []
    @Published public var benchmarkReport: IOSBenchmarkReport?
    @Published public var isBenchmarkRunning: Bool = false
    @Published public var benchAudioPreset: String = "auto"
    private var benchmarkRunCounter: Int = 0
    @Published public var asrBenchmarkReport: IOSAsrBenchmarkReport?
    @Published public var isAsrBenchmarkRunning: Bool = false
    @Published public var asrBenchAudioPreset: String = "auto"
    private var asrBenchRunCounter: Int = 0
    @Published public var statsByMode: [InputMode: ModeLatencyStats] = [
        .systemAudio: ModeLatencyStats(mode: .systemAudio),
        .microphone: ModeLatencyStats(mode: .microphone),
        .mediaFile: ModeLatencyStats(mode: .mediaFile)
    ]

    // Media file transcription state
    @Published public var isTranscribingMedia: Bool = false
    @Published public var mediaProgress: Double = 0
    @Published public var mediaStatusText: String = ""
    @Published public var mediaResultOriginal: String = ""
    @Published public var mediaResultTranslated: String = ""
    @Published public var mediaSegments: [TimedTranscriptSegment] = []
    @Published public var mediaSourceFileStem: String = "cohere-subtitles"
    @Published public var mediaExportFormat: SubtitleExportFormat = .srt
    @Published public var mediaExportTrack: SubtitleTrackMode = .bilingual
    private var mediaTask: Task<Void, Never>?

    private var memoryObserver: NSObjectProtocol?
    private var cachedGlossaryRaw: String = ""
    private var cachedGlossaryEntries: [GlossaryEntry] = []
    private var cachedGlossaryHash: String = ""

    public init() {
        historyItems = historyRepo.loadAll()
        let strings = prefs.strings
        liveState.statusText = strings.standby
        liveState.noHistoryMode = prefs.noHistoryMode
        modelStatusMessage = strings.modelNotLoaded
        pipManager.applyLocalization(
            emptyPlaceholder: strings.pipEmptyPlaceholder,
            defaultStatus: strings.pipDefaultStatus
        )
        pipManager.applyAppearance(
            showOriginal: prefs.pipShowOriginal,
            fontSize: prefs.pipFontSize,
            aspectPreset: prefs.pipAspectPreset,
            historyLineCount: prefs.overlayHistoryLines,
            autoTranslate: prefs.autoTranslate
        )
        memoryObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didReceiveMemoryWarningNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.marianTranslator.evictAllSessions()
                if self.prefs.translatorBackend != .localQwen {
                    self.qwenTranslator.unloadModel()
                }
                if self.prefs.asrExecutionMode == .cohereOnly {
                    self.unloadSenseVoice()
                }
                self.memoryWarningBanner = self.prefs.strings.memoryWarning
            }
        }
    }

    public func currentGlossaryEntries() -> [GlossaryEntry] {
        let raw = prefs.userGlossaryText
        if raw != cachedGlossaryRaw {
            cachedGlossaryRaw = raw
            cachedGlossaryEntries = GlossaryBiasing.parse(raw)
            cachedGlossaryHash = GlossaryBiasing.glossaryHash(cachedGlossaryEntries)
        }
        return cachedGlossaryEntries
    }

    public func currentGlossaryHash() -> String {
        _ = currentGlossaryEntries()
        return cachedGlossaryHash
    }

    public func applyGlossaryToTranscript(_ text: String) -> String {
        let entries = currentGlossaryEntries()
        if entries.isEmpty || text.isEmpty { return text }
        return GlossaryBiasing.applyAsrAlignment(text: text, entries: entries)
    }

    public func removeLiveLine(id: String) {
        liveState.recentLines.removeAll { $0.id == id }
        if let first = liveState.recentLines.first {
            liveState.latestOriginal = first.originalText
            liveState.latestTranslated = first.translatedText
        } else {
            liveState.latestOriginal = ""
            liveState.latestTranslated = ""
        }
    }

    public func clearLiveRecentLines() {
        liveState.recentLines = []
        liveState.interimOriginal = ""
        liveState.interimTranslated = ""
        liveState.latestOriginal = ""
        liveState.latestTranslated = ""
    }

    public func clearLiveDisplayOnly() {
        clearLiveRecentLines()
        mediaResultOriginal = ""
        mediaResultTranslated = ""
        mediaSegments = []
        mediaSourceFileStem = "cohere-subtitles"
        mediaStatusText = ""
    }

    public func refreshLocalizedPlaceholders() {
        let strings = prefs.strings
        if loadedEngine == nil && !isModelLoading {
            modelStatusMessage = strings.modelNotLoaded
        }
        if !liveState.isRunning && liveState.errorMessage == nil {
            liveState.statusText = strings.standby
        }
        pipManager.applyLocalization(
            emptyPlaceholder: strings.pipEmptyPlaceholder,
            defaultStatus: strings.pipDefaultStatus
        )
    }

    deinit {
        if let memoryObserver {
            NotificationCenter.default.removeObserver(memoryObserver)
        }
    }

    public func loadSelectedModel() {
        let variant = prefs.selectedModelVariant
        let customPath = prefs.customModelPath
        let lang = prefs.resolvedUiLanguage
        let strings = prefs.strings
        guard let paths = variant.resolvePaths(customPath: customPath) else {
            modelStatusMessage = strings.modelFileNotFound(variant.displayName(in: lang))
            return
        }
        isModelLoading = true
        memoryWarningBanner = nil
        modelStatusMessage = strings.loadingModel(variant.displayName(in: lang))

        let config = SessionConfig(
            numThreads: prefs.numThreads,
            allowSpinning: prefs.cpuAllowSpinning,
            provider: prefs.executionProvider.ortProvider
        )
        let oldEngine = loadedEngine
        loadedEngine = nil

        Task.detached(priority: .userInitiated) { [weak self] in
            oldEngine?.close()
            do {
                let engine = try CohereTranscribeEngine(modelPaths: paths, sessionConfig: config)
                await MainActor.run {
                    guard let self else {
                        engine.close()
                        return
                    }
                    self.loadedEngine = engine
                    self.loadedModelVariant = variant
                    self.activeProviderLabel = engine.metadata.providerLabel
                    self.isModelLoading = false
                    self.modelStatusMessage = "已就緒：\(variant.displayNameZh)（\(engine.metadata.providerLabel) • ORT \(CohereOrtSession.ortVersionString())）"
                }
            } catch {
                await MainActor.run {
                    guard let self else { return }
                    self.isModelLoading = false
                    self.modelStatusMessage = "模型載入失敗：\(error.localizedDescription)"
                }
            }
        }
    }

    public func unloadModel() {
        if senseVoiceEngine == nil {
            liveController.stop()
        }
        let old = loadedEngine
        loadedEngine = nil
        loadedModelVariant = nil
        activeProviderLabel = ""
        modelStatusMessage = "已卸載模型釋放記憶體"
        Task.detached { old?.close() }
    }

    public func refreshSenseVoiceState() {
        isSenseVoiceDownloaded = IOSSenseVoicePack.isDownloaded()
    }

    public func downloadSenseVoice() {
        guard !isSenseVoiceDownloading else { return }
        if IOSSenseVoicePack.isDownloaded() {
            isSenseVoiceDownloaded = true
            return
        }
        isSenseVoiceDownloading = true
        senseVoiceDownloadProgress = 0
        senseVoiceError = nil

        senseVoiceDownloadTask = Task.detached(priority: .userInitiated) { [weak self] in
            guard let self else { return }
            let dir = IOSSenseVoicePack.directoryURL()
            let fm = FileManager.default
            let totalExpected = max(Int64(1), IOSSenseVoicePack.totalApproxBytes)
            var doneBefore: Int64 = 0
            do {
                try fm.createDirectory(at: dir, withIntermediateDirectories: true)
                for spec in IOSSenseVoicePack.files {
                    try Task.checkCancellation()
                    let finalURL = dir.appendingPathComponent(spec.fileName)
                    if let attr = try? fm.attributesOfItem(atPath: finalURL.path),
                       let sz = attr[.size] as? NSNumber,
                       sz.int64Value >= (spec.expectedSizeBytes * 90) / 100 {
                        doneBefore += sz.int64Value
                        continue
                    }
                    guard let url = URL(string: spec.urlString) else {
                        throw NSError(domain: "com.cohere.transcribe.sensevoice", code: 10, userInfo: [NSLocalizedDescriptionKey: "無效下載網址"])
                    }
                    let (bytes, response) = try await URLSession.shared.bytes(from: url)
                    if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                        throw NSError(domain: "com.cohere.transcribe.sensevoice", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "下載失敗：HTTP \(http.statusCode)"])
                    }
                    let partURL = dir.appendingPathComponent("\(spec.fileName).part")
                    if fm.fileExists(atPath: partURL.path) { try? fm.removeItem(at: partURL) }
                    fm.createFile(atPath: partURL.path, contents: nil)
                    let handle = try FileHandle(forWritingTo: partURL)
                    defer { try? handle.close() }
                    var chunk = Data()
                    chunk.reserveCapacity(128 * 1024)
                    var written: Int64 = 0
                    var lastEmit = DispatchTime.now().uptimeNanoseconds
                    for try await byte in bytes {
                        try Task.checkCancellation()
                        chunk.append(byte)
                        if chunk.count >= 128 * 1024 {
                            try handle.write(contentsOf: chunk)
                            written += Int64(chunk.count)
                            chunk.removeAll(keepingCapacity: true)
                            let now = DispatchTime.now().uptimeNanoseconds
                            if now - lastEmit >= 180_000_000 {
                                lastEmit = now
                                let frac = min(1.0, Double(doneBefore + written) / Double(totalExpected))
                                await MainActor.run {
                                    self.senseVoiceDownloadProgress = frac
                                }
                            }
                        }
                    }
                    if !chunk.isEmpty {
                        try handle.write(contentsOf: chunk)
                        written += Int64(chunk.count)
                    }
                    try handle.close()
                    if fm.fileExists(atPath: finalURL.path) { try fm.removeItem(at: finalURL) }
                    try fm.moveItem(at: partURL, to: finalURL)
                    doneBefore += written
                }
                await MainActor.run {
                    self.isSenseVoiceDownloaded = IOSSenseVoicePack.isDownloaded()
                    self.isSenseVoiceDownloading = false
                    self.senseVoiceDownloadProgress = 1.0
                    self.senseVoiceError = nil
                }
            } catch is CancellationError {
                await MainActor.run {
                    self.isSenseVoiceDownloading = false
                    self.senseVoiceError = "已取消下載"
                }
            } catch {
                await MainActor.run {
                    self.isSenseVoiceDownloading = false
                    self.senseVoiceError = error.localizedDescription
                }
            }
        }
    }

    public func cancelSenseVoiceDownload() {
        senseVoiceDownloadTask?.cancel()
        senseVoiceDownloadTask = nil
    }

    public func loadSenseVoice() {
        guard senseVoiceEngine == nil, !isSenseVoiceLoading else { return }
        guard let paths = IOSSenseVoicePack.resolvePaths() else {
            senseVoiceError = "尚未下載 SenseVoice-Small INT8 模型"
            return
        }
        isSenseVoiceLoading = true
        senseVoiceError = nil
        let threads = min(4, max(2, prefs.numThreads / 2))
        Task.detached(priority: .userInitiated) { [weak self] in
            do {
                let engine = try SenseVoiceEngine(modelPaths: paths, numThreads: threads, allowSpinning: false)
                await MainActor.run {
                    guard let self else {
                        engine.close()
                        return
                    }
                    self.senseVoiceEngine = engine
                    self.isSenseVoiceDownloaded = true
                    self.isSenseVoiceLoading = false
                    self.senseVoiceError = nil
                }
            } catch {
                await MainActor.run {
                    guard let self else { return }
                    self.isSenseVoiceLoading = false
                    self.senseVoiceError = error.localizedDescription
                }
            }
        }
    }

    public func unloadSenseVoice() {
        let old = senseVoiceEngine
        senseVoiceEngine = nil
        isSenseVoiceLoading = false
        if old != nil {
            Task.detached { old?.close() }
        }
    }

    public func deleteSenseVoice() {
        unloadSenseVoice()
        try? FileManager.default.removeItem(at: IOSSenseVoicePack.directoryURL())
        isSenseVoiceDownloaded = false
        senseVoiceDownloadProgress = 0
        senseVoiceError = nil
    }

    public func updateHistoryItem(
        id: String,
        transcriptText: String,
        translatedText: String? = nil,
        inferenceTimeMs: Int64? = nil,
        rtf: Double? = nil,
        backendLabel: String? = nil,
        totalLatencyMs: Int64? = nil
    ) {
        guard !prefs.noHistoryMode else { return }
        guard let idx = historyItems.firstIndex(where: { $0.id == id }) else { return }
        let old = historyItems[idx]
        historyItems[idx] = IOSHistoryItem(
            id: old.id,
            timestampMs: old.timestampMs,
            sourceLangCode: old.sourceLangCode,
            targetLangCode: old.targetLangCode,
            transcriptText: transcriptText,
            translatedText: translatedText ?? old.translatedText,
            audioDurationSec: old.audioDurationSec,
            inferenceTimeMs: inferenceTimeMs ?? old.inferenceTimeMs,
            rtf: rtf ?? old.rtf,
            backendLabel: backendLabel ?? old.backendLabel,
            inputModeId: old.inputModeId,
            sourceLabel: old.sourceLabel,
            decodeLatencyMs: old.decodeLatencyMs,
            firstTokenLatencyMs: old.firstTokenLatencyMs,
            translateLatencyMs: old.translateLatencyMs,
            totalLatencyMs: totalLatencyMs ?? old.totalLatencyMs
        )
        historyRepo.saveAll(historyItems)
    }

    public func updateLiveLine(
        id: String,
        originalText: String,
        translatedText: String? = nil,
        latencyMs: Int64? = nil,
        rtf: Double? = nil,
        reason: String? = nil
    ) {
        guard let idx = liveState.recentLines.firstIndex(where: { $0.id == id }) else { return }
        let old = liveState.recentLines[idx]
        let updated = LiveSubtitleLine(
            id: old.id,
            originalText: originalText,
            translatedText: translatedText ?? old.translatedText,
            latencyMs: latencyMs ?? old.latencyMs,
            rtf: rtf ?? old.rtf,
            sourceMode: old.sourceMode,
            reason: reason ?? old.reason
        )
        liveState.recentLines[idx] = updated
        if idx == 0 {
            liveState.latestOriginal = originalText
            if let tx = translatedText {
                liveState.latestTranslated = tx
            }
        }
    }

    public func appendHistoryAndRecordStats(_ item: IOSHistoryItem, measurement: LatencyMeasurement) {
        var current = statsByMode[measurement.inputMode] ?? ModeLatencyStats(mode: measurement.inputMode)
        current = current.record(measurement)
        statsByMode[measurement.inputMode] = current
        guard !prefs.noHistoryMode else { return }
        historyItems.insert(item, at: 0)
        if historyItems.count > 500 {
            historyItems = Array(historyItems.prefix(500))
        }
        historyRepo.saveAll(historyItems)
    }

    public func resetStats(for mode: InputMode) {
        statsByMode[mode] = ModeLatencyStats(mode: mode)
    }

    public func deleteHistoryItem(id: String) {
        historyItems.removeAll { $0.id == id }
        historyRepo.saveAll(historyItems)
    }

    public func clearHistory(forMode mode: InputMode) {
        historyItems.removeAll { $0.inputModeId == mode.rawValue }
        historyRepo.saveAll(historyItems)
    }

    public func clearAllHistoryIncludingLive() {
        historyItems.removeAll()
        historyRepo.saveAll(historyItems)
        clearLiveDisplayOnly()
        pipManager.updateSubtitle(
            original: "",
            translated: "",
            status: prefs.strings.pipDefaultStatus,
            showOriginal: prefs.pipShowOriginal,
            fontSize: prefs.pipFontSize,
            aspectPreset: prefs.pipAspectPreset,
            previousLines: [],
            historyLineCount: prefs.overlayHistoryLines
        )
    }

    public func clearAllHistory() {
        clearAllHistoryIncludingLive()
    }

    public func runTranslationBenchmark(audioPreset: String? = nil, customAudioURL: URL? = nil) {
        guard !isBenchmarkRunning else { return }
        isBenchmarkRunning = true
        benchmarkRunCounter += 1
        let runNumber = benchmarkRunCounter
        let targetLang = prefs.targetLanguage
        let configuredSrc = prefs.sourceLanguage
        let chosenPreset = audioPreset ?? benchAudioPreset
        let resolvedPreset: String
        if customAudioURL != nil {
            resolvedPreset = "custom"
        } else if chosenPreset == "en" || chosenPreset == "ja" || chosenPreset == "zh" {
            resolvedPreset = chosenPreset
        } else if configuredSrc == .ja {
            resolvedPreset = "ja"
        } else if targetLang == .en {
            resolvedPreset = "zh"
        } else {
            resolvedPreset = "en"
        }
        let sampleSrc: CohereLanguage = resolvedPreset == "ja" ? .ja : (resolvedPreset == "zh" ? .zh : .en)
        let convertTw = prefs.convertChineseToTraditional
        let threads = prefs.numThreads
        let qwenVariant = prefs.selectedQwenVariant
        let useMetal = prefs.qwenUseMetal
        let wasQwenLoaded = qwenTranslator.isLoaded
        let hadSvLoaded = senseVoiceEngine != nil
        let existingSv = senseVoiceEngine
        let existingCohere = loadedEngine

        Task { [weak self] in
            guard let self else { return }
            let decodeStartNs = DispatchTime.now().uptimeNanoseconds
            let wavSamples: [Float]
            let audioLabel: String
            do {
                if let customURL = customAudioURL {
                    wavSamples = try await IOSMediaDecoder.decodeTo16kMono(url: customURL)
                    audioLabel = customURL.lastPathComponent
                } else {
                    let loaded = try WavBenchmarkReader.loadBundled(preset: resolvedPreset)
                    wavSamples = loaded.samples
                    audioLabel = loaded.label
                }
            } catch {
                self.benchmarkReport = IOSBenchmarkReport(
                    timestamp: Date(),
                    targetLanguage: targetLang,
                    entries: [],
                    recommendedBackend: nil,
                    recommendationReason: "音檔解碼失敗：\(error.localizedDescription)",
                    audioLabel: resolvedPreset,
                    audioDurationSec: 0,
                    decodeAndVadMs: 0,
                    asrResults: [],
                    asrTranscript: "",
                    cacheBypassed: true,
                    runNumber: runNumber
                )
                self.isBenchmarkRunning = false
                return
            }
            let audioDurationSec = Double(wavSamples.count) / 16_000.0

            // Run Silero VAD v5 (or energy fallback) to measure real preprocessing cost
            let vad = self.openSileroVadOrNil()
            let fallback = EnergyVadDetector()
            var frame = [Float](repeating: 0, count: SileroVadEngine.frameSamples)
            var speechFrames = 0
            var offset = 0
            while offset + SileroVadEngine.frameSamples <= wavSamples.count {
                frame.replaceSubrange(0..<SileroVadEngine.frameSamples, with: wavSamples[offset..<(offset + SileroVadEngine.frameSamples)])
                let prob: Float
                if let vad {
                    prob = (try? vad.predictSpeechProbability(frame512: frame)) ?? fallback.adaptiveSpeechProbability(frame: frame)
                } else {
                    prob = fallback.adaptiveSpeechProbability(frame: frame)
                }
                if prob >= 0.45 { speechFrames += 1 }
                offset += SileroVadEngine.frameSamples
            }
            vad?.close()
            let decodeAndVadMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - decodeStartNs) / 1_000_000))

            // Stage 1: Real ASR Benchmark (SenseVoice + Cohere + Dual-Model)
            var asrResults: [IOSAsrBenchmarkEntry] = []
            var svTranscript = ""
            var svMs: Int64 = 0
            var coTranscript = ""
            var coMs: Int64 = 0

            if hadSvLoaded || IOSSenseVoicePack.isDownloaded() {
                var tempSv: SenseVoiceEngine?
                do {
                    let svToUse: SenseVoiceEngine
                    if let cur = existingSv {
                        svToUse = cur
                    } else if let paths = IOSSenseVoicePack.resolvePaths() {
                        let created = try SenseVoiceEngine(modelPaths: paths, numThreads: min(4, max(2, threads / 2)))
                        tempSv = created
                        svToUse = created
                    } else {
                        throw NSError(domain: "com.cohere.transcribe.sensevoice", code: 1, userInfo: [NSLocalizedDescriptionKey: "找不到 SenseVoice 模型"])
                    }
                    let res = try await Task.detached(priority: .userInitiated) {
                        try svToUse.transcribe(audioSamples: wavSamples, language: sampleSrc)
                    }.value
                    svTranscript = res.text
                    svMs = res.inferenceTimeMs
                    asrResults.append(
                        IOSAsrBenchmarkEntry(
                            engineId: "sensevoice",
                            engineName: "SenseVoice-Small INT8",
                            status: .measured,
                            asrMs: res.inferenceTimeMs,
                            ttftMs: res.inferenceTimeMs,
                            rtf: res.rtf,
                            transcript: res.text,
                            note: "高速 CTC 草稿 • 特徵 \(res.featureTimeMs)ms"
                        )
                    )
                } catch {
                    asrResults.append(IOSAsrBenchmarkEntry(engineId: "sensevoice", engineName: "SenseVoice-Small INT8", status: .failed, note: error.localizedDescription))
                }
                tempSv?.close()
            } else {
                asrResults.append(IOSAsrBenchmarkEntry(engineId: "sensevoice", engineName: "SenseVoice-Small INT8", status: .notInstalled, note: "請先於步驟 1 下載 228 MB 模型"))
            }

            if let co = existingCohere {
                do {
                    let res = try await Task.detached(priority: .userInitiated) {
                        try co.transcribe(audioSamples: wavSamples, language: sampleSrc, mode: .clean, enableRepetitionGuard: true)
                    }.value
                    coTranscript = res.text
                    coMs = res.inferenceTimeMs
                    asrResults.append(
                        IOSAsrBenchmarkEntry(
                            engineId: "cohere",
                            engineName: "Cohere Transcribe 2.0",
                            status: .measured,
                            asrMs: res.inferenceTimeMs,
                            ttftMs: res.firstTokenLatencyMs,
                            rtf: res.rtf,
                            transcript: res.text,
                            note: "精準修訂 • \(speechFrames) 語音幀"
                        )
                    )
                } catch {
                    asrResults.append(IOSAsrBenchmarkEntry(engineId: "cohere", engineName: "Cohere Transcribe 2.0", status: .failed, note: error.localizedDescription))
                }
            } else {
                asrResults.append(IOSAsrBenchmarkEntry(engineId: "cohere", engineName: "Cohere Transcribe 2.0", status: .notInstalled, note: "請先於步驟 1 載入 Cohere 模型"))
            }

            if svMs > 0 && coMs > 0 {
                asrResults.append(
                    IOSAsrBenchmarkEntry(
                        engineId: "dual",
                        engineName: "雙模型 (SV 先行 + Cohere 精修)",
                        status: .measured,
                        asrMs: svMs,
                        ttftMs: svMs,
                        rtf: audioDurationSec > 0 ? (Double(svMs) / 1000.0) / audioDurationSec : 0,
                        transcript: coTranscript.isEmpty ? svTranscript : coTranscript,
                        note: "首句由 SV 在 \(svMs)ms 送出，背景 +\(coMs)ms 原地精修"
                    )
                )
            }

            let rawTranscript: String
            if !coTranscript.isEmpty {
                rawTranscript = coTranscript
            } else if !svTranscript.isEmpty {
                rawTranscript = svTranscript
            } else {
                rawTranscript = resolvedPreset == "ja"
                    ? "私は中学生の頃からずっとこの音楽を聴き続けています。"
                    : (resolvedPreset == "zh" ? "今天的天氣非常適合測試即時離線字幕翻譯速度。" : "Real-time offline subtitle translation is now running smoothly on your device.")
            }
            let baseAsrMs: Int64
            switch self.prefs.asrExecutionMode {
            case .cohereOnly:
                baseAsrMs = coMs > 0 ? coMs : svMs
            case .dualPreviewCohereFinal:
                baseAsrMs = (sampleSrc == .zh && svMs > 0) ? svMs : (coMs > 0 ? coMs : svMs)
            default:
                baseAsrMs = svMs > 0 ? svMs : coMs
            }

            // Stage 2: Cache-Bypassed MT Benchmark
            var entries: [IOSBenchmarkEntry] = []

            if self.marianTranslator.hasAnyInstalledPack {
                let t0 = DispatchTime.now().uptimeNanoseconds
                do {
                    let out = try await self.translationRouter.translate(
                        IOSTranslationRouter.RouteRequest(
                            text: rawTranscript,
                            sourceLanguage: sampleSrc,
                            targetLanguage: targetLang,
                            backend: .marianMt,
                            convertChineseToTraditional: convertTw,
                            numThreads: threads,
                            qwenVariant: qwenVariant,
                            qwenUseMetal: useMetal,
                            bypassCache: true
                        )
                    )
                    let ms = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - t0) / 1_000_000))
                    let cps = Double(rawTranscript.count) * 1000.0 / Double(ms)
                    let e2e = decodeAndVadMs + baseAsrMs + ms
                    entries.append(IOSBenchmarkEntry(backend: .marianMt, engineName: "MarianMT INT8 ONNX", status: .measured, avgLatencyMs: ms, charsPerSec: cps, sampleTranslation: out.translatedText, note: "免網路 • 無快取實測", e2eLatencyMs: e2e))
                } catch {
                    entries.append(IOSBenchmarkEntry(backend: .marianMt, engineName: "MarianMT INT8 ONNX", status: .failed, note: error.localizedDescription))
                }
            } else {
                entries.append(IOSBenchmarkEntry(backend: .marianMt, engineName: "MarianMT INT8 ONNX", status: .notInstalled, note: "請先一鍵全裝 7 組語言包"))
            }

            if wasQwenLoaded || qwenVariant.isDownloaded() {
                let t0 = DispatchTime.now().uptimeNanoseconds
                do {
                    if !wasQwenLoaded {
                        self.qwenTranslator.loadModel(variant: qwenVariant, numThreads: threads, useMetal: useMetal)
                    }
                    let out = try await self.translationRouter.translate(
                        IOSTranslationRouter.RouteRequest(
                            text: rawTranscript,
                            sourceLanguage: sampleSrc,
                            targetLanguage: targetLang,
                            backend: .localQwen,
                            convertChineseToTraditional: convertTw,
                            numThreads: threads,
                            qwenVariant: qwenVariant,
                            qwenUseMetal: useMetal,
                            bypassCache: true
                        )
                    )
                    let ms = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - t0) / 1_000_000))
                    let cps = Double(rawTranscript.count) * 1000.0 / Double(ms)
                    let e2e = decodeAndVadMs + baseAsrMs + ms
                    entries.append(IOSBenchmarkEntry(backend: .localQwen, engineName: "Qwen3.5 Local LLM", status: .measured, avgLatencyMs: ms, charsPerSec: cps, sampleTranslation: out.translatedText, note: "高準確度・較吃算力 • 無快取", e2eLatencyMs: e2e))
                } catch {
                    entries.append(IOSBenchmarkEntry(backend: .localQwen, engineName: "Qwen3.5 Local LLM", status: .failed, note: error.localizedDescription))
                }
                if !wasQwenLoaded {
                    self.qwenTranslator.unloadModel()
                }
            } else {
                entries.append(IOSBenchmarkEntry(backend: .localQwen, engineName: "Qwen3.5 Local LLM", status: .notInstalled, note: "尚未下載本機 Qwen 模型"))
            }

            let t0 = DispatchTime.now().uptimeNanoseconds
            do {
                let out = try await self.translationRouter.translate(
                    IOSTranslationRouter.RouteRequest(
                        text: rawTranscript,
                        sourceLanguage: sampleSrc,
                        targetLanguage: targetLang,
                        backend: .hybridDirect,
                        convertChineseToTraditional: convertTw,
                        numThreads: threads,
                        qwenVariant: qwenVariant,
                        qwenUseMetal: useMetal,
                        bypassCache: true
                    )
                )
                let ms = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - t0) / 1_000_000))
                let cps = Double(rawTranscript.count) * 1000.0 / Double(ms)
                let e2e = decodeAndVadMs + baseAsrMs + ms
                entries.append(IOSBenchmarkEntry(backend: .hybridDirect, engineName: "Google 線上直譯 / 混合", status: .measured, avgLatencyMs: ms, charsPerSec: cps, sampleTranslation: out.translatedText, note: "需網路 • 無快取實測", e2eLatencyMs: e2e))
            } catch {
                entries.append(IOSBenchmarkEntry(backend: .hybridDirect, engineName: "Google 線上直譯 / 混合", status: .failed, note: error.localizedDescription))
            }

            let measured = entries.filter { $0.status == .measured }
            let marian = measured.first { $0.backend == .marianMt }
            let best = marian ?? measured.min(by: { $0.avgLatencyMs < $1.avgLatencyMs })
            let reason: String
            if let m = marian {
                reason = "推薦：MarianMT INT8（MT \(m.avgLatencyMs) ms / E2E \(m.e2eLatencyMs) ms，無快取實測）"
            } else if let b = best {
                reason = "推薦：\(b.engineName)（MT \(b.avgLatencyMs) ms / E2E \(b.e2eLatencyMs) ms）"
            } else {
                reason = "建議先一鍵全裝 MarianMT 語言包後再執行端到端實測。"
            }

            self.benchmarkReport = IOSBenchmarkReport(
                timestamp: Date(),
                targetLanguage: targetLang,
                entries: entries,
                recommendedBackend: best?.backend ?? .marianMt,
                recommendationReason: reason,
                audioLabel: audioLabel,
                audioDurationSec: audioDurationSec,
                decodeAndVadMs: decodeAndVadMs,
                asrResults: asrResults,
                asrTranscript: rawTranscript,
                cacheBypassed: true,
                runNumber: runNumber
            )
            self.isBenchmarkRunning = false
        }
    }

    public func applyBenchmarkRecommendation() {
        guard let rec = benchmarkReport?.recommendedBackend else { return }
        prefs.translatorBackend = rec
    }

    public func runAsrBenchmark(audioPreset: String? = nil) {
        guard !isAsrBenchmarkRunning else { return }
        isAsrBenchmarkRunning = true
        asrBenchRunCounter += 1
        let runNumber = asrBenchRunCounter
        let chosenPreset = audioPreset ?? asrBenchAudioPreset
        let configuredSrc = prefs.sourceLanguage
        let targetLang = prefs.targetLanguage
        let resolvedPreset: String
        if chosenPreset == "en" || chosenPreset == "ja" || chosenPreset == "zh" {
            resolvedPreset = chosenPreset
        } else if configuredSrc == .ja {
            resolvedPreset = "ja"
        } else if targetLang == .en {
            resolvedPreset = "zh"
        } else {
            resolvedPreset = "en"
        }
        let sampleSrc: CohereLanguage = resolvedPreset == "ja" ? .ja : (resolvedPreset == "zh" ? .zh : .en)
        let threads = prefs.numThreads
        let hadSvLoaded = senseVoiceEngine != nil
        let existingSv = senseVoiceEngine
        let existingCohere = loadedEngine

        Task { [weak self] in
            guard let self else { return }
            let decodeStartNs = DispatchTime.now().uptimeNanoseconds
            let wavSamples: [Float]
            let audioLabel: String
            do {
                let loaded = try WavBenchmarkReader.loadBundled(preset: resolvedPreset)
                wavSamples = loaded.samples
                audioLabel = loaded.label
            } catch {
                self.asrBenchmarkReport = IOSAsrBenchmarkReport(
                    timestamp: Date(),
                    audioLabel: resolvedPreset,
                    audioDurationSec: 0,
                    decodeAndVadMs: 0,
                    entries: [],
                    recommendedMode: .dualModel,
                    recommendationReason: "音檔解碼失敗：\(error.localizedDescription)",
                    runNumber: runNumber
                )
                self.isAsrBenchmarkRunning = false
                return
            }
            let audioDurationSec = Double(wavSamples.count) / 16_000.0
            let vad = self.openSileroVadOrNil()
            let fallback = EnergyVadDetector()
            var frame = [Float](repeating: 0, count: SileroVadEngine.frameSamples)
            var offset = 0
            while offset + SileroVadEngine.frameSamples <= wavSamples.count {
                frame.replaceSubrange(0..<SileroVadEngine.frameSamples, with: wavSamples[offset..<(offset + SileroVadEngine.frameSamples)])
                if let vad {
                    _ = (try? vad.predictSpeechProbability(frame512: frame)) ?? fallback.adaptiveSpeechProbability(frame: frame)
                } else {
                    _ = fallback.adaptiveSpeechProbability(frame: frame)
                }
                offset += SileroVadEngine.frameSamples
            }
            vad?.close()
            let decodeAndVadMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - decodeStartNs) / 1_000_000))

            var entries: [IOSAsrBenchmarkEntry] = []
            var svMs: Int64 = 0
            var svTranscript = ""
            if hadSvLoaded || IOSSenseVoicePack.isDownloaded() {
                var tempSv: SenseVoiceEngine?
                do {
                    let svToUse: SenseVoiceEngine
                    if let cur = existingSv {
                        svToUse = cur
                    } else if let paths = IOSSenseVoicePack.resolvePaths() {
                        let created = try SenseVoiceEngine(modelPaths: paths, numThreads: min(4, max(2, threads / 2)))
                        tempSv = created
                        svToUse = created
                    } else {
                        throw NSError(domain: "com.cohere.transcribe.sensevoice", code: 1, userInfo: [NSLocalizedDescriptionKey: "找不到 SenseVoice 模型"])
                    }
                    let res = try await Task.detached(priority: .userInitiated) {
                        try svToUse.transcribe(audioSamples: wavSamples, language: sampleSrc)
                    }.value
                    svMs = res.inferenceTimeMs
                    svTranscript = res.text
                    entries.append(IOSAsrBenchmarkEntry(engineId: "sensevoice", engineName: "SenseVoice-Small INT8", status: .measured, asrMs: res.inferenceTimeMs, ttftMs: res.inferenceTimeMs, rtf: res.rtf, transcript: res.text, note: "\(res.detectedLanguageCode) • \(res.eventTag)"))
                } catch {
                    entries.append(IOSAsrBenchmarkEntry(engineId: "sensevoice", engineName: "SenseVoice-Small INT8", status: .failed, note: error.localizedDescription))
                }
                tempSv?.close()
            } else {
                entries.append(IOSAsrBenchmarkEntry(engineId: "sensevoice", engineName: "SenseVoice-Small INT8", status: .notInstalled, note: "未下載 (228 MB)"))
            }

            var coMs: Int64 = 0
            var coTranscript = ""
            if let co = existingCohere {
                do {
                    let res = try await Task.detached(priority: .userInitiated) {
                        try co.transcribe(audioSamples: wavSamples, language: sampleSrc, mode: .clean, enableRepetitionGuard: true)
                    }.value
                    coMs = res.inferenceTimeMs
                    coTranscript = res.text
                    entries.append(IOSAsrBenchmarkEntry(engineId: "cohere", engineName: "Cohere Transcribe 2.0", status: .measured, asrMs: res.inferenceTimeMs, ttftMs: res.firstTokenLatencyMs, rtf: res.rtf, transcript: res.text, note: res.modelInfo.providerLabel))
                } catch {
                    entries.append(IOSAsrBenchmarkEntry(engineId: "cohere", engineName: "Cohere Transcribe 2.0", status: .failed, note: error.localizedDescription))
                }
            } else {
                entries.append(IOSAsrBenchmarkEntry(engineId: "cohere", engineName: "Cohere Transcribe 2.0", status: .notInstalled, note: "請先載入 Cohere 模型"))
            }

            if svMs > 0 && coMs > 0 {
                let dualRtf = audioDurationSec > 0 ? (Double(svMs) / 1000.0) / audioDurationSec : 0
                entries.append(IOSAsrBenchmarkEntry(engineId: "dual_model", engineName: "雙模型 (SV 首句 + Cohere 精修)", status: .measured, asrMs: svMs, ttftMs: svMs, rtf: dualRtf, transcript: coTranscript.isEmpty ? svTranscript : coTranscript, note: "首句 \(svMs)ms / 精修 \(coMs)ms"))
            }

            let recMode: IOSAsrExecutionMode
            let reason: String
            if svMs > 0 && coMs > 0 {
                recMode = .dualModel
                reason = "實測 #\(runNumber) 推薦：極速雙模型（SV 首句 \(svMs)ms / Cohere 精修 \(coMs)ms）"
            } else if svMs > 0 {
                recMode = .fastStreaming
                let rtf = audioDurationSec > 0 ? (Double(svMs) / 1000.0) / audioDurationSec : 0
                reason = String(format: "實測 #%d 推薦：極速 SenseVoice（%lldms • RTF %.3f）", runNumber, svMs, rtf)
            } else if coMs > 0 {
                recMode = .cohereOnly
                let rtf = audioDurationSec > 0 ? (Double(coMs) / 1000.0) / audioDurationSec : 0
                reason = String(format: "實測 #%d 推薦：Cohere 精準（%lldms • RTF %.3f）", runNumber, coMs, rtf)
            } else {
                recMode = .dualModel
                reason = "請先下載或載入 SenseVoice / Cohere 模型後再執行實測。"
            }

            self.asrBenchmarkReport = IOSAsrBenchmarkReport(
                timestamp: Date(),
                audioLabel: audioLabel,
                audioDurationSec: audioDurationSec,
                decodeAndVadMs: decodeAndVadMs,
                entries: entries,
                recommendedMode: recMode,
                recommendationReason: reason,
                runNumber: runNumber
            )
            self.isAsrBenchmarkRunning = false
        }
    }

    public func applyAsrBenchmarkRecommendation() {
        guard let rec = asrBenchmarkReport?.recommendedMode else { return }
        prefs.asrExecutionMode = rec
    }

    @discardableResult
    public func applySmartAutoConfig() -> String {
        let pickVariant: IOSModelVariant = IOSModelVariant.isFullModelMemoryRecommended ? .fullInt8 : .nanoInt8
        prefs.selectedModelVariant = pickVariant
        prefs.asrExecutionMode = .dualModel
        prefs.translatorBackend = .marianMt
        prefs.autoTranslate = true
        prefs.autoVadEnabled = true
        prefs.autoVadProfile = .auto
        prefs.liveInterimEnabled = true
        prefs.overlayHistoryLines = 1
        prefs.pipAspectPreset = .slimWide
        pipManager.applyAppearance(
            showOriginal: prefs.pipShowOriginal,
            fontSize: prefs.pipFontSize,
            aspectPreset: prefs.pipAspectPreset,
            historyLineCount: prefs.overlayHistoryLines,
            autoTranslate: prefs.autoTranslate
        )
        let lang = prefs.resolvedUiLanguage
        let varName = pickVariant == .fullInt8 ? "Full INT8" : "Nano INT8"
        return iosPickText(
            lang,
            zhTW: "已套用自動最佳配置：極速雙模型 • \(varName) • MarianMT • Auto-VAD v4.0 • 雙行字幕",
            en: "Smart Auto-Config applied: Turbo Dual • \(varName) • MarianMT • Auto-VAD v4.0 • 2-line captions",
            ja: "自動最適構成を適用: 高速デュアル • \(varName) • MarianMT • Auto-VAD v4.0 • 2行字幕",
            ko: "자동 최적 구성 적용: 고속 듀얼 • \(varName) • MarianMT • Auto-VAD v4.0 • 2줄 자막",
            zhCN: "已应用自动最佳配置：极速双模型 • \(varName) • MarianMT • Auto-VAD v4.0 • 双行字幕"
        )
    }

    public func transcribeMediaFile(url: URL, displayName: String) {
        let hasCohere = loadedEngine != nil
        let hasSv = senseVoiceEngine != nil
        guard hasCohere || hasSv else {
            mediaStatusText = "請先在「模型與設定」下載並載入 Cohere 或 SenseVoice 模型"
            return
        }
        let stemBase = (displayName as NSString).deletingPathExtension
        let stem = stemBase.isEmpty ? "cohere-subtitles" : stemBase
        let useSvPrimary = hasSv && (
            !hasCohere ||
                prefs.asrExecutionMode == .fastStreaming ||
                (prefs.asrExecutionMode == .dualPreviewCohereFinal && (prefs.sourceLanguage == .zh))
        )
        let cohereRef = loadedEngine
        let svRef = senseVoiceEngine

        mediaTask?.cancel()
        isTranscribingMedia = true
        mediaProgress = 0
        mediaResultOriginal = ""
        mediaResultTranslated = ""
        mediaSegments = []
        mediaSourceFileStem = stem
        mediaStatusText = "正在解碼音訊軌..."

        let sourceLang = prefs.sourceLanguage
        let targetLang = prefs.targetLanguage
        let transcriptMode = prefs.transcriptMode
        let autoTranslate = prefs.autoTranslate
        let convertZhTw = prefs.convertChineseToTraditional
        let backend = prefs.translatorBackend
        let repGuard = prefs.enableRepetitionGuard
        let sanitizer = prefs.enableTranscriptSanitizer
        let endpoint = prefs.apiEndpoint
        let key = prefs.apiKey
        let model = prefs.apiModel
        let threads = prefs.numThreads
        let qwenVariant = prefs.selectedQwenVariant
        let qwenUseMetal = prefs.qwenUseMetal
        let glossaryEntries = currentGlossaryEntries()
        let glossaryHash = currentGlossaryHash()

        mediaTask = Task { [weak self] in
            guard let self else { return }
            let startNs = DispatchTime.now().uptimeNanoseconds
            do {
                let accessed = url.startAccessingSecurityScopedResource()
                defer { if accessed { url.stopAccessingSecurityScopedResource() } }

                let samples = try await IOSMediaDecoder.decodeTo16kMono(url: url) { p in
                    Task { @MainActor [weak self] in
                        self?.mediaProgress = p * 0.35
                    }
                }
                let decodeMs = Int64((DispatchTime.now().uptimeNanoseconds - startNs) / 1_000_000)
                let audioDurationSec = Double(samples.count) / 16_000.0

                await MainActor.run {
                    self.mediaStatusText = "正在進行 VAD 分段辨識與時間軸字幕產生..."
                    self.mediaProgress = 0.38
                }

                let isChantMedia = await MainActor.run { self.prefs.autoVadProfile == .chant }
                let useSvFinal = useSvPrimary && !(hasCohere && (isChantMedia || sourceLang == .it || sourceLang == .la))
                let fireRedVad = isChantMedia ? self.openFireRedVadOrNil() : nil
                let vad = (fireRedVad == nil) ? self.openSileroVadOrNil() : nil
                let slices = SubtitleExporter.sliceAudioByVad(
                    samples: samples,
                    sampleRate: 16_000,
                    speechProbProvider: fireRedVad != nil ? { frame in
                        return (try? fireRedVad?.predictSpeechProbability(frame512: frame)) ?? 0
                    } : (vad != nil ? { frame in
                        return (try? vad?.predictSpeechProbability(frame512: frame)) ?? 0
                    } : nil),
                    chantMode: isChantMedia
                )
                fireRedVad?.close()
                vad?.close()

                var results: [TimedTranscriptSegment] = []
                var totalAsrMs: Int64 = 0
                var totalTxMs: Int64 = 0
                var detectedCode = sourceLang.code
                var backendLabel = ""

                for (idx, slice) in slices.enumerated() {
                    if Task.isCancelled { throw CancellationError() }
                    let rawText: String
                    let asrMs: Int64
                    if useSvFinal, let sv = svRef {
                        let svLang: CohereLanguage = SenseVoiceEngine.isSupportedLanguage(sourceLang) ? sourceLang : .auto
                        let svRes = try await Task.detached(priority: .userInitiated) {
                            try sv.transcribe(audioSamples: slice.samples, language: svLang)
                        }.value
                        rawText = sanitizer ? TranscriptSanitizer.clean(svRes.text) : svRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
                        asrMs = svRes.inferenceTimeMs
                        if !svRes.detectedLanguageCode.isEmpty { detectedCode = svRes.detectedLanguageCode }
                        if backendLabel.isEmpty { backendLabel = "SenseVoice-Small" }
                    } else if let eng = cohereRef {
                        let sliceSamples = isChantMedia ? ChantAudioPreprocessor.preprocessForChant(slice.samples) : slice.samples
                        var asrRes = try await Task.detached(priority: .userInitiated) {
                            try eng.transcribe(
                                audioSamples: sliceSamples,
                                language: sourceLang,
                                mode: transcriptMode,
                                isCancelled: { Task.isCancelled },
                                enableRepetitionGuard: repGuard,
                                chantMode: isChantMedia
                            )
                        }.value
                        var cleanedText = sanitizer ? TranscriptSanitizer.clean(asrRes.text) : asrRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
                        if isChantMedia && cleanedText.isEmpty && sliceSamples.count >= 16_000 {
                            let compressed = ChantAudioPreprocessor.timeCompressWsola(sliceSamples, rate: 1.35)
                            let retryRes = try await Task.detached(priority: .userInitiated) {
                                try eng.transcribe(
                                    audioSamples: compressed,
                                    language: sourceLang,
                                    mode: transcriptMode,
                                    isCancelled: { Task.isCancelled },
                                    enableRepetitionGuard: repGuard,
                                    chantMode: true
                                )
                            }.value
                            let retryClean = sanitizer ? TranscriptSanitizer.clean(retryRes.text) : retryRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
                            if !retryClean.isEmpty {
                                asrRes = retryRes
                                cleanedText = retryClean
                            }
                        }
                        rawText = cleanedText
                        asrMs = asrRes.inferenceTimeMs
                    } else {
                        break
                    }
                    totalAsrMs += asrMs
                    if rawText.isEmpty { continue }
                    let alignedLit = LiturgicalChantAligner.align(rawText, chantMode: isChantMedia || sourceLang == .la)
                    let aligned = alignedLit?.canonicalLatin ?? GlossaryBiasing.applyAsrAlignment(text: rawText, entries: glossaryEntries)
                    if alignedLit != nil { detectedCode = "la" }
                    let origDisplay = ((convertZhTw || targetLang == .zhTW) && ScriptLanguageResolver.isPureChineseCandidate(aligned, sourceHint: sourceLang))
                        ? OpenCcBundleLoader.shared.toTraditional(aligned)
                        : aligned

                    var translated = ""
                    if autoTranslate && !Task.isCancelled {
                        let txStart = DispatchTime.now().uptimeNanoseconds
                        if let out = try? await self.translationRouter.translate(
                            IOSTranslationRouter.RouteRequest(
                                text: aligned,
                                sourceLanguage: alignedLit != nil ? .la : sourceLang,
                                targetLanguage: targetLang,
                                backend: backend,
                                convertChineseToTraditional: convertZhTw,
                                apiEndpoint: endpoint,
                                apiKey: key,
                                apiModel: model,
                                numThreads: threads,
                                qwenVariant: qwenVariant,
                                qwenUseMetal: qwenUseMetal,
                                glossaryEntries: glossaryEntries,
                                glossaryHash: glossaryHash,
                                chantMode: isChantMedia
                            )
                        ) {
                            translated = out.translatedText
                            if !out.detectedSourceLanguageCode.isEmpty { detectedCode = out.detectedSourceLanguageCode }
                            if !out.usedBackendLabel.isEmpty { backendLabel = out.usedBackendLabel }
                        }
                        totalTxMs += max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - txStart) / 1_000_000))
                    }
                    let seg = TimedTranscriptSegment(
                        index: results.count + 1,
                        startMs: slice.startMs,
                        endMs: slice.endMs,
                        originalText: origDisplay,
                        translatedText: translated
                    )
                    results.append(seg)
                    let frac = slices.isEmpty ? 1.0 : Double(idx + 1) / Double(slices.count)
                    let snapSegs = results
                    let snapOrig = results.map { $0.originalText }.joined(separator: "\n")
                    let snapTrans = results.map { $0.translatedText }.filter { !$0.isEmpty }.joined(separator: "\n")
                    await MainActor.run {
                        self.mediaSegments = snapSegs
                        self.mediaResultOriginal = snapOrig
                        self.mediaResultTranslated = snapTrans
                        self.mediaProgress = 0.38 + frac * 0.60
                    }
                }

                let cleanText = results.map { $0.originalText }.joined(separator: "\n")
                let translated = results.map { $0.translatedText }.filter { !$0.isEmpty }.joined(separator: "\n")
                let totalMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - startNs) / 1_000_000))
                let rtf = audioDurationSec > 0 ? (Double(totalAsrMs) / 1000.0) / audioDurationSec : 0

                if !cleanText.isEmpty {
                    let measurement = LatencyMeasurement(
                        inputMode: .mediaFile,
                        sourceLabel: displayName,
                        audioDurationSec: audioDurationSec,
                        captureOrDecodeLatencyMs: decodeMs,
                        featureLatencyMs: 0,
                        encoderLatencyMs: 0,
                        firstTokenLatencyMs: 0,
                        asrLatencyMs: totalAsrMs,
                        translateLatencyMs: totalTxMs,
                        totalLatencyMs: totalMs,
                        rtf: rtf,
                        chunkCount: results.count,
                        tokenCount: cleanText.count
                    )
                    let item = IOSHistoryItem(
                        sourceLangCode: detectedCode,
                        targetLangCode: targetLang.code,
                        transcriptText: cleanText,
                        translatedText: translated,
                        audioDurationSec: audioDurationSec,
                        inferenceTimeMs: totalAsrMs,
                        rtf: rtf,
                        backendLabel: backendLabel,
                        inputModeId: InputMode.mediaFile.rawValue,
                        sourceLabel: displayName,
                        decodeLatencyMs: decodeMs,
                        firstTokenLatencyMs: 0,
                        translateLatencyMs: totalTxMs,
                        totalLatencyMs: totalMs
                    )
                    self.appendHistoryAndRecordStats(item, measurement: measurement)
                }

                self.mediaSegments = results
                self.mediaResultOriginal = cleanText
                self.mediaResultTranslated = translated
                self.mediaProgress = 1.0
                self.mediaStatusText = results.isEmpty
                    ? "未偵測到有效語音"
                    : "完成（\(results.count) 段字幕 • 總耗時 \(LatencyFormatter.formatMs(totalMs)) • RTF \(LatencyFormatter.formatRtf(rtf))）"
                self.isTranscribingMedia = false
            } catch is CancellationError {
                self.isTranscribingMedia = false
                self.mediaStatusText = "已取消轉錄"
            } catch {
                self.isTranscribingMedia = false
                self.mediaStatusText = "轉錄失敗：\(error.localizedDescription)"
            }
        }
    }

    public func cancelMediaTranscription() {
        mediaTask?.cancel()
        mediaTask = nil
        isTranscribingMedia = false
        mediaStatusText = "已取消"
    }

    nonisolated public func openSileroVadOrNil() -> SileroVadEngine? {
        guard let url = SileroVadEngine.bundledModelURL() else { return nil }
        return try? SileroVadEngine(modelURL: url)
    }

    nonisolated public func openFireRedVadOrNil() -> FireRedVadEngine? {
        guard let url = FireRedVadEngine.bundledModelURL() else { return nil }
        return try? FireRedVadEngine(modelURL: url)
    }
}
