import Foundation

public struct VadConfig: Equatable, Sendable {
    public var startThreshold: Float
    public var endThreshold: Float
    public var minSpeechStartFrames: Int
    public var hangoverSilenceMs: Int
    public var minSpeechMs: Int
    public var softSplitMs: Int
    public var hardSplitMs: Int
    public var preRollMs: Int
    public var interimIntervalMs: Int
    public var minInterimMs: Int
    public var enableInterim: Bool
    public var enableStrictVadFilter: Bool
    public var autoVadEnabled: Bool

    public init(
        startThreshold: Float = 0.45,
        endThreshold: Float = 0.28,
        minSpeechStartFrames: Int = 2,
        hangoverSilenceMs: Int = 300,
        minSpeechMs: Int = 260,
        softSplitMs: Int = 2_200,
        hardSplitMs: Int = 3_800,
        preRollMs: Int = 192,
        interimIntervalMs: Int = 1_000,
        minInterimMs: Int = 800,
        enableInterim: Bool = true,
        enableStrictVadFilter: Bool = false,
        autoVadEnabled: Bool = false
    ) {
        self.startThreshold = startThreshold
        self.endThreshold = endThreshold
        self.minSpeechStartFrames = minSpeechStartFrames
        self.hangoverSilenceMs = hangoverSilenceMs
        self.minSpeechMs = minSpeechMs
        self.softSplitMs = softSplitMs
        self.hardSplitMs = hardSplitMs
        self.preRollMs = preRollMs
        self.interimIntervalMs = interimIntervalMs
        self.minInterimMs = minInterimMs
        self.enableInterim = enableInterim
        self.enableStrictVadFilter = enableStrictVadFilter
        self.autoVadEnabled = autoVadEnabled
    }
}

public enum AutoVadNoiseLevel: String, Equatable, Sendable {
    case quiet
    case moderate
    case bgmNoisy
}

public enum AutoVadPace: String, Equatable, Sendable {
    case fast
    case normal
    case deliberate
}

public struct AutoVadTelemetry: Equatable, Sendable {
    public let enabled: Bool
    public let effectiveStartThreshold: Float
    public let effectiveEndThreshold: Float
    public let effectiveHangoverMs: Int
    public let effectiveSoftSplitMs: Int
    public let effectiveHardSplitMs: Int
    public let ambientProbEma: Float
    public let ambientRmsEma: Float
    public let noiseLevel: AutoVadNoiseLevel
    public let speechPace: AutoVadPace
    public let regime: AutoVadRegime
    public let snrDb: Float

    public init(
        enabled: Bool,
        effectiveStartThreshold: Float,
        effectiveEndThreshold: Float,
        effectiveHangoverMs: Int,
        effectiveSoftSplitMs: Int,
        effectiveHardSplitMs: Int,
        ambientProbEma: Float,
        ambientRmsEma: Float,
        noiseLevel: AutoVadNoiseLevel,
        speechPace: AutoVadPace,
        regime: AutoVadRegime = .studioClean,
        snrDb: Float = 0
    ) {
        self.enabled = enabled
        self.effectiveStartThreshold = effectiveStartThreshold
        self.effectiveEndThreshold = effectiveEndThreshold
        self.effectiveHangoverMs = effectiveHangoverMs
        self.effectiveSoftSplitMs = effectiveSoftSplitMs
        self.effectiveHardSplitMs = effectiveHardSplitMs
        self.ambientProbEma = ambientProbEma
        self.ambientRmsEma = ambientRmsEma
        self.noiseLevel = noiseLevel
        self.speechPace = speechPace
        self.regime = regime
        self.snrDb = snrDb
    }
}

public enum SegmenterEvent: Equatable, Sendable {
    case interimSnapshot(samples: [Float], speechProb: Float)
    case finalSegment(samples: [Float], reason: String)
}

/// Low-latency streaming speech segmenter built for 512-sample (32 ms @ 16 kHz) VAD frames.
/// Mirrors `LiveSpeechSegmenter.kt` with Auto-VAD v3 acoustic fusion and pre-ASR gating.
public final class LiveSpeechSegmenter {
    public let sampleRate: Int
    public let frameSamples: Int
    public var config: VadConfig
    private let speechProbProvider: ([Float]) -> Float
    private let acousticAnalyzer: AcousticSpeechAnalyzer

