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
    public var autoVadProfile: AutoVadProfile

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
        autoVadEnabled: Bool = false,
        autoVadProfile: AutoVadProfile = .auto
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
        self.autoVadProfile = autoVadProfile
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

public enum AutoVadProfile: String, CaseIterable, Identifiable, Equatable, Sendable {
    case auto = "auto"
    case deliberate = "deliberate"
    case normal = "normal"
    case fast = "fast"
    case chant = "chant"

    public var id: String { rawValue }

    public static func fromId(_ raw: String?) -> AutoVadProfile {
        let norm = raw?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() ?? ""
        return allCases.first(where: { $0.rawValue == norm }) ?? .auto
    }

    public func displayName(in lang: IOSResolvedLanguage) -> String {
        switch self {
        case .auto:
            return iosPickText(lang, zhTW: "自動偵測", en: "Auto", ja: "自動検出", ko: "자동 감지", zhCN: "自动检测")
        case .deliberate:
            return iosPickText(lang, zhTW: "長輩慢速", en: "Deliberate", ja: "ゆっくり", ko: "느림", zhCN: "长辈慢速")
        case .normal:
            return iosPickText(lang, zhTW: "標準對話", en: "Normal", ja: "標準", ko: "보통", zhCN: "标准对话")
        case .fast:
            return iosPickText(lang, zhTW: "快速直播", en: "Fast Stream", ja: "高速配信", ko: "빠른 방송", zhCN: "快速直播")
        case .chant:
            return iosPickText(lang, zhTW: "聖歌／合唱", en: "Chant / Choir", ja: "聖歌・合唱", ko: "성가/합창", zhCN: "圣歌／合唱")
        }
    }
}

public enum SemanticBoundaryState: String, Equatable, Sendable {
    case neutral
    case completeClause
    case danglingContinuation
}

/// Lightweight multilingual semantic endpoint classifier for ASR-assisted Auto-VAD v4.0.
public enum SemanticEndpointEvaluator {
    private static let abbreviations: Set<String> = [
        "mr.", "mrs.", "ms.", "dr.", "st.", "u.s.", "e.g.", "i.e.",
        "s.", "ss.", "mons.", "card.", "rev."
    ]

    private static let enDangling: Set<String> = [
        "and", "or", "but", "nor", "so", "yet", "to", "of", "the", "a", "an",
        "in", "on", "at", "for", "with", "by", "from", "as", "into", "about",
        "that", "which", "who", "whom", "whose", "if", "because", "while",
        "when", "where", "than", "our", "your", "their", "my", "his", "her",
        "its", "this", "these", "those", "new", "very", "more", "most", "not",
        "is", "are", "was", "were", "be", "been", "have", "has", "had",
        "will", "would", "can", "could", "should", "may", "might", "must",
        "do", "does", "did"
    ]

    private static let itLaDangling: Set<String> = [
        "il", "lo", "la", "le", "gli", "un", "una", "uno",
        "di", "del", "dello", "della", "dei", "degli", "delle",
        "a", "al", "allo", "alla", "ai", "agli", "alle",
        "da", "dal", "dallo", "dalla", "dai", "dagli", "dalle",
        "in", "nel", "nello", "nella", "nei", "negli", "nelle",
        "con", "su", "sul", "sullo", "sulla", "sui", "sugli", "sulle",
        "per", "tra", "fra", "che", "e", "ed", "o", "ma", "perché", "perche",
        "come", "quando", "dove", "se", "non", "più", "piu", "molto",
        "questo", "questa", "questi", "queste", "nostro", "nostra", "nostri", "nostre",
        "vostro", "vostra", "suo", "sua", "è", "sono", "siamo",
        "verso", "senza", "contro", "dopo", "prima", "mentre",
        "et", "ad", "de", "ex", "ab", "cum", "pro", "ut", "quae", "quod",
        "sed", "sub", "inter", "contra", "super", "propter", "secundum",
        "ante", "post", "sine"
    ]

    private static let itElisions: Set<String> = ["l'", "dell'", "nell'", "all'", "sull'", "un'", "d'", "c'", "gl'"]

    private static let zhDangling: [String] = [
        "因為", "所以", "但是", "而且", "如果", "以及", "非常", "十分", "一個", "這個", "那個", "我們", "他們",
        "的", "得", "地", "和", "與", "跟", "及", "或", "把", "被", "在", "將", "從", "對", "向", "給", "讓", "而", "且", "但", "若", "如"
    ]

