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

public struct IOSBenchmarkEntry: Identifiable, Sendable {
    public let id: String
    public let backend: IOSTranslatorBackend
    public let engineName: String
    public let status: IOSBenchmarkStatus
    public let avgLatencyMs: Int64
    public let charsPerSec: Double
    public let sampleTranslation: String
    public let note: String

    public init(
        id: String = UUID().uuidString,
        backend: IOSTranslatorBackend,
        engineName: String,
        status: IOSBenchmarkStatus,
        avgLatencyMs: Int64 = 0,
        charsPerSec: Double = 0,
        sampleTranslation: String = "",
        note: String = ""
    ) {
        self.id = id
        self.backend = backend
        self.engineName = engineName
        self.status = status
        self.avgLatencyMs = avgLatencyMs
        self.charsPerSec = charsPerSec
        self.sampleTranslation = sampleTranslation
        self.note = note
    }
}

public struct IOSBenchmarkReport: Sendable {
    public let timestamp: Date
    public let targetLanguage: TargetLanguage
    public let entries: [IOSBenchmarkEntry]
    public let recommendedBackend: IOSTranslatorBackend?
    public let recommendationReason: String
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

    @Published public var liveState = LiveSubtitleState()
    @Published public var historyItems: [IOSHistoryItem] = []
    @Published public var benchmarkReport: IOSBenchmarkReport?
    @Published public var isBenchmarkRunning: Bool = false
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
    private var mediaTask: Task<Void, Never>?

