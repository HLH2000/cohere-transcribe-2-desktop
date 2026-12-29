import Foundation

/// Pipelined real-time capture -> Silero VAD v5 -> Cohere ASR -> parallel Translation loop.
/// Mirrors `DesktopLiveController.kt` and Android v1.6.0 decoupled sticky language tracking.
@MainActor
public final class IOSLiveController {
    private unowned let hub: IOSEngineHub
    private let micCapture = IOSMicrophoneCapture()
    private let broadcastRx = BroadcastAudioReceiver()

    private let processingQueue = DispatchQueue(label: "com.cohere.transcribe.live.asr", qos: .userInitiated)
    private let stateLock = NSLock()
    private let stickyTracker = StickyLanguageTracker()

    private var activeVad: SileroVadEngine?
    private var activeSegmenter: LiveSpeechSegmenter?
    private var energyFallback: EnergyVadDetector?
    private var isPaused = false
    private var stopFlag = false
    private var isWorkerBusy = false
    private var lastConfiguredSource: CohereLanguage = .auto
    private var lastUiPushNs: UInt64 = 0
    private var lastConfigSyncNs: UInt64 = 0
    private var lastPushedAutoStatus: String = ""
    private var asrRtfEma: Double = 0.25
    private var interimTxTask: Task<Void, Never>?
    private var activeMode: InputMode = .systemAudio

    private static let maxInterimSamples = 35_200 // trailing 2.2 s @ 16 kHz

    private var pendingFinal: (samples: [Float], reason: String, readyNs: UInt64)?
    private var pendingInterim: [Float]?