    private var pending: [Float]
    private var pendingLen = 0
    private var frameScratch: [Float]

    private struct PreRollFrame {
        let samples: [Float]
        let prob: Float
        let rms: Float
        let flatness: Float
        let tonal: Float
        let snr: Float
        let speechBand: Float
        let validSpec: Bool
    }

    private var preRollFrames: [PreRollFrame] = []
    private var speechFrames: [[Float]] = []
    private var speechFrameProbs: [Float] = []
    private var speechFrameRms: [Float] = []
    private var speechFrameFlatness: [Float] = []
    private var speechFrameTonal: [Float] = []
    private var speechFrameSnr: [Float] = []
    private var speechFrameSpeechBand: [Float] = []
    private var speechFrameValidSpec: [Bool] = []

    private var inSpeech = false
    private var consecutiveStartFrames = 0
    private var trailingSilenceFrames = 0
    private var framesSinceLastInterim = 0

    // Adaptive Auto-VAD v3.6 online state
    private var ambientProbEma: Float = 0.05
    private var ambientRmsEma: Float = 0.004
    private var activeSpeechRmsEma: Float = 0.05
    private var utteranceDurationEmaMs: Float = 2_400
    private var interPauseEmaMs: Float = 550
    private var recentHardSplitRatio: Float = 0
    private var framesSinceLastEmission = 0
    private var microDipFrames = 0
    private var lastSnrDb: Float = 0

    private let cooldownLock = NSLock()
    private var _dynamicInterimCooldownMs: Int = 0
    /// Optional controller-driven interim cooldown override based on live ASR RTF.
    /// `> 0`: minimum interval in ms; `< 0`: suppress interim snapshots; `0`: default.
    public var dynamicInterimCooldownMs: Int {
        get {
            cooldownLock.lock()
            defer { cooldownLock.unlock() }
            return _dynamicInterimCooldownMs
        }
        set {
            cooldownLock.lock()
            _dynamicInterimCooldownMs = newValue
            cooldownLock.unlock()
        }
    }

    public private(set) var lastSpeechProb: Float = 0
    public private(set) var lastEmittedSpeechConfidence: Float = 1.0
    public private(set) var lastEmittedSnrDb: Float = 15.0
    public var isSpeaking: Bool { inSpeech }

    public init(
        sampleRate: Int = 16_000,
        frameSamples: Int = SileroVadEngine.frameSamples,
        config: VadConfig = VadConfig(),
        speechProbProvider: @escaping ([Float]) -> Float
    ) {
        self.sampleRate = sampleRate
        self.frameSamples = frameSamples
        self.config = config
        self.speechProbProvider = speechProbProvider
        self.acousticAnalyzer = AcousticSpeechAnalyzer(sampleRate: sampleRate, frameSamples: frameSamples)
        self.pending = Array(repeating: 0, count: frameSamples * 2)
        self.frameScratch = Array(repeating: 0, count: frameSamples)
    }

    public func autoVadTelemetry() -> AutoVadTelemetry {
        let cfg = config
        let noise: AutoVadNoiseLevel
        if ambientProbEma < 0.09 {
            noise = .quiet
        } else if ambientProbEma < 0.18 {
            noise = .moderate
        } else {
            noise = .bgmNoisy
        }
        let pace = resolveSpeechPace()
        let regime = acousticAnalyzer.classifyRegime(ambientProbEma: ambientProbEma, ambientRmsEma: ambientRmsEma)
        if !cfg.autoVadEnabled {
            return AutoVadTelemetry(
                enabled: false,
                effectiveStartThreshold: cfg.startThreshold,
                effectiveEndThreshold: cfg.endThreshold,
                effectiveHangoverMs: cfg.hangoverSilenceMs,
                effectiveSoftSplitMs: cfg.softSplitMs,
                effectiveHardSplitMs: cfg.hardSplitMs,
                ambientProbEma: ambientProbEma,
                ambientRmsEma: ambientRmsEma,
                noiseLevel: noise,
                speechPace: pace,
                regime: regime,
                snrDb: lastSnrDb
            )
        }
        let effStart = resolveAutoStartThreshold(regime)
        let effEnd = resolveAutoEndThreshold(effStart)
        let timings = resolveAutoTimings(pace, regime: regime)
        return AutoVadTelemetry(
            enabled: true,
            effectiveStartThreshold: effStart,
            effectiveEndThreshold: effEnd,
            effectiveHangoverMs: timings.0,
            effectiveSoftSplitMs: timings.1,
            effectiveHardSplitMs: timings.2,
            ambientProbEma: ambientProbEma,
            ambientRmsEma: ambientRmsEma,
            noiseLevel: noise,
            speechPace: pace,
            regime: regime,
            snrDb: lastSnrDb
        )
    }

