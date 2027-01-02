import Foundation

/// Pipelined real-time capture -> Silero VAD v5 -> Cohere ASR -> parallel Translation loop.
/// Mirrors `DesktopLiveController.kt` and Android v1.6.0 decoupled sticky language tracking.
@MainActor
public final class IOSLiveController {
    private unowned let hub: IOSEngineHub
    private let micCapture = IOSMicrophoneCapture()
    private let broadcastRx = BroadcastAudioReceiver()

    private let processingQueue = DispatchQueue(label: "com.cohere.transcribe.live.asr", qos: .userInitiated)
    private let refineQueue = DispatchQueue(label: "com.cohere.transcribe.live.refine", qos: .utility)
    private let stateLock = NSLock()
    private let stickyTracker = StickyLanguageTracker()
    private let agreementStabilizer = LocalAgreementStabilizer()
    private let clauseTranslator = IncrementalClauseTranslator()
    private var utteranceSeq: UInt64 = 0

    private final class DualVadBox {
        private let lock = NSLock()
        private var silero: SileroVadEngine?
        private var fireRed: FireRedVadEngine?
        private let fireRedLoader: () -> FireRedVadEngine?
        private var fireRedAttempted = false
        private var fireRedFailed = false
        private var closed = false
        private var activeChant = false

        init(silero: SileroVadEngine?, initialChant: Bool, fireRedLoader: @escaping () -> FireRedVadEngine?) {
            self.silero = silero
            self.activeChant = initialChant
            self.fireRedLoader = fireRedLoader
        }

        func setChantMode(_ isChant: Bool) {
            lock.lock()
            activeChant = isChant
            lock.unlock()
        }

        func activeLabel(isChant: Bool) -> String {
            lock.lock()
            defer { lock.unlock() }
            if isChant && !fireRedFailed {
                return "FireRedVAD (聖歌/合唱)"
            }
            if silero != nil {
                return "Silero VAD v5 (ONNX)"
            }
            return "Energy VAD"
        }

        func predict(frame: [Float], fallback: EnergyVadDetector) -> Float {
            lock.lock()
            if closed {
                lock.unlock()
                return fallback.adaptiveSpeechProbability(frame: frame)
            }
            let wantChant = activeChant
            if wantChant {
                if !fireRedAttempted {
                    fireRedAttempted = true
                    let loaded = fireRedLoader()
                    fireRed = loaded
                    fireRedFailed = (loaded == nil)
                }
                if let fr = fireRed {
                    lock.unlock()
                    return (try? fr.predictSpeechProbability(frame512: frame)) ?? fallback.adaptiveSpeechProbability(frame: frame)
                }
            }
            let sil = silero
            lock.unlock()
            if let sil {
                return (try? sil.predictSpeechProbability(frame512: frame)) ?? fallback.adaptiveSpeechProbability(frame: frame)
            }
            return fallback.adaptiveSpeechProbability(frame: frame)
        }

        func close() {
            lock.lock()
            if closed {
                lock.unlock()
                return
            }
            closed = true
            let s = silero
            let f = fireRed
            silero = nil
            fireRed = nil
            lock.unlock()
            f?.close()
            s?.close()
        }
    }

    private var activeDualVad: DualVadBox?
    private var activeSegmenter: LiveSpeechSegmenter?
    private var energyFallback: EnergyVadDetector?
    private var isPaused = false
    private var stopFlag = false
    private var isWorkerBusy = false
    private var lastConfiguredSource: CohereLanguage = .auto
    private var lastUiPushNs: UInt64 = 0
    private var lastConfigSyncNs: UInt64 = 0
    private var lastPushedAutoStatus: String = ""
    private var lastVadLabel: String = ""
    private var asrRtfEma: Double = 0.25
    private var lastInterimFastLane: Bool = false
    private var interimTxTask: Task<Void, Never>?
    private var activeMode: InputMode = .systemAudio

    private static let maxInterimSamples = 35_200 // trailing 2.2 s @ 16 kHz (Cohere)
    private static let maxSvInterimSamples = 96_000 // trailing 6.0 s @ 16 kHz (SenseVoice)

    private struct PendingRefine {
        let finalText: String
        let translatedText: String?
        let latencyMs: Int64
        let rtf: Double
        let badge: String
        let inferenceMs: Int64
        let backendLabel: String?
        let isRemoval: Bool
    }

    private var committedLineIds: Set<String> = []
    private var pendingRefines: [String: PendingRefine] = [:]
    private var lastHardSplitCommittedText: String = ""
    private var nextSegmentHasOverlap: Bool = false

    private var pendingFinal: (samples: [Float], reason: String, readyNs: UInt64, hadOverlap: Bool)?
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
        guard hub.loadedEngine != nil || hub.senseVoiceEngine != nil else {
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
        committedLineIds.removeAll()
        pendingRefines.removeAll()
        lastHardSplitCommittedText = ""
        nextSegmentHasOverlap = false
        stickyTracker.reset()
        agreementStabilizer.reset()
        clauseTranslator.clear()
        lastConfiguredSource = hub.prefs.sourceLanguage
        stateLock.unlock()

        let vadConfig = hub.prefs.currentVadConfig()
        let initialChant = vadConfig.autoVadProfile == .chant
        let vad = hub.openSileroVadOrNil()
        let hubRef = hub
        let dualVad = DualVadBox(silero: vad, initialChant: initialChant) {
            hubRef.openFireRedVadOrNil()
        }
        activeDualVad = dualVad
        let fallback = EnergyVadDetector()
        energyFallback = fallback
        let vadName = dualVad.activeLabel(isChant: initialChant)
        lastVadLabel = vadName
        let segmenter = LiveSpeechSegmenter(config: vadConfig) { frame in
            dualVad.predict(frame: frame, fallback: fallback)
        }
        activeSegmenter = segmenter

        let initFastLane = shouldUseSenseVoiceFor(hub.prefs.sourceLanguage) && hub.senseVoiceEngine != nil
        stateLock.lock()
        lastInterimFastLane = initFastLane
        stateLock.unlock()
        if initFastLane {
            segmenter.dynamicInterimCooldownMs = 280
        }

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
        committedLineIds.removeAll()
        pendingRefines.removeAll()
        lastHardSplitCommittedText = ""
        nextSegmentHasOverlap = false
        lastConfigSyncNs = 0
        lastPushedAutoStatus = ""
        asrRtfEma = 0.25
        lastInterimFastLane = false
        stickyTracker.reset()
        agreementStabilizer.reset()
        clauseTranslator.clear()
        stateLock.unlock()

        micCapture.stop()
        broadcastRx.stop()
        activeDualVad?.close()
        activeDualVad = nil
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
            let cfg = hub.prefs.currentVadConfig()
            seg.config = cfg
            let isChant = cfg.autoVadProfile == .chant
            if let dual = activeDualVad {
                dual.setChantMode(isChant)
                let newLabel = dual.activeLabel(isChant: isChant)
                if newLabel != lastVadLabel {
                    lastVadLabel = newLabel
                    Task { @MainActor [weak self] in
                        self?.hub.liveState.vadBackendName = newLabel
                    }
                }
            }
            stateLock.lock()
            let rtf = asrRtfEma
            let fastLane = lastInterimFastLane
            stateLock.unlock()
            if fastLane {
                if rtf > 0.75 {
                    seg.dynamicInterimCooldownMs = -1
                } else if rtf > 0.45 {
                    seg.dynamicInterimCooldownMs = 1_100
                } else if rtf > 0.25 {
                    seg.dynamicInterimCooldownMs = 450
                } else {
                    seg.dynamicInterimCooldownMs = 280
                }
            } else {
                if rtf > 0.75 {
                    seg.dynamicInterimCooldownMs = -1
                } else if rtf > 0.45 {
                    seg.dynamicInterimCooldownMs = 1_600
                } else {
                    seg.dynamicInterimCooldownMs = 850
                }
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
                let hadOverlap = seg.lastSegmentHadOverlapCarryover
                stateLock.lock()
                pendingInterim = nil
                utteranceSeq &+= 1
                agreementStabilizer.reset()
                pendingFinal = (segSamples, reason, DispatchTime.now().uptimeNanoseconds, hadOverlap)
                stateLock.unlock()
                scheduleWorkerIfNeeded()
            }
        }

