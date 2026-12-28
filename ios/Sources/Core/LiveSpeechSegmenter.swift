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
}

public enum SegmenterEvent: Equatable, Sendable {
    case interimSnapshot(samples: [Float], speechProb: Float)
    case finalSegment(samples: [Float], reason: String)
}

/// Low-latency streaming speech segmenter built for 512-sample (32 ms @ 16 kHz) VAD frames.
/// Mirrors `LiveSpeechSegmenter.kt` with adaptive Auto-VAD EMA tracking.
public final class LiveSpeechSegmenter {
    public let sampleRate: Int
    public let frameSamples: Int
    public var config: VadConfig
    private let speechProbProvider: ([Float]) -> Float

    private var pending: [Float]
    private var pendingLen = 0
    private var frameScratch: [Float]

    private var preRollFrames: [[Float]] = []
    private var speechFrames: [[Float]] = []
    private var speechFrameProbs: [Float] = []
    private var speechFrameRms: [Float] = []

    private var inSpeech = false
    private var consecutiveStartFrames = 0
    private var trailingSilenceFrames = 0
    private var framesSinceLastInterim = 0

    // Adaptive Auto-VAD online EMA state
    private var ambientProbEma: Float = 0.05
    private var ambientRmsEma: Float = 0.004
    private var utteranceDurationEmaMs: Float = 2_400
    private var interPauseEmaMs: Float = 550
    private var recentHardSplitRatio: Float = 0
    private var framesSinceLastEmission = 0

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
                speechPace: pace
            )
        }
        let effStart = resolveAutoStartThreshold()
        let effEnd = resolveAutoEndThreshold(effStart)
        let timings = resolveAutoTimings(pace)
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
            speechPace: pace
        )
    }

    private func resolveAutoStartThreshold() -> Float {
        min(0.72, max(0.40, 0.42 + ambientProbEma * 0.95))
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

    private func resolveAutoTimings(_ pace: AutoVadPace) -> (Int, Int, Int) {
        switch pace {
        case .fast: return (200, 1_450, 2_600)
        case .deliberate: return (360, 2_300, 4_100)
        case .normal: return (240, 1_750, 3_100)
        }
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

    public func reset() {
        pendingLen = 0
        preRollFrames.removeAll(keepingCapacity: true)
        clearSpeechBuffers()
        inSpeech = false
        consecutiveStartFrames = 0
        trailingSilenceFrames = 0
        framesSinceLastInterim = 0
        ambientProbEma = 0.05
        ambientRmsEma = 0.004
        utteranceDurationEmaMs = 2_400
        interPauseEmaMs = 550
        recentHardSplitRatio = 0
        framesSinceLastEmission = 0
        lastSpeechProb = 0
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
        let prob = min(1.0, max(0.0, speechProbProvider(frame)))
        lastSpeechProb = prob
        let rms = EnergyVadDetector.computeRms(frame, length: frameSamples)

        let autoVad = cfg.autoVadEnabled
        let effectiveStart: Float
        let effectiveEnd: Float
        let effectiveHangoverMs: Int
        let effectiveSoftSplitMs: Int
        let effectiveHardSplitMs: Int
        if autoVad {
            effectiveStart = resolveAutoStartThreshold()
            effectiveEnd = resolveAutoEndThreshold(effectiveStart)
            let timings = resolveAutoTimings(resolveSpeechPace())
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
            if autoVad && prob < 0.45 {
                ambientProbEma += 0.02 * (prob - ambientProbEma)
                if rms > 1e-6 {
                    ambientRmsEma += 0.02 * (rms - ambientRmsEma)
                }
            }
            let energyGuardPassed = !autoVad || ambientRmsEma <= 0.015 ||
                rms >= ambientRmsEma * 1.15 || prob >= effectiveStart + 0.12

            if prob >= effectiveStart && energyGuardPassed {
                consecutiveStartFrames += 1
                if preRollFrames.count >= maxPreRollFrames {
                    preRollFrames.removeFirst()
                }
                preRollFrames.append(frame)

                if consecutiveStartFrames >= max(1, cfg.minSpeechStartFrames) {
                    if autoVad {
                        let pauseMs = Double(framesSinceLastEmission) * frameMs
                        if pauseMs >= 120.0 && pauseMs <= 5_000.0 {
                            interPauseEmaMs = min(3_000, max(120, 0.80 * interPauseEmaMs + 0.20 * Float(pauseMs)))
                        }
                        framesSinceLastEmission = 0
                    }
                    inSpeech = true
                    trailingSilenceFrames = 0
                    framesSinceLastInterim = 0
                    clearSpeechBuffers()
                    for pre in preRollFrames {
                        speechFrames.append(pre)
                        speechFrameProbs.append(prob)
                        speechFrameRms.append(EnergyVadDetector.computeRms(pre, length: pre.count))
                    }
                    preRollFrames.removeAll(keepingCapacity: true)
                    consecutiveStartFrames = 0
                }
            } else {
                consecutiveStartFrames = 0
                if preRollFrames.count >= maxPreRollFrames {
                    preRollFrames.removeFirst()
                }
                preRollFrames.append(frame)
            }
            return
        }

        speechFrames.append(frame)
        speechFrameProbs.append(prob)
        speechFrameRms.append(rms)
        framesSinceLastInterim += 1

        if prob >= effectiveEnd {
            trailingSilenceFrames = 0
        } else {
            trailingSilenceFrames += 1
            if autoVad && trailingSilenceFrames >= 2 && prob < effectiveStart * 0.85 {
                ambientProbEma += 0.008 * (prob - ambientProbEma)
                if rms > 1e-6 {
                    ambientRmsEma += 0.008 * (rms - ambientRmsEma)
                }
            }
        }

        let currentCount = speechFrames.count

        // 1. Natural pause endpointing
        if trailingSilenceFrames >= hangoverFrames {
            let dropTail = max(0, trailingSilenceFrames - tailKeepFrames)
            let endExclusive = max(0, currentCount - dropTail)
            let emit: Bool
            if useStrictFilter {
                let minActive = max(3, minSpeechFrames / 2)
                var active = 0
                for i in 0..<endExclusive where speechFrameProbs[i] >= effectiveEnd {
                    active += 1
                    if active >= minActive { break }
                }
                emit = endExclusive >= minSpeechFrames && active >= minActive
            } else {
                emit = endExclusive >= minSpeechFrames
            }
            if emit {
                if autoVad { recordEmittedSegment(segmentFrames: endExclusive, frameMs: frameMs, isHardSplit: false) }
                events.append(.finalSegment(samples: flattenFrames(from: 0, to: endExclusive), reason: "pause"))
            } else if autoVad && endExclusive >= minSpeechFrames {
                // False-alarm BGM burst rejected by active-speech filter: nudge ambient floor up immediately
                ambientProbEma = min(0.35, ambientProbEma + 0.04)
            }
            inSpeech = false
            trailingSilenceFrames = 0
            framesSinceLastInterim = 0
            framesSinceLastEmission = 0
            clearSpeechBuffers()
            return
        }

        // 2. Soft-split on brief dip after softSplitMs
        if currentCount >= softSplitFrames && trailingSilenceFrames >= softDipFrames {
            let dropTail = max(0, trailingSilenceFrames - tailKeepFrames / 2)
            let endExclusive = max(minSpeechFrames, currentCount - dropTail)
            if autoVad { recordEmittedSegment(segmentFrames: endExclusive, frameMs: frameMs, isHardSplit: false) }
            events.append(.finalSegment(samples: flattenFrames(from: 0, to: endExclusive), reason: "soft_split"))
            keepSuffixAsNextUtterance(from: endExclusive)
            trailingSilenceFrames = 0
            framesSinceLastInterim = 0
            return
        }

        // 3. Hard-split at lowest probability/RMS valley in trailing 1.2s window
        if currentCount >= hardSplitFrames {
            let searchStart = max(minSpeechFrames, currentCount - hardSearchFrames)
            var bestIdx = currentCount - 1
            if useStrictFilter {
                var bestScore = Float.infinity
                for i in searchStart..<currentCount {
                    let prevIdx = max(0, i - 1)
                    let nextIdx = min(currentCount - 1, i + 1)
                    let smoothedProb = 0.25 * speechFrameProbs[prevIdx] + 0.50 * speechFrameProbs[i] + 0.25 * speechFrameProbs[nextIdx]
                    let smoothedRms = 0.25 * speechFrameRms[prevIdx] + 0.50 * speechFrameRms[i] + 0.25 * speechFrameRms[nextIdx]
                    let score = smoothedProb + 0.30 * min(1.0, smoothedRms * 8.0)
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
            if autoVad { recordEmittedSegment(segmentFrames: splitExclusive, frameMs: frameMs, isHardSplit: true) }
            events.append(.finalSegment(samples: flattenFrames(from: 0, to: splitExclusive), reason: "hard_split"))
            keepSuffixAsNextUtterance(from: splitExclusive)
            trailingSilenceFrames = 0
            framesSinceLastInterim = 0
            return
        }

        // 4. Periodic interim preview snapshot (dynamically throttled/suppressed under load)
        let cooldownOverride = dynamicInterimCooldownMs
        if cfg.enableInterim && cooldownOverride >= 0 {
            let effInterimIntervalMs: Int
            if autoVad {
                effInterimIntervalMs = max(cfg.interimIntervalMs, cooldownOverride > 0 ? cooldownOverride : 950)
            } else if cooldownOverride > 0 {
                effInterimIntervalMs = max(cfg.interimIntervalMs, cooldownOverride)
            } else {
                effInterimIntervalMs = cfg.interimIntervalMs
            }
            let effInterimIntervalFrames = effInterimIntervalMs == cfg.interimIntervalMs
                ? interimIntervalFrames
                : max(1, Int(Double(effInterimIntervalMs) / frameMs))
            if currentCount >= minInterimFrames &&
                framesSinceLastInterim >= effInterimIntervalFrames &&
                (hardSplitFrames - currentCount) > interimSuppressTailFrames {
                framesSinceLastInterim = 0
                events.append(.interimSnapshot(samples: flattenFrames(from: 0, to: currentCount), speechProb: prob))
            }
        }
    }

    public func flush() -> SegmenterEvent? {
        let frameMs = Double(frameSamples) * 1000.0 / Double(sampleRate)
        let minSpeechFrames = max(1, Int(Double(config.minSpeechMs) / frameMs))
        let result: SegmenterEvent?
        if inSpeech && speechFrames.count >= minSpeechFrames {
            result = .finalSegment(samples: flattenFrames(from: 0, to: speechFrames.count), reason: "flush")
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
        clearSpeechBuffers()
        speechFrames = remFrames
        speechFrameProbs = remProbs
        speechFrameRms = remRms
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
    }
}