    private func resolveAutoStartThreshold(_ regime: AutoVadRegime) -> Float {
        let regimeOffset: Float = (acousticAnalyzer.hasRealAcousticStats && (regime == .bgmMusic || regime == .reverbCrowd)) ? 0.05 : 0.0
        return min(0.75, max(0.40, 0.42 + ambientProbEma * 0.95 + regimeOffset))
    }

    private func resolveAutoEndThreshold(_ effectiveStart: Float) -> Float {
        min(0.48, max(0.24, effectiveStart * 0.64))
    }

    private func resolveSpeechPace() -> AutoVadPace {
        if utteranceDurationEmaMs > 3_000 || recentHardSplitRatio > 0.35 || interPauseEmaMs < 350 {
            return .fast
        }
        if utteranceDurationEmaMs < 1_500 && interPauseEmaMs > 700 {
            return .deliberate
        }
        return .normal
    }

    private func resolveAutoTimings(_ pace: AutoVadPace, regime: AutoVadRegime) -> (Int, Int, Int) {
        let baseHangover: Int
        let soft: Int
        let hard: Int
        switch pace {
        case .fast: (baseHangover, soft, hard) = (200, 1_350, 2_600)
        case .deliberate: (baseHangover, soft, hard) = (400, 2_200, 4_100)
        case .normal: (baseHangover, soft, hard) = (240, 1_600, 3_100)
        }
        if acousticAnalyzer.hasRealAcousticStats && regime == .reverbCrowd {
            switch pace {
            case .deliberate: return (baseHangover + 60, soft, hard)
            case .normal: return (baseHangover + 40, soft, hard)
            case .fast: return (baseHangover, soft, hard)
            }
        }
        return (baseHangover, soft, hard)
    }

    private func recordEmittedSegment(segmentFrames: Int, frameMs: Double, isHardSplit: Bool) {
        let segMs = Float(Double(segmentFrames) * frameMs)
        utteranceDurationEmaMs = min(8_000, max(400, 0.78 * utteranceDurationEmaMs + 0.22 * segMs))
        if isHardSplit {
            recentHardSplitRatio = min(1.0, recentHardSplitRatio + 0.35)
        } else {
            recentHardSplitRatio = max(0.0, recentHardSplitRatio * 0.72)
        }
    }

    private func evaluateSegmentQuality(
        endExclusive: Int,
        effectiveEnd: Float,
        minSpeechFrames: Int,
        useStrictFilter: Bool
    ) -> (accepted: Bool, confidence: Float, snrDb: Float) {
        if endExclusive < minSpeechFrames { return (false, 0, -40) }
        var active = 0
        var activeProbSum: Float = 0
        var peakFusedProb: Float = 0
        var validSpecFrames = 0
        var flatnessSum: Float = 0
        var tonalSum: Float = 0
        var speechBandSum: Float = 0
        var maxSnr: Float = -40

        for i in 0..<endExclusive {
            let p = speechFrameProbs[i]
            if p > peakFusedProb { peakFusedProb = p }
            if p >= effectiveEnd {
                active += 1
                activeProbSum += p
                if speechFrameValidSpec[i] {
                    validSpecFrames += 1
                    flatnessSum += speechFrameFlatness[i]
                    tonalSum += speechFrameTonal[i]
                    speechBandSum += speechFrameSpeechBand[i]
                    let s = speechFrameSnr[i]
                    if s > maxSnr { maxSnr = s }
                }
            }
        }

        let meanActiveProb = active > 0 ? activeProbSum / Float(active) : peakFusedProb
        let effSnr: Float = validSpecFrames > 0 ? maxSnr : 15.0

        guard useStrictFilter else { return (true, meanActiveProb, effSnr) }
        let minActive = max(3, minSpeechFrames / 2)
        if active < minActive { return (false, meanActiveProb, effSnr) }

        let meanFlatness: Float = validSpecFrames > 0 ? flatnessSum / Float(validSpecFrames) : 0
        let meanTonal: Float = validSpecFrames > 0 ? tonalSum / Float(validSpecFrames) : 0
        let meanSpeechBand: Float = validSpecFrames > 0 ? speechBandSum / Float(validSpecFrames) : 1.0
        let gatePassed = AcousticSpeechAnalyzer.validateSpeechSegment(
            validSpecFrames: validSpecFrames,
            meanFlatness: meanFlatness,
            meanTonal: meanTonal,
            maxSnrDb: effSnr,
            peakFusedProb: peakFusedProb,
            meanActiveFusedProb: meanActiveProb,
            meanSpeechBand: meanSpeechBand
        )
        return (gatePassed, meanActiveProb, effSnr)
    }