    private var memoryObserver: NSObjectProtocol?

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
            aspectPreset: prefs.pipAspectPreset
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
                self.memoryWarningBanner = self.prefs.strings.memoryWarning
            }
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
        liveController.stop()
        let old = loadedEngine
        loadedEngine = nil
        loadedModelVariant = nil
        activeProviderLabel = ""
        modelStatusMessage = "已卸載模型釋放記憶體"
        Task.detached { old?.close() }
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

    public func runTranslationBenchmark() {
        guard !isBenchmarkRunning else { return }
        isBenchmarkRunning = true
        let targetLang = prefs.targetLanguage
        let sampleSrc: CohereLanguage = targetLang == .en ? .zh : .en
        let sampleText = targetLang == .en
            ? "今天的天氣非常適合測試即時離線字幕翻譯速度。"
            : "Real-time offline subtitle translation is now running smoothly on your device."
        let convertTw = prefs.convertChineseToTraditional
        let threads = prefs.numThreads
        let qwenVariant = prefs.selectedQwenVariant
        let useMetal = prefs.qwenUseMetal
        let wasQwenLoaded = qwenTranslator.isLoaded

        Task { [weak self] in
            guard let self else { return }
            var entries: [IOSBenchmarkEntry] = []

            // 1. MarianMT INT8 ONNX
            if self.marianTranslator.hasAnyInstalledPack {
                let t0 = DispatchTime.now().uptimeNanoseconds
                do {
                    let out = try await self.translationRouter.translate(
                        IOSTranslationRouter.RouteRequest(
                            text: sampleText,
                            sourceLanguage: sampleSrc,
                            targetLanguage: targetLang,
                            backend: .marianMt,
                            convertChineseToTraditional: convertTw,
                            numThreads: threads,
                            qwenVariant: qwenVariant,
                            qwenUseMetal: useMetal
                        )
                    )
                    let ms = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - t0) / 1_000_000))
                    let cps = Double(sampleText.count) * 1000.0 / Double(ms)
                    entries.append(IOSBenchmarkEntry(backend: .marianMt, engineName: "MarianMT INT8 ONNX", status: .measured, avgLatencyMs: ms, charsPerSec: cps, sampleTranslation: out.translatedText, note: "免網路 • 推薦預設"))
                } catch {
                    entries.append(IOSBenchmarkEntry(backend: .marianMt, engineName: "MarianMT INT8 ONNX", status: .failed, note: error.localizedDescription))
                }
            } else {
                entries.append(IOSBenchmarkEntry(backend: .marianMt, engineName: "MarianMT INT8 ONNX", status: .notInstalled, note: "請先一鍵全裝 6 組語言包"))
            }

            // 2. Local Qwen3.5 GGUF
            if wasQwenLoaded || qwenVariant.isDownloaded() {
                let t0 = DispatchTime.now().uptimeNanoseconds
                do {
                    if !wasQwenLoaded {
                        self.qwenTranslator.loadModel(variant: qwenVariant, numThreads: threads, useMetal: useMetal)
                    }
                    let out = try await self.translationRouter.translate(
                        IOSTranslationRouter.RouteRequest(
                            text: sampleText,
                            sourceLanguage: sampleSrc,
                            targetLanguage: targetLang,
                            backend: .localQwen,
                            convertChineseToTraditional: convertTw,
                            numThreads: threads,
                            qwenVariant: qwenVariant,
                            qwenUseMetal: useMetal
                        )
                    )
                    let ms = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - t0) / 1_000_000))
                    let cps = Double(sampleText.count) * 1000.0 / Double(ms)
                    entries.append(IOSBenchmarkEntry(backend: .localQwen, engineName: "Qwen3.5 Local LLM", status: .measured, avgLatencyMs: ms, charsPerSec: cps, sampleTranslation: out.translatedText, note: "高準確度但較吃算力與記憶體"))
                } catch {
                    entries.append(IOSBenchmarkEntry(backend: .localQwen, engineName: "Qwen3.5 Local LLM", status: .failed, note: error.localizedDescription))
                }
                if !wasQwenLoaded {
                    self.qwenTranslator.unloadModel()
                }
            } else {
                entries.append(IOSBenchmarkEntry(backend: .localQwen, engineName: "Qwen3.5 Local LLM", status: .notInstalled, note: "尚未下載本機 Qwen 模型"))
            }

            // 3. Google Direct online / hybrid
            let t0 = DispatchTime.now().uptimeNanoseconds
            do {
                let out = try await self.translationRouter.translate(
                    IOSTranslationRouter.RouteRequest(
                        text: sampleText,
                        sourceLanguage: sampleSrc,
                        targetLanguage: targetLang,
                        backend: .hybridDirect,
                        convertChineseToTraditional: convertTw,
                        numThreads: threads,
                        qwenVariant: qwenVariant,
                        qwenUseMetal: useMetal
                    )
                )
                let ms = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - t0) / 1_000_000))
                let cps = Double(sampleText.count) * 1000.0 / Double(ms)
                entries.append(IOSBenchmarkEntry(backend: .hybridDirect, engineName: "Google 線上直譯 / 混合", status: .measured, avgLatencyMs: ms, charsPerSec: cps, sampleTranslation: out.translatedText, note: "需網路連線"))
            } catch {
                entries.append(IOSBenchmarkEntry(backend: .hybridDirect, engineName: "Google 線上直譯 / 混合", status: .failed, note: error.localizedDescription))
            }

            let measured = entries.filter { $0.status == .measured }
            let marian = measured.first { $0.backend == .marianMt }
            let best = marian ?? measured.min(by: { $0.avgLatencyMs < $1.avgLatencyMs })
            let reason: String
            if let m = marian {
                reason = "推薦：MarianMT INT8（實測 \(m.avgLatencyMs) ms，免網路且不佔 LLM 記憶體）"
            } else if let b = best {
                reason = "推薦：\(b.engineName)（實測 \(b.avgLatencyMs) ms；離線極速建議一鍵全裝 MarianMT）"
            } else {
                reason = "建議先一鍵全裝 MarianMT 語言包後再執行實測。"
            }

            self.benchmarkReport = IOSBenchmarkReport(
                timestamp: Date(),
                targetLanguage: targetLang,
                entries: entries,
                recommendedBackend: best?.backend ?? .marianMt,
                recommendationReason: reason
            )
            self.isBenchmarkRunning = false
        }
    }

    public func applyBenchmarkRecommendation() {
        guard let rec = benchmarkReport?.recommendedBackend else { return }
        prefs.translatorBackend = rec
    }

    @discardableResult
    public func applySmartAutoConfig() -> String {
        let pickVariant: IOSModelVariant = IOSModelVariant.isFullModelMemoryRecommended ? .fullInt8 : .nanoInt8
        prefs.selectedModelVariant = pickVariant
        prefs.translatorBackend = .marianMt
        prefs.autoTranslate = true
        prefs.autoVadEnabled = true
        prefs.liveInterimEnabled = true
        prefs.overlayHistoryLines = 1
        prefs.pipAspectPreset = .slimWide
        pipManager.applyAppearance(
            showOriginal: prefs.pipShowOriginal,
            fontSize: prefs.pipFontSize,
            aspectPreset: prefs.pipAspectPreset,
            historyLineCount: prefs.overlayHistoryLines
        )
        let lang = prefs.resolvedUiLanguage
        let varName = pickVariant == .fullInt8 ? "Full INT8" : "Nano INT8"
        return iosPickText(
            lang,
            zhTW: "已套用自動最佳配置：\(varName) • MarianMT • 自動 VAD • 雙行字幕",
            en: "Smart Auto-Config applied: \(varName) • MarianMT • Auto-VAD • 2-line captions",
            ja: "自動最適構成を適用: \(varName) • MarianMT • 自動 VAD • 2行字幕",
            ko: "자동 최적 구성 적용: \(varName) • MarianMT • 자동 VAD • 2줄 자막",
            zhCN: "已应用自动最佳配置：\(varName) • MarianMT • 自动 VAD • 双行字幕"
        )
    }

    public func transcribeMediaFile(url: URL, displayName: String) {
        guard let engine = loadedEngine else {
            mediaStatusText = "請先在「模型與設定」下載並載入模型"
            return
        }
        mediaTask?.cancel()
        isTranscribingMedia = true
        mediaProgress = 0
        mediaResultOriginal = ""
        mediaResultTranslated = ""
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

        mediaTask = Task { [weak self] in
            guard let self else { return }
            let startNs = DispatchTime.now().uptimeNanoseconds
            do {
                let accessed = url.startAccessingSecurityScopedResource()
                defer { if accessed { url.stopAccessingSecurityScopedResource() } }

                let samples = try await IOSMediaDecoder.decodeTo16kMono(url: url) { p in
                    Task { @MainActor [weak self] in
                        self?.mediaProgress = p * 0.45
                    }
                }
                let decodeMs = Int64((DispatchTime.now().uptimeNanoseconds - startNs) / 1_000_000)

                await MainActor.run {
                    self.mediaStatusText = "Cohere Transcribe 2.0 辨識中..."
                    self.mediaProgress = 0.48
                }

                let asrRes = try await Task.detached(priority: .userInitiated) {
                    try engine.transcribe(
                        audioSamples: samples,
                        language: sourceLang,
                        mode: transcriptMode,
                        onPartialText: { partial in
                            let localized = ((convertZhTw || targetLang == .zhTW) && ScriptLanguageResolver.isPureChineseCandidate(partial, sourceHint: sourceLang))
                                ? OpenCcBundleLoader.shared.toTraditional(partial)
                                : partial
                            Task { @MainActor [weak self] in
                                self?.mediaResultOriginal = localized
                            }
                        },
                        isCancelled: { Task.isCancelled },
                        onChunkProgress: { done, total in
                            Task { @MainActor [weak self] in
                                let frac = total > 0 ? Double(done) / Double(total) : 1.0
                                self?.mediaProgress = 0.48 + frac * 0.42
                            }
                        },
                        enableRepetitionGuard: repGuard
                    )
                }.value

                let cleanText = sanitizer ? TranscriptSanitizer.clean(asrRes.text) : asrRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
                var translated = ""
                var txMs: Int64 = 0
                var detectedCode = sourceLang.code
                var backendLabel = ""

                if autoTranslate && !cleanText.isEmpty {
                    await MainActor.run { self.mediaStatusText = "正在翻譯..." }
                    let txStart = DispatchTime.now().uptimeNanoseconds
                    let out = try await self.translationRouter.translate(
                        IOSTranslationRouter.RouteRequest(
                            text: cleanText,
                            sourceLanguage: sourceLang,
                            targetLanguage: targetLang,
                            backend: backend,
                            convertChineseToTraditional: convertZhTw,
                            apiEndpoint: endpoint,
                            apiKey: key,
                            apiModel: model,
                            numThreads: threads,
                            qwenVariant: qwenVariant,
                            qwenUseMetal: qwenUseMetal,
                            onPartialTranslation: { partialTx in
                                Task { @MainActor [weak self] in
                                    self?.mediaResultTranslated = partialTx
                                }
                            }
                        )
                    )
                    txMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - txStart) / 1_000_000))
                    translated = out.translatedText
                    detectedCode = out.detectedSourceLanguageCode
                    backendLabel = out.usedBackendLabel
                }

                let totalMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - startNs) / 1_000_000))
                let measurement = LatencyMeasurement(
                    inputMode: .mediaFile,
                    sourceLabel: displayName,
                    audioDurationSec: asrRes.audioDurationSec,
                    captureOrDecodeLatencyMs: decodeMs,
                    featureLatencyMs: asrRes.featureTimeMs,
                    encoderLatencyMs: asrRes.encoderTimeMs,
                    firstTokenLatencyMs: asrRes.firstTokenLatencyMs,
                    asrLatencyMs: asrRes.inferenceTimeMs,
                    translateLatencyMs: txMs,
                    totalLatencyMs: totalMs,
                    rtf: asrRes.rtf,
                    chunkCount: asrRes.chunkCount,
                    tokenCount: asrRes.tokenCount
                )
                let item = IOSHistoryItem(
                    sourceLangCode: detectedCode,
                    targetLangCode: targetLang.code,
                    transcriptText: cleanText,
                    translatedText: translated,
                    audioDurationSec: asrRes.audioDurationSec,
                    inferenceTimeMs: asrRes.inferenceTimeMs,
                    rtf: asrRes.rtf,
                    backendLabel: backendLabel,
                    inputModeId: InputMode.mediaFile.rawValue,
                    sourceLabel: displayName,
                    decodeLatencyMs: decodeMs,
                    firstTokenLatencyMs: asrRes.firstTokenLatencyMs,
                    translateLatencyMs: txMs,
                    totalLatencyMs: totalMs
                )

                self.mediaResultOriginal = cleanText
                self.mediaResultTranslated = translated
                self.mediaProgress = 1.0
                self.mediaStatusText = "完成（總耗時 \(LatencyFormatter.formatMs(totalMs)) • RTF \(LatencyFormatter.formatRtf(asrRes.rtf))）"
                self.isTranscribingMedia = false
                self.appendHistoryAndRecordStats(item, measurement: measurement)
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

    public func openSileroVadOrNil() -> SileroVadEngine? {
        guard let url = SileroVadEngine.bundledModelURL() else { return nil }
        return try? SileroVadEngine(modelURL: url)
    }
}