        if nowNs - lastUiPushNs >= 120_000_000 {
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
                    let rateText = String(format: "%.1fHz", tel.syllabicRateHz)
                    if tel.activeProfile == .chant {
                        let subZhTw = tel.chantSubModeSpoken ? "講道速切" : "聖歌長句"
                        let subEn = tel.chantSubModeSpoken ? "Spoken" : "Chant"
                        let subJa = tel.chantSubModeSpoken ? "説教高速" : "聖歌長文"
                        let subKo = tel.chantSubModeSpoken ? "강론 고속" : "성가 장문"
                        let subZhCn = tel.chantSubModeSpoken ? "讲道速切" : "圣歌长句"
                        autoStatus = iosPickText(
                            lang,
                            zhTW: "聖歌／禮儀 (\(subZhTw)) • FireRedVAD • 閾值 \(thText) • \(tel.effectiveHangoverMs)ms • DRC+HPF 120Hz",
                            en: "Chant / Liturgy (\(subEn)) • FireRedVAD • th \(thText) • \(tel.effectiveHangoverMs)ms • DRC+HPF 120Hz",
                            ja: "聖歌・典礼 (\(subJa)) • FireRedVAD • 閾値 \(thText) • \(tel.effectiveHangoverMs)ms • DRC+HPF",
                            ko: "성가/전례 (\(subKo)) • FireRedVAD • 임계 \(thText) • \(tel.effectiveHangoverMs)ms • DRC+HPF",
                            zhCN: "圣歌／礼仪 (\(subZhCn)) • FireRedVAD • 阈值 \(thText) • \(tel.effectiveHangoverMs)ms • DRC+HPF 120Hz"
                        )
                    } else {
                        autoStatus = iosPickText(
                            lang,
                            zhTW: "Auto-VAD v4.0 • \(regimeLabel) • \(paceLabel) \(rateText) • 閾值 \(thText) • \(tel.effectiveHangoverMs)ms",
                            en: "Auto-VAD v4.0 • \(regimeLabel) • \(paceLabel) \(rateText) • th \(thText) • \(tel.effectiveHangoverMs)ms",
                            ja: "Auto-VAD v4.0 • \(regimeLabel) • \(paceLabel) \(rateText) • 閾値 \(thText) • \(tel.effectiveHangoverMs)ms",
                            ko: "Auto-VAD v4.0 • \(regimeLabel) • \(paceLabel) \(rateText) • 임계 \(thText) • \(tel.effectiveHangoverMs)ms",
                            zhCN: "Auto-VAD v4.0 • \(regimeLabel) • \(paceLabel) \(rateText) • 阈值 \(thText) • \(tel.effectiveHangoverMs)ms"
                        )
                    }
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

    private func updateDynamicInterimCadence(_ rawRtf: Double, fastLane: Bool) {
        stateLock.lock()
        let clamped = min(5.0, max(0.05, rawRtf))
        asrRtfEma = min(5.0, max(0.05, 0.65 * asrRtfEma + 0.35 * clamped))
        lastInterimFastLane = fastLane
        stateLock.unlock()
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
                    self.processFinal(
                        finalItem.samples,
                        reason: finalItem.reason,
                        readyNs: finalItem.readyNs,
                        hadOverlap: finalItem.hadOverlap
                    )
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
        if !stickyEnabled || (configured == .auto && hub.prefs.autoVadProfile == .chant) {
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

    private func shouldUseSenseVoiceFor(_ configured: CohereLanguage) -> Bool {
        if hub.prefs.asrExecutionMode == .cohereOnly { return false }
        if hub.loadedEngine != nil {
            if hub.prefs.autoVadProfile == .chant { return false }
            if configured == .it || configured == .la { return false }
            stateLock.lock()
            let locked = stickyTracker.lockedLanguage
            stateLock.unlock()
            if configured == .auto, let locked, !SenseVoiceEngine.isSupportedLanguage(locked) {
                return false
            }
        }
        return hub.senseVoiceEngine != nil && SenseVoiceEngine.isSupportedLanguage(configured)
    }

    private func translateWithClauseCache(
        text: String,
        configured: CohereLanguage,
        targetLang: TargetLanguage,
        backend: IOSTranslatorBackend,
        convertZhTw: Bool,
        apiEndpoint: String = "",
        apiKey: String = "",
        apiModel: String = "gpt-4o-mini",
        isInterim: Bool,
        numThreads: Int,
        qwenVariant: IOSQwenModelVariant,
        qwenUseMetal: Bool,
        glossaryEntries: [GlossaryEntry] = [],
        glossaryHash: String = "",
        bypassClauseCache: Bool = false,
        onPartialTranslation: (@Sendable (String) -> Void)? = nil
    ) async throws -> TranslationOutput {
        let srcKey = configured.code
        let tgtKey = targetLang.code
        let backendTag = backend.rawValue
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let isChantMode = hub.prefs.autoVadProfile == .chant
        if bypassClauseCache {
            return try await hub.translationRouter.translate(
                IOSTranslationRouter.RouteRequest(
                    text: clean,
                    sourceLanguage: configured,
                    targetLanguage: targetLang,
                    backend: backend,
                    convertChineseToTraditional: convertZhTw,
                    apiEndpoint: apiEndpoint,
                    apiKey: apiKey,
                    apiModel: apiModel,
                    isInterim: isInterim,
                    numThreads: numThreads,
                    qwenVariant: qwenVariant,
                    qwenUseMetal: qwenUseMetal,
                    bypassCache: false,
                    glossaryEntries: glossaryEntries,
                    glossaryHash: glossaryHash,
                    chantMode: isChantMode,
                    onPartialTranslation: onPartialTranslation
                )
            )
        }
        let fullKey = clauseTranslator.makeClauseKey(src: srcKey, tgt: tgtKey, backend: backendTag, text: clean, glossaryHash: glossaryHash)
        if let hit = clauseTranslator.getClause(fullKey) {
            return TranslationOutput(
                translatedText: hit,
                detectedSourceLanguageCode: srcKey,
                usedBackendLabel: "快取重用",
                detectedConfidence: 0.9
            )
        }
        let clauses = IncrementalClauseTranslator.splitIntoClauses(clean)
        if clauses.count <= 1 {
            let out = try await hub.translationRouter.translate(
                IOSTranslationRouter.RouteRequest(
                    text: clean,
                    sourceLanguage: configured,
                    targetLanguage: targetLang,
                    backend: backend,
                    convertChineseToTraditional: convertZhTw,
                    apiEndpoint: apiEndpoint,
                    apiKey: apiKey,
                    apiModel: apiModel,
                    isInterim: isInterim,
                    numThreads: numThreads,
                    qwenVariant: qwenVariant,
                    qwenUseMetal: qwenUseMetal,
                    glossaryEntries: glossaryEntries,
                    glossaryHash: glossaryHash,
                    chantMode: isChantMode,
                    onPartialTranslation: onPartialTranslation
                )
            )
            if !out.translatedText.isEmpty && (!isInterim || clauseTranslator.isClauseBoundaryEnded(clean) || clean.count >= 6) {
                clauseTranslator.putClause(fullKey, value: out.translatedText)
            }
            return out
        }

        var parts: [String] = []
        var lastOut: TranslationOutput?
        var reused = 0
        for clause in clauses {
            let cKey = clauseTranslator.makeClauseKey(src: srcKey, tgt: tgtKey, backend: backendTag, text: clause, glossaryHash: glossaryHash)
            if let hit = clauseTranslator.getClause(cKey) {
                parts.append(hit)
                reused += 1
            } else {
                let out = try await hub.translationRouter.translate(
                    IOSTranslationRouter.RouteRequest(
                        text: clause,
                        sourceLanguage: configured,
                        targetLanguage: targetLang,
                        backend: backend,
                        convertChineseToTraditional: convertZhTw,
                        apiEndpoint: apiEndpoint,
                        apiKey: apiKey,
                        apiModel: apiModel,
                        isInterim: isInterim,
                        numThreads: numThreads,
                        qwenVariant: qwenVariant,
                        qwenUseMetal: qwenUseMetal,
                        glossaryEntries: glossaryEntries,
                        glossaryHash: glossaryHash,
                        chantMode: isChantMode,
                        onPartialTranslation: onPartialTranslation
                    )
                )
                lastOut = out
                if !out.translatedText.isEmpty {
                    parts.append(out.translatedText)
                    if !isInterim || clauseTranslator.isClauseBoundaryEnded(clause) {
                        clauseTranslator.putClause(cKey, value: out.translatedText)
                    }
                }
            }
        }
        let joined = clauseTranslator.joinClauses(parts, tgtCode: tgtKey)
        if !isInterim && !joined.isEmpty {
            clauseTranslator.putClause(fullKey, value: joined)
        }
        let baseLabel = lastOut?.usedBackendLabel ?? backendTag
        let badge = reused > 0 ? "\(baseLabel) • 重用\(reused)/\(clauses.count)句" : baseLabel
        return TranslationOutput(
            translatedText: joined,
            detectedSourceLanguageCode: lastOut?.detectedSourceLanguageCode ?? srcKey,
            usedBackendLabel: badge,
            detectedConfidence: lastOut?.detectedConfidence ?? 0.9
        )
    }

    private func processInterim(_ samples: [Float]) {
        let configured = hub.prefs.sourceLanguage
        let stickyEnabled = hub.prefs.enableStickyAutoLanguage
        let effective = resolveEffectiveSource(configured: configured, stickyEnabled: stickyEnabled)
        let mode = hub.prefs.transcriptMode
        let sanitizer = hub.prefs.enableTranscriptSanitizer
        let threads = hub.prefs.numThreads
        let targetLang = hub.prefs.targetLanguage
        let convertZhTw = hub.prefs.convertChineseToTraditional
        let convertPartialTw = convertZhTw || targetLang == .zhTW
        let useSv = shouldUseSenseVoiceFor(configured) && hub.senseVoiceEngine != nil
        let isChantMode = hub.prefs.autoVadProfile == .chant
        let maxCap = useSv ? Self.maxSvInterimSamples : Self.maxInterimSamples

        let clippedSamples: [Float]
        if samples.count > maxCap {
            clippedSamples = Array(samples.suffix(maxCap))
        } else {
            clippedSamples = samples
        }

        let glossaryEntries = hub.currentGlossaryEntries()
        let glossaryHash = hub.currentGlossaryHash()

        let rawInterimText: String
        let avgLogProb: Float
        let noSpeechProb: Float

        if useSv, let sv = hub.senseVoiceEngine {
            let svLang: CohereLanguage = (configured == .auto && stickyEnabled) ? effective : configured
            guard let svRes = try? sv.transcribe(audioSamples: clippedSamples, language: svLang) else { return }
            if configured == .auto && hub.loadedEngine != nil && svRes.avgLogProb < -0.68 { return }
            updateDynamicInterimCadence(svRes.rtf, fastLane: true)
            if !svRes.isSpeechEvent && svRes.text.count < 4 { return }
            let cleaned = sanitizer ? TranscriptSanitizer.clean(svRes.text) : svRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
            let aligned = GlossaryBiasing.applyAsrAlignment(text: cleaned, entries: glossaryEntries)
            let localized = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(aligned, sourceHint: configured))
                ? OpenCcBundleLoader.shared.toTraditional(aligned)
                : aligned
            stateLock.lock()
            rawInterimText = agreementStabilizer.observe(localized).displayText
            stateLock.unlock()
            avgLogProb = svRes.avgLogProb
            noSpeechProb = svRes.isSpeechEvent ? 0.05 : 0.85
        } else {
            guard let engine = hub.loadedEngine else { return }
            let cohereSamples = isChantMode ? ChantAudioPreprocessor.preprocessForChant(clippedSamples) : clippedSamples
            guard let res = try? engine.transcribe(
                audioSamples: cohereSamples,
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
                maxTokensCap: 24,
                chantMode: isChantMode
            ) else { return }
            updateDynamicInterimCadence(res.rtf, fastLane: false)
            let rawInterimDisplay = sanitizer ? TranscriptSanitizer.clean(res.text) : res.text.trimmingCharacters(in: .whitespacesAndNewlines)
            let aligned = GlossaryBiasing.applyAsrAlignment(text: rawInterimDisplay, entries: glossaryEntries)
            let localizedInterim = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(aligned, sourceHint: configured))
                ? OpenCcBundleLoader.shared.toTraditional(aligned)
                : aligned
            stateLock.lock()
            rawInterimText = agreementStabilizer.observe(localizedInterim).displayText
            stateLock.unlock()
            avgLogProb = res.avgLogProb
            noSpeechProb = res.noSpeechProb
        }

        stateLock.lock()
        let lockedForInterim = stickyTracker.lockedLanguage
        let mySeq = utteranceSeq
        stateLock.unlock()

        let display = TranscriptSanitizer.filterLiveTranscript(
            rawInterimText,
            avgLogProb: avgLogProb,
            noSpeechProb: noSpeechProb,
            speechConfidence: noSpeechProb > 0.3 ? 0.5 : 0.85,
            snrDb: activeSegmenter?.autoVadTelemetry().snrDb ?? 15,
            expectedSource: configured,
            lockedLanguage: lockedForInterim,
            chantMode: isChantMode
        )
        guard !display.isEmpty else { return }
        activeSegmenter?.updateSemanticHint(display)

        let backend = hub.prefs.translatorBackend
        let autoTx = hub.prefs.autoTranslate
        let canTranslate = autoTx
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
                historyLineCount: self.hub.prefs.overlayHistoryLines,
                autoTranslate: autoTx
            )

            self.stateLock.lock()
            let hasPendingFinal = self.pendingFinal != nil || self.stopFlag || self.isPaused
            self.stateLock.unlock()
            if canTranslate && !hasPendingFinal {
                // Non-canceling task: even if FinalSegment arrives, completed clauses stay warm in clauseTranslator
                self.interimTxTask = Task { @MainActor [weak self] in
                    guard let self, self.hub.liveState.isRunning else { return }
                    if let out = try? await self.translateWithClauseCache(
                        text: display,
                        configured: configured,
                        targetLang: targetLang,
                        backend: backend,
                        convertZhTw: convertZhTw,
                        isInterim: true,
                        numThreads: threads,
                        qwenVariant: qwenVariant,
                        qwenUseMetal: qwenUseMetal,
                        glossaryEntries: glossaryEntries,
                        glossaryHash: glossaryHash
                    ) {
                        guard self.hub.liveState.isRunning else { return }
                        self.stateLock.lock()
                        let seqMatches = !self.stopFlag && !self.isPaused && self.utteranceSeq == mySeq
                        self.stateLock.unlock()
                        guard seqMatches else { return }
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
                            historyLineCount: self.hub.prefs.overlayHistoryLines,
                            autoTranslate: autoTx
                        )
                    }
                }
            }
        }
    }

    private func stitchAndRecordOverlap(text: String, reason: String, hadOverlap: Bool) -> (stitched: String, prevForRefine: String) {
        stateLock.lock()
        let shouldStrip = nextSegmentHasOverlap && !lastHardSplitCommittedText.isEmpty
        let prevText = shouldStrip ? lastHardSplitCommittedText : ""
        stateLock.unlock()

        let stitched = shouldStrip
            ? BoundaryOverlapStitcher.deduplicateLeadingOverlap(previousText: prevText, nextText: text)
            : text

        stateLock.lock()
        if hadOverlap && !stitched.isEmpty {
            nextSegmentHasOverlap = true
            lastHardSplitCommittedText = stitched
        } else if reason != "hard_split" {
            nextSegmentHasOverlap = false
            lastHardSplitCommittedText = ""
        }
        stateLock.unlock()
        return (stitched, prevText)
    }

    private func processFinal(_ samples: [Float], reason: String, readyNs: UInt64, hadOverlap: Bool) {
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
        let asrMode = hub.prefs.asrExecutionMode
        let isChantMode = hub.prefs.autoVadProfile == .chant
        let glossaryEntries = hub.currentGlossaryEntries()
        let glossaryHash = hub.currentGlossaryHash()

        var svDraftForSteady: (text: String, isSpeech: Bool, avgLogProb: Float, detectedLang: String, svRes: SenseVoiceResult)? = nil

        // Fast Lane / Language-Aware Dual-Model SenseVoice pass
        if shouldUseSenseVoiceFor(configured), let sv = hub.senseVoiceEngine {
            let svLang: CohereLanguage = (configured == .auto && stickyEnabled) ? effective : configured
            if let svRes = try? sv.transcribe(audioSamples: samples, language: svLang),
               !(configured == .auto && hub.loadedEngine != nil && svRes.avgLogProb < -0.68) {
                updateDynamicInterimCadence(svRes.rtf, fastLane: true)
                let rawSv = sanitizer ? TranscriptSanitizer.clean(svRes.text) : svRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
                let alignedSv = GlossaryBiasing.applyAsrAlignment(text: rawSv, entries: glossaryEntries)
                let localizedSv = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(alignedSv, sourceHint: configured))
                    ? OpenCcBundleLoader.shared.toTraditional(alignedSv)
                    : alignedSv
                stateLock.lock()
                let lockedSv = stickyTracker.lockedLanguage
                stateLock.unlock()
                let displaySv = TranscriptSanitizer.filterLiveTranscript(
                    localizedSv,
                    avgLogProb: svRes.avgLogProb,
                    noSpeechProb: svRes.isSpeechEvent ? 0.05 : 0.85,
                    speechConfidence: segConf,
                    snrDb: segSnr,
                    expectedSource: configured,
                    lockedLanguage: lockedSv,
                    chantMode: isChantMode
                )

                if asrMode == .dualPreviewCohereFinal && !isChantMode {
                    let preferSv = DualModelReconciler.shouldPreferSenseVoiceFinal(
                        svResult: svRes,
                        configuredSource: configured,
                        effectiveSource: effective
                    )
                    if preferSv || hub.loadedEngine == nil {
                        if displaySv.isEmpty && !svRes.isSpeechEvent {
                            Task { @MainActor [weak self] in
                                self?.hub.liveState.interimOriginal = ""
                                self?.hub.liveState.interimTranslated = ""
                            }
                            return
                        }
                        if !displaySv.isEmpty {
                            let (stitchedSv, _) = stitchAndRecordOverlap(text: displaySv, reason: reason, hadOverlap: hadOverlap)
                            guard !stitchedSv.isEmpty else { return }
                            let badge = hub.loadedEngine != nil ? "穩準雙模型 • SV 中文優先" : "SenseVoice CPU"
                            let meta = ModelMetadataInfo(
                                layoutName: "SenseVoice-Small INT8",
                                encoderInputName: "x",
                                crossKOutputName: "",
                                crossVOutputName: "",
                                cacheShape: [],
                                maxSeqLen: 0,
                                vocabSize: 25055,
                                providerLabel: badge
                            )
                            let pseudoRes = TranscriptionResult(
                                text: stitchedSv,
                                audioDurationSec: svRes.audioDurationSec,
                                inferenceTimeMs: svRes.inferenceTimeMs,
                                rtf: svRes.rtf,
                                chunkCount: 1,
                                tokenCount: stitchedSv.count,
                                modelInfo: meta,
                                featureTimeMs: svRes.featureTimeMs,
                                encoderTimeMs: 0,
                                decoderTimeMs: 0,
                                firstTokenLatencyMs: svRes.inferenceTimeMs,
                                avgLogProb: svRes.avgLogProb,
                                noSpeechProb: svRes.isSpeechEvent ? 0.05 : 0.85
                            )
                            emitFinalizedSubtitle(
                                itemId: UUID().uuidString,
                                display: stitchedSv,
                                asrRes: pseudoRes,
                                reason: "\(reason) • \(badge)",
                                readyNs: readyNs,
                                queueWaitMs: queueWaitMs,
                                configured: configured,
                                stickyEnabled: stickyEnabled,
                                autoTranslate: autoTranslate,
                                targetLang: targetLang,
                                convertZhTw: convertZhTw,
                                backend: backend,
                                apiEndpoint: apiEndpoint,
                                apiKey: apiKey,
                                apiModel: apiModel,
                                threads: threads,
                                qwenVariant: qwenVariant,
                                qwenUseMetal: qwenUseMetal,
                                captureMode: captureMode,
                                glossaryEntries: glossaryEntries,
                                glossaryHash: glossaryHash,
                                bypassClauseCache: false
                            )
                            return
                        }
                    } else {
                        // Show SenseVoice preview while Cohere decodes final once (zero post-commit flicker)
                        if !displaySv.isEmpty {
                            Task { @MainActor [weak self] in
                                guard let self, self.hub.liveState.isRunning else { return }
                                self.hub.liveState.interimOriginal = displaySv
                            }
                        }
                        svDraftForSteady = (displaySv, svRes.isSpeechEvent, svRes.avgLogProb, svRes.detectedLanguageCode, svRes)
                    }
                } else {
                    if displaySv.isEmpty && !svRes.isSpeechEvent {
                        Task { @MainActor [weak self] in
                            self?.hub.liveState.interimOriginal = ""
                            self?.hub.liveState.interimTranslated = ""
                        }
                        return
                    }
                    if !displaySv.isEmpty {
                        let (stitchedSv, prevOverlapText) = stitchAndRecordOverlap(text: displaySv, reason: reason, hadOverlap: hadOverlap)
                        guard !stitchedSv.isEmpty else { return }
                        let itemId = UUID().uuidString
                        let isDualWithCohere = asrMode == .dualModel && hub.loadedEngine != nil
                        let meta = ModelMetadataInfo(
                            layoutName: "SenseVoice-Small INT8",
                            encoderInputName: "x",
                            crossKOutputName: "",
                            crossVOutputName: "",
                            cacheShape: [],
                            maxSeqLen: 0,
                            vocabSize: 25055,
                            providerLabel: isDualWithCohere ? "Dual • SV 先行" : "SenseVoice CPU"
                        )
                        let pseudoRes = TranscriptionResult(
                            text: stitchedSv,
                            audioDurationSec: svRes.audioDurationSec,
                            inferenceTimeMs: svRes.inferenceTimeMs,
                            rtf: svRes.rtf,
                            chunkCount: 1,
                            tokenCount: stitchedSv.count,
                            modelInfo: meta,
                            featureTimeMs: svRes.featureTimeMs,
                            encoderTimeMs: 0,
                            decoderTimeMs: 0,
                            firstTokenLatencyMs: svRes.inferenceTimeMs,
                            avgLogProb: svRes.avgLogProb,
                            noSpeechProb: svRes.isSpeechEvent ? 0.05 : 0.85
                        )
                        let emitReason = isDualWithCohere ? "\(reason) • SV" : reason
                        emitFinalizedSubtitle(
                            itemId: itemId,
                            display: stitchedSv,
                            asrRes: pseudoRes,
                            reason: emitReason,
                            readyNs: readyNs,
                            queueWaitMs: queueWaitMs,
                            configured: configured,
                            stickyEnabled: stickyEnabled,
                            autoTranslate: autoTranslate,
                            targetLang: targetLang,
                            convertZhTw: convertZhTw,
                            backend: backend,
                            apiEndpoint: apiEndpoint,
                            apiKey: apiKey,
                            apiModel: apiModel,
                            threads: threads,
                            qwenVariant: qwenVariant,
                            qwenUseMetal: qwenUseMetal,
                            captureMode: captureMode,
                            glossaryEntries: glossaryEntries,
                            glossaryHash: glossaryHash,
                            bypassClauseCache: false
                        )
                        if isDualWithCohere, let coEngine = hub.loadedEngine {
                            scheduleDualModelRefine(
                                itemId: itemId,
                                engine: coEngine,
                                samples: samples,
                                draftText: stitchedSv,
                                draftIsSpeech: svRes.isSpeechEvent,
                                draftAvgLogProb: svRes.avgLogProb,
                                draftDetectedLang: svRes.detectedLanguageCode,
                                configured: configured,
                                effective: effective,
                                transcriptMode: transcriptMode,
                                sanitizer: sanitizer,
                                convertPartialTw: convertPartialTw,
                                segConf: segConf,
                                segSnr: segSnr,
                                readyNs: readyNs,
                                autoTranslate: autoTranslate,
                                targetLang: targetLang,
                                convertZhTw: convertZhTw,
                                backend: backend,
                                apiEndpoint: apiEndpoint,
                                apiKey: apiKey,
                                apiModel: apiModel,
                                threads: threads,
                                qwenVariant: qwenVariant,
                                qwenUseMetal: qwenUseMetal,
                                captureMode: captureMode,
                                glossaryEntries: glossaryEntries,
                                glossaryHash: glossaryHash,
                                previousOverlapText: prevOverlapText
                            )
                        }
                        return
                    }
                }
            }
        }

        // Precision / Cohere-only / Steady Dual final pass
        guard let engine = hub.loadedEngine else { return }
        let finalSamples = isChantMode ? ChantAudioPreprocessor.preprocessForChant(samples) : samples
        var lastPartialNs: UInt64 = 0
        guard var asrRes = try? engine.transcribe(
            audioSamples: finalSamples,
            language: effective,
            mode: transcriptMode,
            onPartialText: { [weak self] partial in
                let now = DispatchTime.now().uptimeNanoseconds
                let trimmedRaw = partial.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmedRaw.isEmpty && now - lastPartialNs >= 150_000_000 {
                    lastPartialNs = now
                    let aligned = GlossaryBiasing.applyAsrAlignment(text: trimmedRaw, entries: glossaryEntries)
                    let localized = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(aligned, sourceHint: configured))
                        ? OpenCcBundleLoader.shared.toTraditional(aligned)
                        : aligned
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
            enableRepetitionGuard: true,
            chantMode: isChantMode
        ) else {
            if let draft = svDraftForSteady, !draft.text.isEmpty && draft.isSpeech {
                let (stitchedDraft, _) = stitchAndRecordOverlap(text: draft.text, reason: reason, hadOverlap: hadOverlap)
                guard !stitchedDraft.isEmpty else { return }
                let meta = ModelMetadataInfo(
                    layoutName: "SenseVoice-Small INT8",
                    encoderInputName: "x",
                    crossKOutputName: "",
                    crossVOutputName: "",
                    cacheShape: [],
                    maxSeqLen: 0,
                    vocabSize: 25055,
                    providerLabel: "SenseVoice 回退"
                )
                let fallbackRes = TranscriptionResult(
                    text: stitchedDraft,
                    audioDurationSec: draft.svRes.audioDurationSec,
                    inferenceTimeMs: draft.svRes.inferenceTimeMs,
                    rtf: draft.svRes.rtf,
                    chunkCount: 1,
                    tokenCount: stitchedDraft.count,
                    modelInfo: meta,
                    featureTimeMs: draft.svRes.featureTimeMs,
                    encoderTimeMs: 0,
                    decoderTimeMs: 0,
                    firstTokenLatencyMs: draft.svRes.inferenceTimeMs,
                    avgLogProb: draft.avgLogProb,
                    noSpeechProb: 0.05
                )
                emitFinalizedSubtitle(
                    itemId: UUID().uuidString,
                    display: stitchedDraft,
                    asrRes: fallbackRes,
                    reason: "\(reason) • SV 回退",
                    readyNs: readyNs,
                    queueWaitMs: queueWaitMs,
                    configured: configured,
                    stickyEnabled: stickyEnabled,
                    autoTranslate: autoTranslate,
                    targetLang: targetLang,
                    convertZhTw: convertZhTw,
                    backend: backend,
                    apiEndpoint: apiEndpoint,
                    apiKey: apiKey,
                    apiModel: apiModel,
                    threads: threads,
                    qwenVariant: qwenVariant,
                    qwenUseMetal: qwenUseMetal,
                    captureMode: captureMode,
                    glossaryEntries: glossaryEntries,
                    glossaryHash: glossaryHash,
                    bypassClauseCache: false
                )
            }
            return
        }

        // Single pitch-preserving 1.35x WSOLA retry when Cohere returns blank on slow sustained chants
        var rawFinal = sanitizer ? TranscriptSanitizer.clean(asrRes.text) : asrRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if isChantMode && rawFinal.isEmpty && finalSamples.count >= 16_000 {
            let compressed = ChantAudioPreprocessor.timeCompressWsola(finalSamples, rate: 1.35)
            if let retryRes = try? engine.transcribe(
                audioSamples: compressed,
                language: effective,
                mode: transcriptMode,
                isCancelled: { [weak self] in
                    guard let self else { return true }
                    self.stateLock.lock()
                    let cancel = self.stopFlag
                    self.stateLock.unlock()
                    return cancel
                },
                enableRepetitionGuard: true,
                chantMode: true
            ) {
                let retryClean = sanitizer ? TranscriptSanitizer.clean(retryRes.text) : retryRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
                if !retryClean.isEmpty {
                    asrRes = retryRes
                    rawFinal = retryClean
                }
            }
        }

        updateDynamicInterimCadence(asrRes.rtf, fastLane: false)
        stateLock.lock()
        if stickyEnabled && configured == .auto && !isChantMode {
            let unlocked = stickyTracker.onLowConfidenceResult(avgLogProb: asrRes.avgLogProb)
            if unlocked {
                Task { @MainActor [weak self] in
                    self?.hub.liveState.stickyAutoLangCode = ""
                }
            }
        }
        let lockedLang = stickyTracker.lockedLanguage
        stateLock.unlock()

        let alignedLit = LiturgicalChantAligner.align(rawFinal, chantMode: isChantMode || configured == .la)
        let alignedFinal = alignedLit?.canonicalLatin ?? GlossaryBiasing.applyAsrAlignment(text: rawFinal, entries: glossaryEntries)
        let effectiveConfiguredForTx: CohereLanguage = alignedLit.map { $0.detectedLang == "it" ? .it : .la } ?? configured
        let localizedFinal = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(alignedFinal, sourceHint: effectiveConfiguredForTx))
            ? OpenCcBundleLoader.shared.toTraditional(alignedFinal)
            : alignedFinal
        let coDisplay = TranscriptSanitizer.filterLiveTranscript(
            localizedFinal,
            avgLogProb: asrRes.avgLogProb,
            noSpeechProb: asrRes.noSpeechProb,
            speechConfidence: segConf,
            snrDb: segSnr,
            expectedSource: effectiveConfiguredForTx,
            lockedLanguage: lockedLang,
            chantMode: isChantMode
        )

        let rawFinalDisplay: String
        let finalReason: String
        let bypassClause: Bool
        if let draft = svDraftForSteady {
            let outcome = DualModelReconciler.reconcile(
                draftText: draft.text,
                draftIsSpeech: draft.isSpeech,
                cohereText: coDisplay,
                cohereAvgLogProb: asrRes.avgLogProb,
                cohereNoSpeechProb: asrRes.noSpeechProb,
                draftAvgLogProb: draft.avgLogProb,
                draftDetectedLang: draft.detectedLang,
                configuredSource: configured
            )
            rawFinalDisplay = outcome.finalText
            finalReason = "\(reason) • \(outcome.sourceBadge)"
            bypassClause = (outcome.finalText == coDisplay && !coDisplay.isEmpty)
        } else {
            rawFinalDisplay = coDisplay
            finalReason = reason
            bypassClause = false
        }

        let (finalDisplay, _) = stitchAndRecordOverlap(text: rawFinalDisplay, reason: reason, hadOverlap: hadOverlap)
        if finalDisplay.isEmpty {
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

        emitFinalizedSubtitle(
            itemId: UUID().uuidString,
            display: finalDisplay,
            asrRes: asrRes,
            reason: finalReason,
            readyNs: readyNs,
            queueWaitMs: queueWaitMs,
            configured: effectiveConfiguredForTx,
            stickyEnabled: stickyEnabled,
            autoTranslate: autoTranslate,
            targetLang: targetLang,
            convertZhTw: convertZhTw,
            backend: backend,
            apiEndpoint: apiEndpoint,
            apiKey: apiKey,
            apiModel: apiModel,
            threads: threads,
            qwenVariant: qwenVariant,
            qwenUseMetal: qwenUseMetal,
            captureMode: captureMode,
            glossaryEntries: glossaryEntries,
            glossaryHash: glossaryHash,
            bypassClauseCache: bypassClause
        )
    }

    private func emitFinalizedSubtitle(
        itemId: String,
        display: String,
        asrRes: TranscriptionResult,
        reason: String,
        readyNs: UInt64,
        queueWaitMs: Int64,
        configured: CohereLanguage,
        stickyEnabled: Bool,
        autoTranslate: Bool,
        targetLang: TargetLanguage,
        convertZhTw: Bool,
        backend: IOSTranslatorBackend,
        apiEndpoint: String,
        apiKey: String,
        apiModel: String,
        threads: Int,
        qwenVariant: IOSQwenModelVariant,
        qwenUseMetal: Bool,
        captureMode: InputMode,
        glossaryEntries: [GlossaryEntry] = [],
        glossaryHash: String = "",
        bypassClauseCache: Bool = false
    ) {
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
                    let out = try await self.translateWithClauseCache(
                        text: display,
                        configured: configured,
                        targetLang: targetLang,
                        backend: backend,
                        convertZhTw: convertZhTw,
                        apiEndpoint: apiEndpoint,
                        apiKey: apiKey,
                        apiModel: apiModel,
                        isInterim: false,
                        numThreads: threads,
                        qwenVariant: qwenVariant,
                        qwenUseMetal: qwenUseMetal,
                        glossaryEntries: glossaryEntries,
                        glossaryHash: glossaryHash,
                        bypassClauseCache: bypassClauseCache,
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
                                    historyLineCount: self.hub.prefs.overlayHistoryLines,
                                    autoTranslate: autoTranslate
                                )
                            }
                        }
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

            let isPrecisionFinal = !reason.contains("• SV") || reason.contains("SV 中文優先")
            let isChantProfile = self.hub.prefs.autoVadProfile == .chant
            var lockedCode = ""
            if stickyEnabled && isPrecisionFinal && !isChantProfile {
                self.stateLock.lock()
                lockedCode = self.stickyTracker.observe(
                    configured: configured,
                    detectedCode: detectedCode,
                    confidence: detectedConf,
                    textLength: display.count
                )?.code ?? ""
                self.stateLock.unlock()
            } else if stickyEnabled && configured == .auto && !isChantProfile {
                self.stateLock.lock()
                lockedCode = self.stickyTracker.lockedLanguage?.code ?? ""
                self.stateLock.unlock()
            }

            let totalMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - readyNs) / 1_000_000))
            let sourceLabel = captureMode == .systemAudio ? "跨 App 螢幕廣播（\(reason)）" : "麥克風即時字幕（\(reason)）"

            let line = LiveSubtitleLine(
                id: itemId,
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
            self.hub.liveState.stickyAutoLangCode = (stickyEnabled && configured == .auto && !isChantProfile) ? lockedCode : ""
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
                historyLineCount: self.hub.prefs.overlayHistoryLines,
                autoTranslate: autoTranslate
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
                id: itemId,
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

            self.stateLock.lock()
            self.committedLineIds.insert(itemId)
            let pending = self.pendingRefines.removeValue(forKey: itemId)
            self.stateLock.unlock()

            if let pending = pending {
                self.applyRefineOnMain(itemId: itemId, refine: pending, captureMode: captureMode, autoTranslate: autoTranslate)
            }
        }
    }

    @MainActor
    private func applyRefineOnMain(itemId: String, refine: PendingRefine, captureMode: InputMode, autoTranslate: Bool) {
        if refine.isRemoval {
            hub.removeLiveLine(id: itemId)
            hub.deleteHistoryItem(id: itemId)
            let top = hub.liveState.recentLines.first
            let prev = Array(hub.liveState.recentLines.dropFirst().prefix(2).map { $0.translatedText.isEmpty ? $0.originalText : $0.translatedText })
            hub.pipManager.updateSubtitle(
                original: top?.originalText ?? "",
                translated: top?.translatedText ?? "",
                status: "\(captureMode.shortLabelZh) • \(refine.badge)",
                showOriginal: hub.prefs.pipShowOriginal,
                fontSize: hub.prefs.pipFontSize,
                aspectPreset: hub.prefs.pipAspectPreset,
                previousLines: prev,
                historyLineCount: hub.prefs.overlayHistoryLines,
                autoTranslate: autoTranslate
            )
            return
        }
        hub.updateLiveLine(
            id: itemId,
            originalText: refine.finalText,
            translatedText: refine.translatedText,
            latencyMs: refine.latencyMs,
            rtf: refine.rtf,
            reason: refine.badge
        )
        hub.updateHistoryItem(
            id: itemId,
            transcriptText: refine.finalText,
            translatedText: refine.translatedText,
            inferenceTimeMs: refine.inferenceMs,
            rtf: refine.rtf,
            backendLabel: refine.backendLabel,
            totalLatencyMs: refine.latencyMs
        )
        if hub.liveState.recentLines.first?.id == itemId {
            let prevLines = Array(hub.liveState.recentLines.dropFirst().prefix(2).map { $0.translatedText.isEmpty ? $0.originalText : $0.translatedText })
            hub.pipManager.updateSubtitle(
                original: refine.finalText,
                translated: refine.translatedText ?? hub.liveState.latestTranslated,
                status: "\(captureMode.shortLabelZh) • \(refine.badge)",
                showOriginal: hub.prefs.pipShowOriginal,
                fontSize: hub.prefs.pipFontSize,
                aspectPreset: hub.prefs.pipAspectPreset,
                previousLines: prevLines,
                historyLineCount: hub.prefs.overlayHistoryLines,
                autoTranslate: autoTranslate
            )
        }
    }

    private func scheduleDualModelRefine(
        itemId: String,
        engine: CohereTranscribeEngine,
        samples: [Float],
        draftText: String,
        draftIsSpeech: Bool,
        draftAvgLogProb: Float,
        draftDetectedLang: String,
        configured: CohereLanguage,
        effective: CohereLanguage,
        transcriptMode: TranscriptMode,
        sanitizer: Bool,
        convertPartialTw: Bool,
        segConf: Float,
        segSnr: Float,
        readyNs: UInt64,
        autoTranslate: Bool,
        targetLang: TargetLanguage,
        convertZhTw: Bool,
        backend: IOSTranslatorBackend,
        apiEndpoint: String,
        apiKey: String,
        apiModel: String,
        threads: Int,
        qwenVariant: IOSQwenModelVariant,
        qwenUseMetal: Bool,
        captureMode: InputMode,
        glossaryEntries: [GlossaryEntry],
        glossaryHash: String,
        previousOverlapText: String = ""
    ) {
        refineQueue.async { [weak self] in
            guard let self else { return }
            self.stateLock.lock()
            let stopped = self.stopFlag
            self.stateLock.unlock()
            guard !stopped else { return }

            guard let coRes = try? engine.transcribe(
                audioSamples: samples,
                language: effective,
                mode: transcriptMode,
                isCancelled: { [weak self] in
                    guard let self else { return true }
                    self.stateLock.lock()
                    let c = self.stopFlag
                    self.stateLock.unlock()
                    return c
                },
                enableRepetitionGuard: true
            ) else { return }

            let rawRefined = sanitizer ? TranscriptSanitizer.clean(coRes.text) : coRes.text.trimmingCharacters(in: .whitespacesAndNewlines)
            let alignedRefined = GlossaryBiasing.applyAsrAlignment(text: rawRefined, entries: glossaryEntries)
            let localizedRefined = (convertPartialTw && ScriptLanguageResolver.isPureChineseCandidate(alignedRefined, sourceHint: configured))
                ? OpenCcBundleLoader.shared.toTraditional(alignedRefined)
                : alignedRefined
            self.stateLock.lock()
            let locked = self.stickyTracker.lockedLanguage
            self.stateLock.unlock()
            let filteredRefined = TranscriptSanitizer.filterLiveTranscript(
                localizedRefined,
                avgLogProb: coRes.avgLogProb,
                noSpeechProb: coRes.noSpeechProb,
                speechConfidence: segConf,
                snrDb: segSnr,
                expectedSource: configured,
                lockedLanguage: locked
            )
            let dedupedRefined = previousOverlapText.isEmpty
                ? filteredRefined
                : BoundaryOverlapStitcher.deduplicateLeadingOverlap(previousText: previousOverlapText, nextText: filteredRefined)
            let outcome = DualModelReconciler.reconcile(
                draftText: draftText,
                draftIsSpeech: draftIsSpeech,
                cohereText: dedupedRefined,
                cohereAvgLogProb: coRes.avgLogProb,
                cohereNoSpeechProb: coRes.noSpeechProb,
                draftAvgLogProb: draftAvgLogProb,
                draftDetectedLang: draftDetectedLang,
                configuredSource: configured
            )
            guard outcome.shouldUpdateDisplay else { return }

            if outcome.finalText.isEmpty {
                let removal = PendingRefine(
                    finalText: "",
                    translatedText: nil,
                    latencyMs: max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - readyNs) / 1_000_000)),
                    rtf: coRes.rtf,
                    badge: outcome.sourceBadge,
                    inferenceMs: coRes.inferenceTimeMs,
                    backendLabel: outcome.sourceBadge,
                    isRemoval: true
                )
                Task { @MainActor [weak self] in
                    guard let self, self.hub.liveState.isRunning else { return }
                    self.stateLock.lock()
                    let isCommitted = self.committedLineIds.contains(itemId)
                    if !isCommitted {
                        self.pendingRefines[itemId] = removal
                    }
                    self.stateLock.unlock()
                    if isCommitted {
                        self.applyRefineOnMain(itemId: itemId, refine: removal, captureMode: captureMode, autoTranslate: autoTranslate)
                    }
                }
                return
            }

            Task { @MainActor [weak self] in
                guard let self, self.hub.liveState.isRunning else { return }
                var refinedTx: String?
                var refinedLabel: String?
                var refinedDetectedCode: String?
                var refinedDetectedConf: Float = 0.0
                if outcome.shouldRetranslate && autoTranslate {
                    if let txOut = try? await self.translateWithClauseCache(
                        text: outcome.finalText,
                        configured: configured,
                        targetLang: targetLang,
                        backend: backend,
                        convertZhTw: convertZhTw,
                        apiEndpoint: apiEndpoint,
                        apiKey: apiKey,
                        apiModel: apiModel,
                        isInterim: false,
                        numThreads: threads,
                        qwenVariant: qwenVariant,
                        qwenUseMetal: qwenUseMetal,
                        glossaryEntries: glossaryEntries,
                        glossaryHash: glossaryHash,
                        bypassClauseCache: true
                    ), !txOut.translatedText.isEmpty {
                        refinedTx = txOut.translatedText
                        refinedLabel = "\(txOut.usedBackendLabel) • \(outcome.sourceBadge)"
                        refinedDetectedCode = txOut.detectedSourceLanguageCode
                        refinedDetectedConf = txOut.detectedConfidence
                    }
                }
                if self.hub.prefs.enableStickyAutoLanguage &&
                    configured == .auto &&
                    self.hub.prefs.autoVadProfile != .chant {
                    let detCode: String
                    let detConf: Float
                    if let rc = refinedDetectedCode, !rc.isEmpty {
                        detCode = rc
                        detConf = refinedDetectedConf
                    } else if let byScript = ScriptLanguageResolver.detectByScript(outcome.finalText) {
                        detCode = byScript.code
                        detConf = byScript.confidence
                    } else if ScriptLanguageResolver.isPureChineseCandidate(outcome.finalText, sourceHint: .auto) {
                        detCode = "zh"
                        detConf = 0.85
                    } else if ScriptLanguageResolver.looksLikeLatin(outcome.finalText) {
                        detCode = "la"
                        detConf = 0.80
                    } else {
                        let resolved = ScriptLanguageResolver.resolve(text: outcome.finalText, hint: .auto, candidates: [])
                        detCode = resolved.code
                        detConf = resolved.confidence
                    }
                    self.stateLock.lock()
                    let lockedCode = self.stickyTracker.observe(
                        configured: configured,
                        detectedCode: detCode,
                        confidence: detConf,
                        textLength: outcome.finalText.count
                    )?.code ?? ""
                    self.stateLock.unlock()
                    self.hub.liveState.stickyAutoLangCode = lockedCode
                }
                let refinedMs = max(Int64(1), Int64((DispatchTime.now().uptimeNanoseconds - readyNs) / 1_000_000))
                let refine = PendingRefine(
                    finalText: outcome.finalText,
                    translatedText: refinedTx,
                    latencyMs: refinedMs,
                    rtf: coRes.rtf,
                    badge: outcome.sourceBadge,
                    inferenceMs: coRes.inferenceTimeMs,
                    backendLabel: refinedLabel,
                    isRemoval: false
                )
                self.stateLock.lock()
                let isCommitted = self.committedLineIds.contains(itemId)
                if !isCommitted {
                    self.pendingRefines[itemId] = refine
                }
                self.stateLock.unlock()
                if isCommitted {
                    self.applyRefineOnMain(itemId: itemId, refine: refine, captureMode: captureMode, autoTranslate: autoTranslate)
                }
            }
        }
    }
}