    public func reset() {
        pendingLen = 0
        preRollFrames.removeAll(keepingCapacity: true)
        clearSpeechBuffers()
        acousticAnalyzer.reset()
        inSpeech = false
        consecutiveStartFrames = 0
        trailingSilenceFrames = 0
        framesSinceLastInterim = 0
        ambientProbEma = 0.05
        ambientRmsEma = 0.004
        activeSpeechRmsEma = 0.05
        utteranceDurationEmaMs = 2_400
        interPauseEmaMs = 550
        recentHardSplitRatio = 0
        lastSnrDb = 0
        framesSinceLastEmission = 0
        microDipFrames = 0
        lastSpeechProb = 0
        lastEmittedSpeechConfidence = 1.0
        lastEmittedSnrDb = 15.0
    }

    public func processSamples(_ samples: [Float], length: Int? = nil) -> [SegmenterEvent] {
        let total = min(length ?? samples.count, samples.count)
        guard total > 0 else { return [] }
        var events: [SegmenterEvent] = []
        var offset = 0
        while offset < total {
            let need = frameSamples - pendingLen
            let copyCount = min(need, total - offset)
            for i in 0..<copyCount {
                pending[pendingLen + i] = samples[offset + i]
            }
            pendingLen += copyCount
            offset += copyCount

            if pendingLen == frameSamples {
                for i in 0..<frameSamples {
                    frameScratch[i] = pending[i]
                }
                pendingLen = 0
                processExactFrame(frameScratch, events: &events)
            }
        }
        return events
    }