    private static let jaDangling: [String] = [
        "けれど", "という", "そして", "しかし", "けど", "ので", "のに", "から", "まで", "より", "って", "また",
        "の", "が", "を", "に", "は", "で", "と", "へ", "も", "や", "て"
    ]

    private static let koDangling: [String] = [
        "그리고", "하지만", "그런데", "그래서", "에서", "으로", "하고", "또는",
        "은", "는", "이", "가", "을", "를", "의", "에", "로", "와", "과", "및"
    ]

    private static let trailingWrappers: Set<Character> = ["\"", "'", "”", "’", "」", "』", ")", "）", "]", "】"]
    private static let strongPunctuation: Set<Character> = [".", "?", "!", "。", "？", "！", "…", ";", "；"]
    private static let commaPunctuation: Set<Character> = [",", "，", "、"]

    public static func classify(_ text: String) -> SemanticBoundaryState {
        let rawTrimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !rawTrimmed.isEmpty {
            let rawLastToken = (rawTrimmed.split(separator: " ").last.map(String.init) ?? rawTrimmed)
                .lowercased()
                .replacingOccurrences(of: "’", with: "'")
            if itElisions.contains(rawLastToken) || itElisions.contains(where: { rawLastToken.hasSuffix($0) && rawLastToken.count <= $0.count + 2 }) {
                return .danglingContinuation
            }
        }
        var clean = rawTrimmed
        while let last = clean.last, trailingWrappers.contains(last) {
            clean.removeLast()
            clean = clean.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        guard let lastChar = clean.last else { return .neutral }

        if strongPunctuation.contains(lastChar) {
            let lastToken = (clean.split(separator: " ").last.map(String.init) ?? clean).lowercased()
            if !abbreviations.contains(lastToken) {
                return .completeClause
            }
        }
        if commaPunctuation.contains(lastChar) {
            let wordCount = clean.split(whereSeparator: { $0.isWhitespace }).filter { tok in
                tok.contains(where: { $0.isLetter || $0.isNumber })
            }.count
            if clean.count >= 14 || wordCount >= 4 {
                return .completeClause
            }
        }

        if let scalar = lastChar.unicodeScalars.first, lastChar.isLetter && scalar.value < 0x0250 {
            let rawLast = clean.split(separator: " ").last.map(String.init) ?? clean
            let lastWord = rawLast.trimmingCharacters(in: CharacterSet.letters.inverted.subtracting(CharacterSet(charactersIn: "'"))).lowercased()
            if enDangling.contains(lastWord) || itLaDangling.contains(lastWord) {
                return .danglingContinuation
            }
        }

        let hasHangul = clean.unicodeScalars.contains { $0.value >= 0xAC00 && $0.value <= 0xD7AF }
        if hasHangul {
            let tailWord = (clean.split(separator: " ").last.map(String.init) ?? clean).trimmingCharacters(in: .whitespaces)
            if tailWord.count <= 4 && koDangling.contains(where: { tailWord == $0 || (tailWord.count >= 2 && tailWord.hasSuffix($0)) }) {
                return .danglingContinuation
            }
        }

        let hasKana = clean.unicodeScalars.contains { $0.value >= 0x3040 && $0.value <= 0x30FF }
        if hasKana && jaDangling.contains(where: { clean.hasSuffix($0) }) {
            return .danglingContinuation
        }

        let hasCjk = clean.unicodeScalars.contains { $0.value >= 0x4E00 && $0.value <= 0x9FFF }
        if hasCjk && zhDangling.contains(where: { clean.hasSuffix($0) }) {
            return .danglingContinuation
        }

        return .neutral
    }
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
    public let syllabicRateHz: Float
    public let activeProfile: AutoVadProfile
    public let chantSubModeSpoken: Bool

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
        snrDb: Float = 0,
        syllabicRateHz: Float = 4.0,
        activeProfile: AutoVadProfile = .auto,
        chantSubModeSpoken: Bool = false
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
        self.syllabicRateHz = syllabicRateHz
        self.activeProfile = activeProfile
        self.chantSubModeSpoken = chantSubModeSpoken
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

    // Adaptive Auto-VAD v4.0 online state
    private let semanticLock = NSLock()
    private var _semanticState: SemanticBoundaryState = .neutral
    private var _inSpeechFlag: Bool = false
    private var chantSpokenScoreEma: Float = 0.0
    private var isChantSpokenMode: Bool = false
    private var ambientProbEma: Float = 0.05
    private var ambientRmsEma: Float = 0.004
    private var activeSpeechRmsEma: Float = 0.05
    private var utteranceDurationEmaMs: Float = 2_400
    private var interPauseEmaMs: Float = 550
    private var voicedDutyCycleEma: Float = 0.80
    private var syllabicRateEmaHz: Float = 4.0
    private var intraPauseRateEma: Float = 0.15
    private var framesSinceLastEmission = 0
    private var prosodicDipFrames = 0
    private var utteranceActiveFrames = 0
    private var utteranceIntraPauseFrames = 0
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
    public private(set) var lastSegmentHadOverlapCarryover: Bool = false
    public var isSpeaking: Bool { inSpeech }

    public func updateSemanticHint(_ transcript: String) {
        semanticLock.lock()
        let active = _inSpeechFlag
        if active {
            _semanticState = SemanticEndpointEvaluator.classify(transcript)
        }
        semanticLock.unlock()
    }

    private func currentSemanticState() -> SemanticBoundaryState {
        semanticLock.lock()
        defer { semanticLock.unlock() }
        return _semanticState
    }

    private func setSemanticState(_ state: SemanticBoundaryState) {
        semanticLock.lock()
        _semanticState = state
        semanticLock.unlock()
    }

    private func setInSpeech(_ active: Bool) {
        inSpeech = active
        semanticLock.lock()
        _inSpeechFlag = active
        semanticLock.unlock()
    }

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
        let isChant = cfg.autoVadProfile == .chant
        let effAutoVad = cfg.autoVadEnabled || isChant
        let pace = resolveSpeechPace()
        let regime = acousticAnalyzer.classifyRegime(ambientProbEma: ambientProbEma, ambientRmsEma: ambientRmsEma)
        if !effAutoVad {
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
                snrDb: lastSnrDb,
                syllabicRateHz: syllabicRateEmaHz,
                activeProfile: cfg.autoVadProfile,
                chantSubModeSpoken: false
            )
        }
        let effStart = isChant ? Self.chantStartThreshold : resolveAutoStartThreshold(regime)
        let effEnd = isChant ? Self.chantEndThreshold : resolveAutoEndThreshold(effStart)
        let spokenSub = isChant && isChantSpokenMode
        let timings: (Int, Int, Int)
        if spokenSub {
            timings = (Self.chantSpokenHangoverMs, Self.chantSpokenSoftSplitMs, Self.chantSpokenHardSplitMs)
        } else if isChant {
            timings = (Self.chantHangoverMs, Self.chantSoftSplitMs, Self.chantHardSplitMs)
        } else {
            timings = resolveAutoTimings(pace, regime: regime)
        }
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
            snrDb: lastSnrDb,
            syllabicRateHz: syllabicRateEmaHz,
            activeProfile: cfg.autoVadProfile,
            chantSubModeSpoken: spokenSub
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
        switch config.autoVadProfile {
        case .deliberate, .chant: return .deliberate
        case .normal: return .normal
        case .fast: return .fast
        case .auto:
            if syllabicRateEmaHz < 3.3 ||
                (voicedDutyCycleEma < 0.74 && interPauseEmaMs > 580) ||
                (utteranceDurationEmaMs < 1_500 && interPauseEmaMs > 700) ||
                intraPauseRateEma > 0.45 {
                return .deliberate
            }
            if syllabicRateEmaHz > 5.2 ||
                (voicedDutyCycleEma > 0.90 && interPauseEmaMs < 300) {
                return .fast
            }
            return .normal
        }
    }

    private func resolveAutoTimings(_ pace: AutoVadPace, regime: AutoVadRegime) -> (Int, Int, Int) {
        let baseHangover: Int
        let soft: Int
        let hard: Int
        switch pace {
        case .fast: (baseHangover, soft, hard) = (230, 2_000, 3_600)
        case .deliberate: (baseHangover, soft, hard) = (460, 3_200, 5_800)
        case .normal: (baseHangover, soft, hard) = (320, 2_400, 4_600)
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

    private func recordEmittedSegment(segmentFrames: Int, frameMs: Double) {
        let segMs = Float(Double(segmentFrames) * frameMs)
        utteranceDurationEmaMs = min(8_000, max(400, 0.78 * utteranceDurationEmaMs + 0.22 * segMs))
        let totalTracked = max(1, utteranceActiveFrames + utteranceIntraPauseFrames)
        let duty = min(1.0, max(0.2, Float(utteranceActiveFrames) / Float(totalTracked)))
        voicedDutyCycleEma = min(1.0, max(0.2, 0.80 * voicedDutyCycleEma + 0.20 * duty))
        let pauseRatio = min(0.9, max(0.0, Float(utteranceIntraPauseFrames) / Float(totalTracked)))
        intraPauseRateEma = min(0.9, max(0.0, 0.80 * intraPauseRateEma + 0.20 * pauseRatio))
        utteranceActiveFrames = 0
        utteranceIntraPauseFrames = 0
    }

    private func evaluateSegmentQuality(
        endExclusive: Int,
        effectiveEnd: Float,
        minSpeechFrames: Int,
        useStrictFilter: Bool,
        chantMode: Bool = false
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
            meanSpeechBand: meanSpeechBand,
            chantMode: chantMode
        )
        return (gatePassed, meanActiveProb, effSnr)
    }

    public func reset() {
        pendingLen = 0
        preRollFrames.removeAll(keepingCapacity: true)
        clearSpeechBuffers()
        acousticAnalyzer.reset()
        setInSpeech(false)
        setSemanticState(.neutral)
        chantSpokenScoreEma = 0.0
        isChantSpokenMode = false
        consecutiveStartFrames = 0
        trailingSilenceFrames = 0
        framesSinceLastInterim = 0
        ambientProbEma = 0.05
        ambientRmsEma = 0.004
        activeSpeechRmsEma = 0.05
        utteranceDurationEmaMs = 2_400
        interPauseEmaMs = 550
        voicedDutyCycleEma = 0.80
        syllabicRateEmaHz = 4.0
        intraPauseRateEma = 0.15
        lastSnrDb = 0
        framesSinceLastEmission = 0
        prosodicDipFrames = 0
        utteranceActiveFrames = 0
        utteranceIntraPauseFrames = 0
        lastSpeechProb = 0
        lastEmittedSpeechConfidence = 1.0
        lastEmittedSnrDb = 15.0
        lastSegmentHadOverlapCarryover = false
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

        let isChant = cfg.autoVadProfile == .chant
        let autoVad = cfg.autoVadEnabled || isChant
        let metrics = acousticAnalyzer.analyzeFrame(frame, length: frameSamples, rms: rms)
        lastSnrDb = metrics.snrDb
        let prob = acousticAnalyzer.fuseSpeechProbability(sileroProb: rawProb, metrics: metrics, autoVadEnabled: autoVad, chantMode: isChant)
        lastSpeechProb = prob

        let regime = acousticAnalyzer.classifyRegime(ambientProbEma: ambientProbEma, ambientRmsEma: ambientRmsEma)
        let minSpeechFrames = max(1, Int(Double(cfg.minSpeechMs) / frameMs))
        let activePace: AutoVadPace = autoVad ? resolveSpeechPace() : .normal
        let spokenSub = isChant && isChantSpokenMode
        let sem: SemanticBoundaryState = (autoVad && (!isChant || spokenSub) && inSpeech) ? currentSemanticState() : .neutral
        let effectiveStart: Float
        let effectiveEnd: Float
        var effectiveHangoverMs: Int
        let effectiveSoftSplitMs: Int
        var effectiveHardSplitMs: Int
        if isChant {
            effectiveStart = Self.chantStartThreshold
            effectiveEnd = Self.chantEndThreshold
            if spokenSub {
                effectiveHangoverMs = Self.chantSpokenHangoverMs
                effectiveSoftSplitMs = Self.chantSpokenSoftSplitMs
                effectiveHardSplitMs = Self.chantSpokenHardSplitMs
                switch sem {
                case .completeClause:
                    if speechFrames.count >= minSpeechFrames * 2 {
                        effectiveHangoverMs = max(220, Int(Float(effectiveHangoverMs) * 0.72))
                    }
                case .danglingContinuation:
                    effectiveHangoverMs = min(750, effectiveHangoverMs + 220)
                    effectiveHardSplitMs += 900
                case .neutral:
                    break
                }
            } else {
                effectiveHangoverMs = Self.chantHangoverMs
                effectiveSoftSplitMs = Self.chantSoftSplitMs
                effectiveHardSplitMs = Self.chantHardSplitMs
            }
        } else if autoVad {
            effectiveStart = resolveAutoStartThreshold(regime)
            effectiveEnd = resolveAutoEndThreshold(effectiveStart)
            let timings = resolveAutoTimings(activePace, regime: regime)
            effectiveHangoverMs = timings.0
            effectiveSoftSplitMs = timings.1
            effectiveHardSplitMs = timings.2
            switch sem {
            case .completeClause:
                if speechFrames.count >= minSpeechFrames * 2 {
                    effectiveHangoverMs = max(180, Int(Float(effectiveHangoverMs) * 0.70))
                }
            case .danglingContinuation:
                effectiveHangoverMs = min(700, effectiveHangoverMs + 220)
                effectiveHardSplitMs += 900
            case .neutral:
                break
            }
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
            if autoVad && !isChant && rawProb < 0.55 && prob < effectiveStart {
                let probAlpha: Float = (rawProb < ambientProbEma && ambientProbEma > 0.11) ? 0.07 : 0.02
                ambientProbEma += probAlpha * (rawProb - ambientProbEma)
                if rms > 1e-6 {
                    let rmsAlpha: Float = (rms < ambientRmsEma && ambientRmsEma > 0.010) ? 0.08 : 0.02
                    ambientRmsEma += rmsAlpha * (rms - ambientRmsEma)
                }
                acousticAnalyzer.updateAmbientStats(metrics: metrics, rawSileroProb: rawProb, isSpeechActive: false)
            }
            let energyGuardPassed = isChant || !autoVad || ambientRmsEma <= 0.015 ||
                rms >= ambientRmsEma * 1.15 || prob >= effectiveStart + 0.12 ||
                (metrics.isValidSpectrum && metrics.speechBandRatio >= 0.58 && metrics.spectralFlatness < 0.35 && rawProb >= 0.52)
            let reqStartFrames = isChant
                ? 2
                : ((autoVad && metrics.isValidSpectrum && (regime == .bgmMusic || regime == .reverbCrowd))
                    ? max(cfg.minSpeechStartFrames, 3)
                    : max(1, cfg.minSpeechStartFrames))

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
                    setInSpeech(true)
                    setSemanticState(.neutral)
                    trailingSilenceFrames = 0
                    prosodicDipFrames = 0
                    utteranceActiveFrames = 0
                    utteranceIntraPauseFrames = 0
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
            if acousticAnalyzer.hasRealAcousticStats {
                syllabicRateEmaHz = min(9.0, max(1.0, 0.92 * syllabicRateEmaHz + 0.08 * acousticAnalyzer.syllabicRateHz))
            }
            if isChant && metrics.isValidSpectrum {
                let instSpoken: Float
                if metrics.syllabicModStd >= 0.32 &&
                    metrics.tonalPeakRatio < 0.38 &&
                    metrics.speechBandRatio >= 0.45 &&
                    metrics.spectralFlatness < 0.48 {
                    instSpoken = 1.0
                } else if metrics.syllabicModStd < 0.28 ||
                    metrics.tonalPeakRatio >= 0.42 ||
                    metrics.speechBandRatio < 0.40 {
                    instSpoken = 0.0
                } else {
                    instSpoken = 0.45
                }
                chantSpokenScoreEma = min(1.0, max(0.0, 0.90 * chantSpokenScoreEma + 0.10 * instSpoken))
                if !isChantSpokenMode && chantSpokenScoreEma >= 0.62 {
                    isChantSpokenMode = true
                } else if isChantSpokenMode && chantSpokenScoreEma <= 0.35 {
                    isChantSpokenMode = false
                }
            }
        }
        let isUnvoicedFricative = metrics.isValidSpectrum && metrics.zcr > 0.22 && metrics.highFreqRatio > 0.35
        if !isUnvoicedFricative &&
            prob < effectiveStart * 0.80 &&
            (prob < effectiveEnd || (rms > 1e-6 && rms < activeSpeechRmsEma * 0.36)) {
            prosodicDipFrames += 1
        } else {
            prosodicDipFrames = 0
        }

        if prob >= effectiveEnd {
            trailingSilenceFrames = 0
            utteranceActiveFrames += 1
            if autoVad {
                acousticAnalyzer.updateAmbientStats(metrics: metrics, rawSileroProb: rawProb, isSpeechActive: true)
            }
        } else {
            trailingSilenceFrames += 1
            utteranceIntraPauseFrames += 1
            if autoVad && trailingSilenceFrames >= 2 && prob < effectiveStart * 0.85 {
                ambientProbEma += 0.008 * (rawProb - ambientProbEma)
                if rms > 1e-6 {
                    ambientRmsEma += 0.008 * (rms - ambientRmsEma)
                }
                acousticAnalyzer.updateAmbientStats(metrics: metrics, rawSileroProb: rawProb, isSpeechActive: false)
            }
        }

        let currentCount = speechFrames.count

        // 1. Natural pause endpointing (with Auto-VAD v4.0 semantic timing + acoustic gate)
        if trailingSilenceFrames >= hangoverFrames {
            let dropTail = max(0, trailingSilenceFrames - tailKeepFrames)
            let endExclusive = max(0, currentCount - dropTail)
            let quality = evaluateSegmentQuality(
                endExclusive: endExclusive,
                effectiveEnd: effectiveEnd,
                minSpeechFrames: minSpeechFrames,
                useStrictFilter: useStrictFilter,
                chantMode: isChant
            )
            if quality.accepted {
                if autoVad { recordEmittedSegment(segmentFrames: endExclusive, frameMs: frameMs) }
                lastEmittedSpeechConfidence = quality.confidence
                lastEmittedSnrDb = quality.snrDb
                lastSegmentHadOverlapCarryover = false
                events.append(.finalSegment(samples: flattenFrames(from: 0, to: endExclusive), reason: "pause"))
            } else if autoVad && endExclusive >= minSpeechFrames {
                ambientProbEma = min(0.35, ambientProbEma + 0.04)
            }
            setInSpeech(false)
            setSemanticState(.neutral)
            trailingSilenceFrames = 0
            prosodicDipFrames = 0
            utteranceActiveFrames = 0
            utteranceIntraPauseFrames = 0
            framesSinceLastInterim = 0
            framesSinceLastEmission = 0
            clearSpeechBuffers()
            return
        }

        // 2. Prosodic soft-split (rejects 64ms plosive dips; deferred on dangling continuation words)
        let requiredAutoDipFrames: Int
        if isChant && !spokenSub {
            requiredAutoDipFrames = 6
        } else if spokenSub && sem == .completeClause {
            requiredAutoDipFrames = 3
        } else if spokenSub {
            requiredAutoDipFrames = 5
        } else if sem == .completeClause {
            requiredAutoDipFrames = 3
        } else if activePace == .deliberate {
            requiredAutoDipFrames = 5
        } else {
            requiredAutoDipFrames = 4
        }
        let softDipTriggered = autoVad
            ? (trailingSilenceFrames >= requiredAutoDipFrames || prosodicDipFrames >= requiredAutoDipFrames)
            : (trailingSilenceFrames >= softDipFrames)
        let softSplitAllowed = !autoVad || (isChant && !spokenSub) || sem != .danglingContinuation
        if currentCount >= softSplitFrames && softDipTriggered && softSplitAllowed {
            let activeDip = max(trailingSilenceFrames, prosodicDipFrames)
            let dropTail = max(0, activeDip - tailKeepFrames / 2)
            let endExclusive = max(minSpeechFrames, currentCount - dropTail)
            let quality = evaluateSegmentQuality(
                endExclusive: endExclusive,
                effectiveEnd: effectiveEnd,
                minSpeechFrames: minSpeechFrames,
                useStrictFilter: useStrictFilter,
                chantMode: isChant
            )
            if quality.accepted {
                if autoVad { recordEmittedSegment(segmentFrames: endExclusive, frameMs: frameMs) }
                lastEmittedSpeechConfidence = quality.confidence
                lastEmittedSnrDb = quality.snrDb
                lastSegmentHadOverlapCarryover = false
                events.append(.finalSegment(samples: flattenFrames(from: 0, to: endExclusive), reason: "soft_split"))
            }
            keepSuffixAsNextUtterance(from: endExclusive, overlapFrames: 0)
            trailingSilenceFrames = 0
            prosodicDipFrames = 0
            setSemanticState(.neutral)
            framesSinceLastInterim = 0
            return
        }

        // 3. Hard-split within trailing 1.2s window with ~288ms overlap carryover for stitching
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
            let overlapFrames = autoVad ? min(9, max(0, splitExclusive - minSpeechFrames)) : 0
            let quality = evaluateSegmentQuality(
                endExclusive: splitExclusive,
                effectiveEnd: effectiveEnd,
                minSpeechFrames: minSpeechFrames,
                useStrictFilter: useStrictFilter,
                chantMode: isChant
            )
            if quality.accepted {
                if autoVad { recordEmittedSegment(segmentFrames: splitExclusive, frameMs: frameMs) }
                lastEmittedSpeechConfidence = quality.confidence
                lastEmittedSnrDb = quality.snrDb
                lastSegmentHadOverlapCarryover = overlapFrames > 0
                events.append(.finalSegment(samples: flattenFrames(from: 0, to: splitExclusive), reason: "hard_split"))
            } else {
                lastSegmentHadOverlapCarryover = false
            }
            keepSuffixAsNextUtterance(from: splitExclusive, overlapFrames: overlapFrames)
            trailingSilenceFrames = 0
            prosodicDipFrames = 0
            setSemanticState(.neutral)
            framesSinceLastInterim = 0
            return
        }

        // 4. Periodic interim preview snapshot (allows fast ASR ~260ms initial draft & load throttling)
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
            if cooldownOverride >= 1 && cooldownOverride <= 400 {
                effMinInterimFrames = max(minSpeechFrames, Int(260.0 / frameMs))
            } else if cooldownOverride >= 401 && cooldownOverride <= 600 {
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
                    useStrictFilter: useStrictFilter,
                    chantMode: isChant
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
        let isChant = cfg.autoVadProfile == .chant
        let effAutoVad = cfg.autoVadEnabled || isChant
        let frameMs = Double(frameSamples) * 1000.0 / Double(sampleRate)
        let minSpeechFrames = max(1, Int(Double(cfg.minSpeechMs) / frameMs))
        let useStrictFilter = cfg.enableStrictVadFilter || effAutoVad
        let result: SegmenterEvent?
        if inSpeech && speechFrames.count >= minSpeechFrames {
            let effEnd: Float
            if isChant {
                effEnd = Self.chantEndThreshold
            } else if effAutoVad {
                effEnd = resolveAutoEndThreshold(resolveAutoStartThreshold(acousticAnalyzer.classifyRegime(ambientProbEma: ambientProbEma, ambientRmsEma: ambientRmsEma)))
            } else {
                effEnd = cfg.endThreshold
            }
            let quality = evaluateSegmentQuality(
                endExclusive: speechFrames.count,
                effectiveEnd: effEnd,
                minSpeechFrames: minSpeechFrames,
                useStrictFilter: useStrictFilter,
                chantMode: isChant
            )
            if quality.accepted {
                lastEmittedSpeechConfidence = quality.confidence
                lastEmittedSnrDb = quality.snrDb
                lastSegmentHadOverlapCarryover = false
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

    private func keepSuffixAsNextUtterance(from splitExclusive: Int, overlapFrames: Int = 0) {
        let keepFrom = max(0, splitExclusive - max(0, overlapFrames))
        if keepFrom >= speechFrames.count {
            clearSpeechBuffers()
            setInSpeech(false)
            return
        }
        let remFrames = Array(speechFrames[keepFrom...])
        let remProbs = Array(speechFrameProbs[keepFrom...])
        let remRms = Array(speechFrameRms[keepFrom...])
        let remFlat = Array(speechFrameFlatness[keepFrom...])
        let remTonal = Array(speechFrameTonal[keepFrom...])
        let remSnr = Array(speechFrameSnr[keepFrom...])
        let remSpeechBand = Array(speechFrameSpeechBand[keepFrom...])
        let remValid = Array(speechFrameValidSpec[keepFrom...])
        clearSpeechBuffers()
        speechFrames = remFrames
        speechFrameProbs = remProbs
        speechFrameRms = remRms
        speechFrameFlatness = remFlat
        speechFrameTonal = remTonal
        speechFrameSnr = remSnr
        speechFrameSpeechBand = remSpeechBand
        speechFrameValidSpec = remValid
        setInSpeech(true)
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

    public static let chantStartThreshold: Float = 0.42
    public static let chantEndThreshold: Float = 0.25
    public static let chantHangoverMs: Int = 850
    public static let chantSoftSplitMs: Int = 4_500
    public static let chantHardSplitMs: Int = 8_000
    public static let chantSpokenHangoverMs: Int = 440
    public static let chantSpokenSoftSplitMs: Int = 2_800
    public static let chantSpokenHardSplitMs: Int = 5_200
}