    public init(hub: IOSEngineHub) {
        self.hub = hub
        broadcastRx.onConnectionChange = { [weak self] connected in
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.hub.liveState.isBroadcastConnected = connected
                if self.hub.liveState.isRunning && self.activeMode == .systemAudio {
                    let strings = self.hub.prefs.strings
                    self.hub.liveState.statusText = connected
                        ? strings.broadcastConnectedStatus
                        : strings.broadcastListenPrompt
                }
            }
        }
    }

    public func start(mode: InputMode) {
        guard mode == .systemAudio || mode == .microphone else { return }
        let strings = hub.prefs.strings
        guard hub.loadedEngine != nil else {
            hub.liveState.errorMessage = strings.missingModelError
            return
        }

        stop()
        activeMode = mode
        stateLock.lock()
        stopFlag = false
        isPaused = false
        pendingFinal = nil
        pendingInterim = nil
        stickyTracker.reset()
        lastConfiguredSource = hub.prefs.sourceLanguage
        stateLock.unlock()

        let vad = hub.openSileroVadOrNil()
        activeVad = vad
        let vadConfig = hub.prefs.currentVadConfig()
        let fallback = EnergyVadDetector()
        energyFallback = fallback
        let vadName: String
        let segmenter: LiveSpeechSegmenter
        if let vad {
            vadName = "Silero VAD v5 (ONNX)"
            segmenter = LiveSpeechSegmenter(config: vadConfig) { frame in
                (try? vad.predictSpeechProbability(frame512: frame)) ?? fallback.adaptiveSpeechProbability(frame: frame)
            }
        } else {
            vadName = "Energy VAD"
            segmenter = LiveSpeechSegmenter(config: vadConfig) { frame in
                fallback.adaptiveSpeechProbability(frame: frame)
            }
        }
        activeSegmenter = segmenter

        hub.liveState = LiveSubtitleState(
            isRunning: true,
            isPaused: false,
            isBroadcastConnected: false,
            activeMode: mode,
            vadBackendName: vadName,
            statusText: mode == .systemAudio
                ? strings.broadcastPortReady
                : strings.micLiveStatus,
            noHistoryMode: hub.prefs.noHistoryMode
        )

        if hub.prefs.translatorBackend == .marianMt || hub.prefs.translatorBackend == .hybridDirect {
            hub.marianTranslator.warmUp(
                sourceHint: hub.prefs.sourceLanguage,
                targetLanguage: hub.prefs.targetLanguage,
                numThreads: hub.prefs.numThreads
            )
        } else if hub.prefs.translatorBackend == .localQwen && !hub.qwenTranslator.isLoaded {
            let variant = hub.prefs.selectedQwenVariant
            if variant.isDownloaded() {
                hub.qwenTranslator.loadModel(
                    variant: variant,
                    numThreads: hub.prefs.numThreads,
                    useMetal: hub.prefs.qwenUseMetal
                )
            }
        }

        if mode == .systemAudio {
            broadcastRx.start(
                onSamples: { [weak self] samples in
                    self?.handleAudioSamples(samples)
                },
                onError: { [weak self] msg in
                    Task { @MainActor [weak self] in
                        self?.hub.liveState.errorMessage = msg
                    }
                }
            )
        } else {
            do {
                try micCapture.start { [weak self] samples in
                    self?.handleAudioSamples(samples)
                }
            } catch {
                stop()
                hub.liveState.errorMessage = hub.prefs.strings.micFailed(error.localizedDescription)
            }
        }
    }

    public func togglePause() {
        stateLock.lock()
        isPaused.toggle()
        let paused = isPaused
        if paused { pendingInterim = nil }
        stateLock.unlock()

        if paused {
            interimTxTask?.cancel()
            interimTxTask = nil
        }

        hub.liveState.isPaused = paused
        hub.liveState.statusText = paused ? "已暫停辨識" : "監聽中..."
        if paused {
            hub.liveState.isVadSpeaking = false
            hub.liveState.vadSpeechProb = 0
        }
    }

    public func stop() {
        interimTxTask?.cancel()
        interimTxTask = nil

        stateLock.lock()
        stopFlag = true
        pendingFinal = nil
        pendingInterim = nil
        lastConfigSyncNs = 0
        lastPushedAutoStatus = ""
        asrRtfEma = 0.25
        stickyTracker.reset()
        stateLock.unlock()

        micCapture.stop()
        broadcastRx.stop()
        activeVad?.close()
        activeVad = nil
        activeSegmenter = nil
        energyFallback = nil

        hub.liveState.isRunning = false
        hub.liveState.isPaused = false
        hub.liveState.isBroadcastConnected = false
        hub.liveState.isVadSpeaking = false
        hub.liveState.vadSpeechProb = 0
        hub.liveState.autoVadStatus = ""
        hub.liveState.audioLevel = 0
        hub.liveState.interimOriginal = ""
        hub.liveState.interimTranslated = ""
        hub.liveState.statusText = "已停止"
    }

    private func handleAudioSamples(_ samples: [Float]) {
        stateLock.lock()
        let stopped = stopFlag
        let paused = isPaused
        stateLock.unlock()
        guard !stopped, !paused, let seg = activeSegmenter else { return }

        let nowNs = DispatchTime.now().uptimeNanoseconds
        if lastConfigSyncNs == 0 || nowNs - lastConfigSyncNs >= 500_000_000 {
            lastConfigSyncNs = nowNs
            seg.config = hub.prefs.currentVadConfig()
            stateLock.lock()
            let rtf = asrRtfEma
            stateLock.unlock()
            if rtf > 0.75 {
                seg.dynamicInterimCooldownMs = -1
            } else if rtf > 0.45 {
                seg.dynamicInterimCooldownMs = 1_800
            } else {
                seg.dynamicInterimCooldownMs = 950
            }
        }

        let rms = EnergyVadDetector.computeRms(samples)
        let level = min(1.0, max(0.0, rms * 5.0))
        let events = seg.processSamples(samples)

        for ev in events {
            switch ev {
            case .interimSnapshot(let snap, _):
                if hub.prefs.liveInterimEnabled {
                    stateLock.lock()
                    pendingInterim = snap
                    stateLock.unlock()
                    scheduleWorkerIfNeeded()
                }
            case .finalSegment(let segSamples, let reason):
                stateLock.lock()
                pendingInterim = nil
                pendingFinal = (segSamples, reason, DispatchTime.now().uptimeNanoseconds)
                stateLock.unlock()
                Task { @MainActor [weak self] in
                    self?.interimTxTask?.cancel()
                    self?.interimTxTask = nil
                }
                scheduleWorkerIfNeeded()
            }
        }

        if nowNs - lastUiPushNs >= 200_000_000 {
            lastUiPushNs = nowNs
            let prob = seg.lastSpeechProb
            let speaking = seg.isSpeaking
            let tel = seg.autoVadTelemetry()
            Task { @MainActor [weak self] in
                guard let self, self.hub.liveState.isRunning else { return }
                let lang = self.hub.prefs.resolvedUiLanguage
                let autoStatus: String
                if tel.enabled {
                    let regimeLabel: String
                    switch tel.regime {
                    case .studioClean: regimeLabel = iosPickText(lang, zhTW: "棚內清晰", en: "Studio", ja: "スタジオ", ko: "스튜디오", zhCN: "棚内清晰")
                    case .bgmMusic: regimeLabel = iosPickText(lang, zhTW: "BGM音樂", en: "BGM", ja: "BGM", ko: "BGM", zhCN: "BGM音乐")
                    case .reverbCrowd: regimeLabel = iosPickText(lang, zhTW: "混響人潮", en: "Reverb/Crowd", ja: "残響/歓声", ko: "잔향/군중", zhCN: "混响人潮")
                    case .dynamicNoisy: regimeLabel = iosPickText(lang, zhTW: "高動態噪音", en: "Dynamic", ja: "高ダイナミック", ko: "고다이나믹", zhCN: "高动态噪音")
                    }
                    let paceLabel: String
                    switch tel.speechPace {
                    case .fast: paceLabel = iosPickText(lang, zhTW: "快語速", en: "Fast", ja: "早口", ko: "빠름", zhCN: "快语速")
                    case .normal: paceLabel = iosPickText(lang, zhTW: "一般語速", en: "Normal", ja: "標準速度", ko: "보통 속도", zhCN: "一般语速")
                    case .deliberate: paceLabel = iosPickText(lang, zhTW: "慢語速", en: "Slow", ja: "ゆっくり", ko: "느림", zhCN: "慢语速")
                    }
                    let thText = String(format: "%.2f", tel.effectiveStartThreshold)
                    autoStatus = iosPickText(
                        lang,
                        zhTW: "自動 VAD v3 • \(regimeLabel) • \(paceLabel) • 閾值 \(thText) • \(tel.effectiveHangoverMs)ms",
                        en: "Auto-VAD v3 • \(regimeLabel) • \(paceLabel) • th \(thText) • \(tel.effectiveHangoverMs)ms",
                        ja: "自動 VAD v3 • \(regimeLabel) • \(paceLabel) • 閾値 \(thText) • \(tel.effectiveHangoverMs)ms",
                        ko: "자동 VAD v3 • \(regimeLabel) • \(paceLabel) • 임계 \(thText) • \(tel.effectiveHangoverMs)ms",
                        zhCN: "自动 VAD v3 • \(regimeLabel) • \(paceLabel) • 阈值 \(thText) • \(tel.effectiveHangoverMs)ms"
                    )
                } else {
                    autoStatus = ""
                }
                self.hub.liveState.vadSpeechProb = prob
                self.hub.liveState.isVadSpeaking = speaking
                if autoStatus != self.lastPushedAutoStatus {
                    self.lastPushedAutoStatus = autoStatus
                    self.hub.liveState.autoVadStatus = autoStatus
                }
                self.hub.liveState.audioLevel = level
            }
        }
    }

    private func scheduleWorkerIfNeeded() {
        stateLock.lock()
        if isWorkerBusy || stopFlag {
            stateLock.unlock()
            return
        }
        isWorkerBusy = true
        stateLock.unlock()

        processingQueue.async { [weak self] in
            guard let self else { return }
            while true {
                self.stateLock.lock()
                if self.stopFlag {
                    self.isWorkerBusy = false
                    self.stateLock.unlock()
                    return
                }
                if let finalItem = self.pendingFinal {
                    self.pendingFinal = nil
                    self.stateLock.unlock()
                    self.processFinal(finalItem.samples, reason: finalItem.reason, readyNs: finalItem.readyNs)
                    continue
                }
                if let interimSamples = self.pendingInterim, !self.isPaused {
                    self.pendingInterim = nil
                    self.stateLock.unlock()
                    self.processInterim(interimSamples)
                    continue
                }
                self.isWorkerBusy = false
                self.stateLock.unlock()
                return
            }
        }
    }

    private func resolveEffectiveSource(configured: CohereLanguage, stickyEnabled: Bool) -> CohereLanguage {
        stateLock.lock()
        defer { stateLock.unlock() }
        if !stickyEnabled {
            stickyTracker.reset()
            lastConfiguredSource = configured
            return configured
        }
        if configured != lastConfiguredSource {
            stickyTracker.reset()
            lastConfiguredSource = configured
        }
        return stickyTracker.effectiveLanguage(configured: configured)
    }

    private func processInterim(_ samples: [Float]) {
        guard let engine = hub.loadedEngine else { return }
        let configured = hub.prefs.sourceLanguage
        let effective = resolveEffectiveSource(configured: configured, stickyEnabled: hub.prefs.enableStickyAutoLanguage)
        let mode = hub.prefs.transcriptMode
        let sanitizer = hub.prefs.enableTranscriptSanitizer
        let threads = hub.prefs.numThreads
        let clippedSamples: [Float]
        if samples.count > Self.maxInterimSamples {
            clippedSamples = Array(samples.suffix(Self.maxInterimSamples))
        } else {
            clippedSamples = samples
        }

        guard let res = try? engine.transcribe(
            audioSamples: clippedSamples,
            language: effective,
            mode: mode,
            isCancelled: { [weak self] in
                guard let self else { return true }
                self.stateLock.lock()
                let cancel = self.stopFlag || self.isPaused || self.pendingFinal != nil
                self.stateLock.unlock()
                return cancel
            },
            enableRepetitionGuard: true,
            maxTokensCap: 24
        ) else { return }

        let targetLang = hub.prefs.targetLanguage
        let convertZhTw = hub.prefs.convertChineseToTraditional
        let convertPartialTw = convertZhTw || targetLang == .zhTW
        let rawInterimDisplay = sanitizer ? TranscriptSanitizer.clean(res.text) : res.text.trimmingCharacters(in: .whitespacesAndNewlines)
        let localizedInterim = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(rawInterimDisplay, sourceHint: configured))
            ? OpenCcBundleLoader.shared.toTraditional(rawInterimDisplay)
            : rawInterimDisplay
        stateLock.lock()
        let lockedForInterim = stickyTracker.lockedLanguage
        stateLock.unlock()
        let display = TranscriptSanitizer.filterLiveTranscript(
            localizedInterim,
            avgLogProb: res.avgLogProb,
            noSpeechProb: res.noSpeechProb,
            speechConfidence: res.noSpeechProb > 0.3 ? 0.5 : 0.85,
            snrDb: activeSegmenter?.autoVadTelemetry().snrDb ?? 15,
            expectedSource: configured,
            lockedLanguage: lockedForInterim
        )
        guard !display.isEmpty else { return }

        let backend = hub.prefs.translatorBackend
        let canTranslate = hub.prefs.autoTranslate
            && backend != .customApi
            && backend != .localQwen
            && (backend != .marianMt || hub.marianTranslator.hasAnyInstalledPack)
        let qwenVariant = hub.prefs.selectedQwenVariant
        let qwenUseMetal = hub.prefs.qwenUseMetal

        Task { @MainActor [weak self] in
            guard let self, self.hub.liveState.isRunning else { return }
            self.hub.liveState.interimOriginal = display
            let prevForInterim = Array(self.hub.liveState.recentLines.prefix(2).map { $0.translatedText.isEmpty ? $0.originalText : $0.translatedText })
            self.hub.pipManager.updateSubtitle(
                original: display,
                translated: self.hub.liveState.interimTranslated,
                status: "辨識中...",
                showOriginal: self.hub.prefs.pipShowOriginal,
                fontSize: self.hub.prefs.pipFontSize,
                aspectPreset: self.hub.prefs.pipAspectPreset,
                previousLines: prevForInterim,
                historyLineCount: self.hub.prefs.overlayHistoryLines
            )

            self.stateLock.lock()
            let hasPendingFinal = self.pendingFinal != nil || self.stopFlag || self.isPaused
            self.stateLock.unlock()
            if canTranslate && !hasPendingFinal {
                self.interimTxTask?.cancel()
                self.interimTxTask = Task { @MainActor [weak self] in
                    guard let self, !Task.isCancelled, self.hub.liveState.isRunning else { return }
                    if let out = try? await self.hub.translationRouter.translate(
                        IOSTranslationRouter.RouteRequest(
                            text: display,
                            sourceLanguage: configured,
                            targetLanguage: targetLang,
                            backend: backend,
                            convertChineseToTraditional: convertZhTw,
                            isInterim: true,
                            numThreads: threads,
                            qwenVariant: qwenVariant,
                            qwenUseMetal: qwenUseMetal
                        )
                    ) {
                        guard !Task.isCancelled, self.hub.liveState.isRunning else { return }
                        self.stateLock.lock()
                        let blocked = self.stopFlag || self.isPaused || self.pendingFinal != nil
                        self.stateLock.unlock()
                        guard !blocked else { return }
                        self.hub.liveState.interimTranslated = out.translatedText
                        let updatedPrev = Array(self.hub.liveState.recentLines.prefix(2).map { $0.translatedText.isEmpty ? $0.originalText : $0.translatedText })
                        self.hub.pipManager.updateSubtitle(
                            original: display,
                            translated: out.translatedText,
                            status: "辨識中...",
                            showOriginal: self.hub.prefs.pipShowOriginal,
                            fontSize: self.hub.prefs.pipFontSize,
                            aspectPreset: self.hub.prefs.pipAspectPreset,
                            previousLines: updatedPrev,
                            historyLineCount: self.hub.prefs.overlayHistoryLines
                        )
                    }
                }
            }
        }
    }

    private func processFinal(_ samples: [Float], reason: String, readyNs: UInt64) {
        guard let engine = hub.loadedEngine else { return }
        Task { @MainActor [weak self] in
            self?.interimTxTask?.cancel()
            self?.interimTxTask = nil
        }
        let queueWaitMs = max(Int64(0), Int64((DispatchTime.now().uptimeNanoseconds - readyNs) / 1_000_000))
        let configured = hub.prefs.sourceLanguage
        let stickyEnabled = hub.prefs.enableStickyAutoLanguage
        let effective = resolveEffectiveSource(configured: configured, stickyEnabled: stickyEnabled)
        let transcriptMode = hub.prefs.transcriptMode
        let sanitizer = hub.prefs.enableTranscriptSanitizer
        let autoTranslate = hub.prefs.autoTranslate
        let targetLang = hub.prefs.targetLanguage
        let convertZhTw = hub.prefs.convertChineseToTraditional
        let convertPartialTw = convertZhTw || targetLang == .zhTW
        let backend = hub.prefs.translatorBackend
        let apiEndpoint = hub.prefs.apiEndpoint
        let apiKey = hub.prefs.apiKey
        let apiModel = hub.prefs.apiModel
        let threads = hub.prefs.numThreads
        let qwenVariant = hub.prefs.selectedQwenVariant
        let qwenUseMetal = hub.prefs.qwenUseMetal
        let captureMode = activeMode
        let segConf = activeSegmenter?.lastEmittedSpeechConfidence ?? 1.0
        let segSnr = activeSegmenter?.lastEmittedSnrDb ?? 15.0

        var lastPartialNs: UInt64 = 0
        guard let asrRes = try? engine.transcribe(
            audioSamples: samples,
            language: effective,
            mode: transcriptMode,
            onPartialText: { [weak self] partial in
                let now = DispatchTime.now().uptimeNanoseconds
                let trimmedRaw = partial.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmedRaw.isEmpty && now - lastPartialNs >= 150_000_000 {
                    lastPartialNs = now
                    let localized = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(trimmedRaw, sourceHint: configured))
                        ? OpenCcBundleLoader.shared.toTraditional(trimmedRaw)
                        : trimmedRaw
                    Task { @MainActor [weak self] in
                        guard let self, self.hub.liveState.isRunning else { return }
                        self.hub.liveState.interimOriginal = localized
                    }
                }
            },
            isCancelled: { [weak self] in
                guard let self else { return true }
                self.stateLock.lock()
                let cancel = self.stopFlag
                self.stateLock.unlock()
                return cancel
            },
            onFirstToken: { [weak self] ttft in
                Task { @MainActor [weak self] in
                    self?.hub.liveState.latestTtftMs = ttft
                }
            },
            enableRepetitionGuard: true
        ) else { return }

        stateLock.lock()
        asrRtfEma = min(5.0, max(0.05, 0.65 * asrRtfEma + 0.35 * asrRes.rtf))
        let lockedLang = stickyTracker.lockedLanguage
        stateLock.unlock()

        let rawFinal = sanitizer ? TranscriptSanitizer.clean(asrRes.text) : asrRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
        let localizedFinal = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(rawFinal, sourceHint: configured))
            ? OpenCcBundleLoader.shared.toTraditional(rawFinal)
            : rawFinal
        let display = TranscriptSanitizer.filterLiveTranscript(
            localizedFinal,
            avgLogProb: asrRes.avgLogProb,
            noSpeechProb: asrRes.noSpeechProb,
            speechConfidence: segConf,
            snrDb: segSnr,
            expectedSource: configured,
            lockedLanguage: lockedLang
        )
        if display.isEmpty {
            Task { @MainActor [weak self] in
                guard let self else { return }
                self.hub.liveState.interimOriginal = ""
                self.hub.liveState.interimTranslated = ""
            }
            if stickyEnabled {
                stateLock.lock()
                stickyTracker.onEmptyOrBlankResult()
                let locked = stickyTracker.lockedLanguage?.code ?? ""
                stateLock.unlock()
                Task { @MainActor [weak self] in
                    self?.hub.liveState.stickyAutoLangCode = locked
                }
            }
            return
        }

        Task { @MainActor [weak self] in
            guard let self, self.hub.liveState.isRunning else { return }
            self.hub.liveState.interimOriginal = display
            if autoTranslate {
                self.hub.liveState.statusText = backend == .localQwen ? "Qwen3.5 翻譯中..." : "翻譯中..."
            }
            var translated = ""
            var detectedCode = configured.code
            var detectedConf: Float = configured != .auto ? 1.0 : 0.0
            var backendLabel = ""
            var translateMs: Int64 = 0
            var txError: String?

            if autoTranslate {
                let txStart = DispatchTime.now().uptimeNanoseconds
                do {
                    let out = try await self.hub.translationRouter.translate(
                        IOSTranslationRouter.RouteRequest(
                            text: display,
                            sourceLanguage: configured,
                            targetLanguage: targetLang,
                            backend: backend,
                            convertChineseToTraditional: convertZhTw,
                            apiEndpoint: apiEndpoint,
                            apiKey: apiKey,
                            apiModel: apiModel,
                            isInterim: false,
                            numThreads: threads,
                            qwenVariant: qwenVariant,
                            qwenUseMetal: qwenUseMetal,
                            onPartialTranslation: { [weak self] partialTx in
                                Task { @MainActor [weak self] in
                                    guard let self, self.hub.liveState.isRunning else { return }
                                    self.hub.liveState.interimTranslated = partialTx
                                    let prevForPartial = Array(self.hub.liveState.recentLines.prefix(2).map { $0.translatedText.isEmpty ? $0.originalText : $0.translatedText })
                                    self.hub.pipManager.updateSubtitle(
                                        original: display,
                                        translated: partialTx,
                                        status: "\(captureMode.shortLabelZh) • 生成中...",
                                        showOriginal: self.hub.prefs.pipShowOriginal,
                                        fontSize: self.hub.prefs.pipFontSize,
                                        aspectPreset: self.hub.prefs.pipAspectPreset,
                                        previousLines: prevForPartial,
                                        historyLineCount: self.hub.prefs.overlayHistoryLines
                                    )
                                }
                            }
                        )
                    )
                    translateMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - txStart) / 1_000_000))
                    translated = out.translatedText
                    detectedCode = out.detectedSourceLanguageCode
                    detectedConf = out.detectedConfidence
                    backendLabel = out.usedBackendLabel
                } catch {
                    translateMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - txStart) / 1_000_000))
                    txError = error.localizedDescription
                }
            }

            var lockedCode = ""
            if stickyEnabled {
                self.stateLock.lock()
                lockedCode = self.stickyTracker.observe(
                    configured: configured,
                    detectedCode: detectedCode,
                    confidence: detectedConf,
                    textLength: display.count
                )?.code ?? ""
                self.stateLock.unlock()
            }

            let totalMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - readyNs) / 1_000_000))
            let sourceLabel = captureMode == .systemAudio ? "跨 App 螢幕廣播（\(reason)）" : "麥克風即時字幕（\(reason)）"

            let line = LiveSubtitleLine(
                originalText: display,
                translatedText: translated,
                latencyMs: totalMs,
                rtf: asrRes.rtf,
                sourceMode: captureMode,
                reason: reason
            )

            self.hub.liveState.interimOriginal = ""
            self.hub.liveState.interimTranslated = ""
            self.hub.liveState.latestOriginal = display
            self.hub.liveState.latestTranslated = translated
            self.hub.liveState.latestLatencyMs = totalMs
            self.hub.liveState.latestTtftMs = asrRes.firstTokenLatencyMs
            self.hub.liveState.latestRtf = asrRes.rtf
            self.hub.liveState.stickyAutoLangCode = (stickyEnabled && configured == .auto) ? lockedCode : ""
            self.hub.liveState.errorMessage = txError
            self.hub.liveState.statusText = "延遲 \(LatencyFormatter.formatMs(totalMs)) • RTF \(LatencyFormatter.formatRtf(asrRes.rtf))"
            let previousForFinal = Array(self.hub.liveState.recentLines.prefix(2).map { $0.translatedText.isEmpty ? $0.originalText : $0.translatedText })
            self.hub.liveState.recentLines = Array(([line] + self.hub.liveState.recentLines).prefix(50))

            self.hub.pipManager.updateSubtitle(
                original: display,
                translated: translated,
                status: "\(captureMode.shortLabelZh) • \(LatencyFormatter.formatMs(totalMs))",
                showOriginal: self.hub.prefs.pipShowOriginal,
                fontSize: self.hub.prefs.pipFontSize,
                aspectPreset: self.hub.prefs.pipAspectPreset,
                previousLines: previousForFinal,
                historyLineCount: self.hub.prefs.overlayHistoryLines
            )

            let measurement = LatencyMeasurement(
                inputMode: captureMode,
                sourceLabel: sourceLabel,
                audioDurationSec: asrRes.audioDurationSec,
                captureOrDecodeLatencyMs: queueWaitMs,
                featureLatencyMs: asrRes.featureTimeMs,
                encoderLatencyMs: asrRes.encoderTimeMs,
                firstTokenLatencyMs: asrRes.firstTokenLatencyMs,
                asrLatencyMs: asrRes.inferenceTimeMs,
                translateLatencyMs: translateMs,
                totalLatencyMs: totalMs,
                rtf: asrRes.rtf,
                chunkCount: asrRes.chunkCount,
                tokenCount: asrRes.tokenCount
            )
            let item = IOSHistoryItem(
                sourceLangCode: detectedCode,
                targetLangCode: targetLang.code,
                transcriptText: display,
                translatedText: translated,
                audioDurationSec: asrRes.audioDurationSec,
                inferenceTimeMs: asrRes.inferenceTimeMs,
                rtf: asrRes.rtf,
                backendLabel: backendLabel,
                inputModeId: captureMode.rawValue,
                sourceLabel: sourceLabel,
                decodeLatencyMs: queueWaitMs,
                firstTokenLatencyMs: asrRes.firstTokenLatencyMs,
                translateLatencyMs: translateMs,
                totalLatencyMs: totalMs
            )
            self.hub.appendHistoryAndRecordStats(item, measurement: measurement)
        }
    }
}