    private func processExactFrame(_ frame: [Float], events: inout [SegmenterEvent]) {
        let cfg = config
        let frameMs = Double(frameSamples) * 1000.0 / Double(sampleRate)
        let rawProb = min(1.0, max(0.0, speechProbProvider(frame)))
        let rms = EnergyVadDetector.computeRms(frame, length: frameSamples)

        let autoVad = cfg.autoVadEnabled
        let metrics = acousticAnalyzer.analyzeFrame(frame, length: frameSamples, rms: rms)
        lastSnrDb = metrics.snrDb
        let prob = acousticAnalyzer.fuseSpeechProbability(sileroProb: rawProb, metrics: metrics, autoVadEnabled: autoVad)
        lastSpeechProb = prob

        let regime = acousticAnalyzer.classifyRegime(ambientProbEma: ambientProbEma, ambientRmsEma: ambientRmsEma)
        let effectiveStart: Float
        let effectiveEnd: Float
        let effectiveHangoverMs: Int
        let effectiveSoftSplitMs: Int
        let effectiveHardSplitMs: Int
        if autoVad {
            effectiveStart = resolveAutoStartThreshold(regime)
            effectiveEnd = resolveAutoEndThreshold(effectiveStart)
            let timings = resolveAutoTimings(resolveSpeechPace(), regime: regime)
            effectiveHangoverMs = timings.0
            effectiveSoftSplitMs = timings.1
            effectiveHardSplitMs = timings.2
        } else {
            effectiveStart = cfg.startThreshold
            effectiveEnd = cfg.endThreshold
            effectiveHangoverMs = cfg.hangoverSilenceMs
            effectiveSoftSplitMs = cfg.softSplitMs
            effectiveHardSplitMs = cfg.hardSplitMs
        }
        let useStrictFilter = cfg.enableStrictVadFilter || autoVad

        let maxPreRollFrames = max(1, Int(Double(cfg.preRollMs) / frameMs))
        let hangoverFrames = max(1, Int(Double(effectiveHangoverMs) / frameMs))
        let minSpeechFrames = max(1, Int(Double(cfg.minSpeechMs) / frameMs))
        let softSplitFrames = max(minSpeechFrames + 1, Int(Double(effectiveSoftSplitMs) / frameMs))
        let hardSplitFrames = max(softSplitFrames + 1, Int(Double(effectiveHardSplitMs) / frameMs))
        let interimIntervalFrames = max(1, Int(Double(cfg.interimIntervalMs) / frameMs))
        let minInterimFrames = max(1, Int(Double(cfg.minInterimMs) / frameMs))
        let interimSuppressTailFrames = max(1, Int((autoVad ? 650.0 : 450.0) / frameMs))
        let softDipFrames = max(1, Int(96.0 / frameMs))
        let tailKeepFrames = max(1, Int(64.0 / frameMs))
        let hardSearchFrames = max(1, Int(1_200.0 / frameMs))

        if !inSpeech {
            framesSinceLastEmission += 1
            if autoVad && rawProb < 0.55 && prob < effectiveStart {
                let probAlpha: Float = (rawProb < ambientProbEma && ambientProbEma > 0.11) ? 0.07 : 0.02
                ambientProbEma += probAlpha * (rawProb - ambientProbEma)
                if rms > 1e-6 {
                    let rmsAlpha: Float = (rms < ambientRmsEma && ambientRmsEma > 0.010) ? 0.08 : 0.02
                    ambientRmsEma += rmsAlpha * (rms - ambientRmsEma)
                }
                acousticAnalyzer.updateAmbientStats(metrics: metrics, rawSileroProb: rawProb, isSpeechActive: false)
            }
            let energyGuardPassed = !autoVad || ambientRmsEma <= 0.015 ||
                rms >= ambientRmsEma * 1.15 || prob >= effectiveStart + 0.12 ||
                (metrics.isValidSpectrum && metrics.speechBandRatio >= 0.58 && metrics.spectralFlatness < 0.35 && rawProb >= 0.52)
            let reqStartFrames = (autoVad && metrics.isValidSpectrum && (regime == .bgmMusic || regime == .reverbCrowd))
                ? max(cfg.minSpeechStartFrames, 3)
                : max(1, cfg.minSpeechStartFrames)

            let preRollEntry = PreRollFrame(
                samples: frame,
                prob: prob,
                rms: rms,
                flatness: metrics.spectralFlatness,
                tonal: metrics.tonalPeakRatio,
                snr: metrics.snrDb,
                speechBand: metrics.speechBandRatio,
                validSpec: metrics.isValidSpectrum
            )
            if prob >= effectiveStart && energyGuardPassed {
                consecutiveStartFrames += 1
                if preRollFrames.count >= maxPreRollFrames {
                    preRollFrames.removeFirst()
                }
                preRollFrames.append(preRollEntry)

                if consecutiveStartFrames >= reqStartFrames {
                    if autoVad {
                        let pauseMs = Double(framesSinceLastEmission) * frameMs
                        if pauseMs >= 120.0 && pauseMs <= 5_000.0 {
                            interPauseEmaMs = min(3_000, max(120, 0.80 * interPauseEmaMs + 0.20 * Float(pauseMs)))
                        }
                        framesSinceLastEmission = 0
                    }
                    inSpeech = true
                    trailingSilenceFrames = 0
                    microDipFrames = 0
                    framesSinceLastInterim = 0
                    clearSpeechBuffers()
                    for pre in preRollFrames {
                        speechFrames.append(pre.samples)
                        speechFrameProbs.append(pre.prob)
                        speechFrameRms.append(pre.rms)
                        speechFrameFlatness.append(pre.flatness)
                        speechFrameTonal.append(pre.tonal)
                        speechFrameSnr.append(pre.snr)
                        speechFrameSpeechBand.append(pre.speechBand)
                        speechFrameValidSpec.append(pre.validSpec)
                    }
                    preRollFrames.removeAll(keepingCapacity: true)
                    consecutiveStartFrames = 0
                }
            } else {
                consecutiveStartFrames = 0
                if preRollFrames.count >= maxPreRollFrames {
                    preRollFrames.removeFirst()
                }
                preRollFrames.append(preRollEntry)
            }
            return
        }

        speechFrames.append(frame)
        speechFrameProbs.append(prob)
        speechFrameRms.append(rms)
        speechFrameFlatness.append(metrics.spectralFlatness)
        speechFrameTonal.append(metrics.tonalPeakRatio)
        speechFrameSnr.append(metrics.snrDb)
        speechFrameSpeechBand.append(metrics.speechBandRatio)
        speechFrameValidSpec.append(metrics.isValidSpectrum)
        framesSinceLastInterim += 1

        if autoVad && prob >= effectiveStart {
            activeSpeechRmsEma = min(0.5, max(0.005, 0.90 * activeSpeechRmsEma + 0.10 * rms))
        }
        if prob < effectiveStart * 0.85 && (prob < effectiveEnd || (rms > 1e-6 && rms < activeSpeechRmsEma * 0.42)) {
            microDipFrames += 1
        } else {
            microDipFrames = 0
        }

        if prob >= effectiveEnd {
            trailingSilenceFrames = 0
            if autoVad {
                acousticAnalyzer.updateAmbientStats(metrics: metrics, rawSileroProb: rawProb, isSpeechActive: true)
            }
        } else {
            trailingSilenceFrames += 1
            if autoVad && trailingSilenceFrames >= 2 && prob < effectiveStart * 0.85 {
                ambientProbEma += 0.008 * (rawProb - ambientProbEma)
                if rms > 1e-6 {
                    ambientRmsEma += 0.008 * (rms - ambientRmsEma)
                }
                acousticAnalyzer.updateAmbientStats(metrics: metrics, rawSileroProb: rawProb, isSpeechActive: false)
            }
        }

        let currentCount = speechFrames.count

        // 1. Natural pause endpointing
        if trailingSilenceFrames >= hangoverFrames {
            let dropTail = max(0, trailingSilenceFrames - tailKeepFrames)
            let endExclusive = max(0, currentCount - dropTail)
            let quality = evaluateSegmentQuality(
                endExclusive: endExclusive,
                effectiveEnd: effectiveEnd,
                minSpeechFrames: minSpeechFrames,
                useStrictFilter: useStrictFilter
            )
            if quality.accepted {
                if autoVad { recordEmittedSegment(segmentFrames: endExclusive, frameMs: frameMs, isHardSplit: false) }
                lastEmittedSpeechConfidence = quality.confidence
                lastEmittedSnrDb = quality.snrDb
                events.append(.finalSegment(samples: flattenFrames(from: 0, to: endExclusive), reason: "pause"))
            } else if autoVad && endExclusive >= minSpeechFrames {
                ambientProbEma = min(0.35, ambientProbEma + 0.04)
            }
            inSpeech = false
            trailingSilenceFrames = 0
            microDipFrames = 0
            framesSinceLastInterim = 0
            framesSinceLastEmission = 0
            clearSpeechBuffers()
            return
        }

        // 2. Soft-split on brief dip after softSplitMs (catches AGC-compressed breath dips)
        let softDipTriggered = autoVad ? (trailingSilenceFrames >= 3 || microDipFrames >= 2) : (trailingSilenceFrames >= softDipFrames)
        if currentCount >= softSplitFrames && softDipTriggered {
            let activeDip = max(trailingSilenceFrames, microDipFrames)
            let dropTail = max(0, activeDip - tailKeepFrames / 2)
            let endExclusive = max(minSpeechFrames, currentCount - dropTail)
            let quality = evaluateSegmentQuality(
                endExclusive: endExclusive,
                effectiveEnd: effectiveEnd,
                minSpeechFrames: minSpeechFrames,
                useStrictFilter: useStrictFilter
            )
            if quality.accepted {
                if autoVad { recordEmittedSegment(segmentFrames: endExclusive, frameMs: frameMs, isHardSplit: false) }
                lastEmittedSpeechConfidence = quality.confidence
                lastEmittedSnrDb = quality.snrDb
                events.append(.finalSegment(samples: flattenFrames(from: 0, to: endExclusive), reason: "soft_split"))
            }
            keepSuffixAsNextUtterance(from: endExclusive)
            trailingSilenceFrames = 0
            microDipFrames = 0
            framesSinceLastInterim = 0
            return
        }

        // 3. Hard-split at segment-normalized lowest probability/RMS valley in trailing 1.2s window
        if currentCount >= hardSplitFrames {
            let searchStart = max(minSpeechFrames, currentCount - hardSearchFrames)
            var bestIdx = currentCount - 1
            if useStrictFilter {
                var maxSegRms: Float = 0.02
                for i in searchStart..<currentCount {
                    let prevIdx = max(0, i - 1)
                    let nextIdx = min(currentCount - 1, i + 1)
                    let sr = 0.25 * speechFrameRms[prevIdx] + 0.50 * speechFrameRms[i] + 0.25 * speechFrameRms[nextIdx]
                    if sr > maxSegRms { maxSegRms = sr }
                }
                var bestScore = Float.infinity
                for i in searchStart..<currentCount {
                    let prevIdx = max(0, i - 1)
                    let nextIdx = min(currentCount - 1, i + 1)
                    let smoothedProb = 0.25 * speechFrameProbs[prevIdx] + 0.50 * speechFrameProbs[i] + 0.25 * speechFrameProbs[nextIdx]
                    let smoothedRms = 0.25 * speechFrameRms[prevIdx] + 0.50 * speechFrameRms[i] + 0.25 * speechFrameRms[nextIdx]
                    let normRms = min(1.0, max(0.0, smoothedRms / maxSegRms))
                    let score = smoothedProb + 0.30 * normRms
                    if score < bestScore {
                        bestScore = score
                        bestIdx = i
                    }
                }
            } else {
                var bestProb = Float.infinity
                var bestRms = Float.infinity
                for i in searchStart..<currentCount {
                    let p = speechFrameProbs[i]
                    let r = speechFrameRms[i]
                    if p < bestProb - 1e-4 || (abs(p - bestProb) <= 1e-4 && r < bestRms) {
                        bestProb = p
                        bestRms = r
                        bestIdx = i
                    }
                }
            }
            let splitExclusive = min(currentCount, max(minSpeechFrames, bestIdx + 1))
            let quality = evaluateSegmentQuality(
                endExclusive: splitExclusive,
                effectiveEnd: effectiveEnd,
                minSpeechFrames: minSpeechFrames,
                useStrictFilter: useStrictFilter
            )
            if quality.accepted {
                if autoVad { recordEmittedSegment(segmentFrames: splitExclusive, frameMs: frameMs, isHardSplit: true) }
                lastEmittedSpeechConfidence = quality.confidence
                lastEmittedSnrDb = quality.snrDb
                events.append(.finalSegment(samples: flattenFrames(from: 0, to: splitExclusive), reason: "hard_split"))
            }
            keepSuffixAsNextUtterance(from: splitExclusive)
            trailingSilenceFrames = 0
            microDipFrames = 0
            framesSinceLastInterim = 0
            return
        }

        // 4. Periodic interim preview snapshot (allows fast ASR <600ms cadence or load throttling)
        let cooldownOverride = dynamicInterimCooldownMs
        if cfg.enableInterim && cooldownOverride >= 0 {
            let effInterimIntervalMs: Int
            if cooldownOverride > 0 {
                effInterimIntervalMs = cooldownOverride
            } else if autoVad {
                effInterimIntervalMs = max(cfg.interimIntervalMs, 950)
            } else {
                effInterimIntervalMs = cfg.interimIntervalMs
            }
            let effInterimIntervalFrames = effInterimIntervalMs == cfg.interimIntervalMs
                ? interimIntervalFrames
                : max(1, Int(Double(effInterimIntervalMs) / frameMs))
            let effMinInterimFrames: Int
            if cooldownOverride >= 1 && cooldownOverride <= 600 {
                effMinInterimFrames = min(minInterimFrames, max(1, Int(Double(cooldownOverride) / frameMs)))
            } else {
                effMinInterimFrames = minInterimFrames
            }
            let effSuppressTailFrames: Int
            if cooldownOverride >= 1 && cooldownOverride <= 550 {
                effSuppressTailFrames = max(1, Int(300.0 / frameMs))
            } else {
                effSuppressTailFrames = interimSuppressTailFrames
            }
            if currentCount >= effMinInterimFrames &&
                framesSinceLastInterim >= effInterimIntervalFrames &&
                (hardSplitFrames - currentCount) > effSuppressTailFrames {
                let quality = evaluateSegmentQuality(
                    endExclusive: currentCount,
                    effectiveEnd: effectiveEnd,
                    minSpeechFrames: minSpeechFrames,
                    useStrictFilter: useStrictFilter
                )
                framesSinceLastInterim = 0
                if quality.accepted {
                    events.append(.interimSnapshot(samples: flattenFrames(from: 0, to: currentCount), speechProb: prob))
                }
            }
        }
    }

    public func flush() -> SegmenterEvent? {
        let cfg = config
        let frameMs = Double(frameSamples) * 1000.0 / Double(sampleRate)
        let minSpeechFrames = max(1, Int(Double(cfg.minSpeechMs) / frameMs))
        let useStrictFilter = cfg.enableStrictVadFilter || cfg.autoVadEnabled
        let result: SegmenterEvent?
        if inSpeech && speechFrames.count >= minSpeechFrames {
            let effEnd = cfg.autoVadEnabled
                ? resolveAutoEndThreshold(resolveAutoStartThreshold(acousticAnalyzer.classifyRegime(ambientProbEma: ambientProbEma, ambientRmsEma: ambientRmsEma)))
                : cfg.endThreshold
            let quality = evaluateSegmentQuality(
                endExclusive: speechFrames.count,
                effectiveEnd: effEnd,
                minSpeechFrames: minSpeechFrames,
                useStrictFilter: useStrictFilter
            )
            if quality.accepted {
                lastEmittedSpeechConfidence = quality.confidence
                lastEmittedSnrDb = quality.snrDb
                result = .finalSegment(samples: flattenFrames(from: 0, to: speechFrames.count), reason: "flush")
            } else {
                result = nil
            }
        } else {
            result = nil
        }
        reset()
        return result
    }

    private func keepSuffixAsNextUtterance(from splitExclusive: Int) {
        if splitExclusive >= speechFrames.count {
            clearSpeechBuffers()
            inSpeech = false
            return
        }
        let remFrames = Array(speechFrames[splitExclusive...])
        let remProbs = Array(speechFrameProbs[splitExclusive...])
        let remRms = Array(speechFrameRms[splitExclusive...])
        let remFlat = Array(speechFrameFlatness[splitExclusive...])
        let remTonal = Array(speechFrameTonal[splitExclusive...])
        let remSnr = Array(speechFrameSnr[splitExclusive...])
        let remSpeechBand = Array(speechFrameSpeechBand[splitExclusive...])
        let remValid = Array(speechFrameValidSpec[splitExclusive...])
        clearSpeechBuffers()
        speechFrames = remFrames
        speechFrameProbs = remProbs
        speechFrameRms = remRms
        speechFrameFlatness = remFlat
        speechFrameTonal = remTonal
        speechFrameSnr = remSnr
        speechFrameSpeechBand = remSpeechBand
        speechFrameValidSpec = remValid
        inSpeech = true
    }

    private func flattenFrames(from: Int, to: Int) -> [Float] {
        let count = max(0, to - from)
        var out: [Float] = []
        out.reserveCapacity(count * frameSamples)
        for i in from..<to {
            out.append(contentsOf: speechFrames[i])
        }
        return out
    }

    private func clearSpeechBuffers() {
        speechFrames.removeAll(keepingCapacity: true)
        speechFrameProbs.removeAll(keepingCapacity: true)
        speechFrameRms.removeAll(keepingCapacity: true)
        speechFrameFlatness.removeAll(keepingCapacity: true)
        speechFrameTonal.removeAll(keepingCapacity: true)
        speechFrameSnr.removeAll(keepingCapacity: true)
        speechFrameSpeechBand.removeAll(keepingCapacity: true)
        speechFrameValidSpec.removeAll(keepingCapacity: true)
    }
}
