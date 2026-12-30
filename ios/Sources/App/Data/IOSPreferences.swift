import Foundation

public enum IOSThemeMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case system = "system"
    case light = "light"
    case dark = "dark"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .system: return "跟隨系統"
        case .light: return "淺色"
        case .dark: return "深色"
        }
    }

    public var iconName: String {
        switch self {
        case .system: return "circle.lefthalf.filled"
        case .light: return "sun.max.fill"
        case .dark: return "moon.fill"
        }
    }

    public func next() -> IOSThemeMode {
        switch self {
        case .dark: return .light
        case .light: return .system
        case .system: return .dark
        }
    }

    public static func fromId(_ id: String) -> IOSThemeMode {
        return allCases.first(where: { $0.rawValue == id }) ?? .dark
    }
}

public enum IOSTranslatorBackend: String, CaseIterable, Identifiable, Codable, Sendable {
    case marianMt = "marian_mt"
    case localQwen = "local_qwen"
    case hybridDirect = "google_direct"
    case appleOffline = "apple_offline"
    case customApi = "custom_api"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .marianMt: return "MarianMT 離線神經翻譯（主力推薦 • 極速免網路）"
        case .localQwen: return "本機 Qwen3.5 離線 LLM（一鍵下載 • 高準確度・較吃算力）"
        case .hybridDirect: return "混合智慧直譯（Google 線上 + MarianMT / Apple 備援）"
        case .appleOffline: return "Apple 原生離線翻譯（iOS 18+ 免網路）"
        case .customApi: return "自訂 OpenAI / Ollama API（選用）"
        }
    }

    public static func fromId(_ id: String) -> IOSTranslatorBackend {
        allCases.first(where: { $0.rawValue == id }) ?? .marianMt
    }
}

public enum PiPSubtitleAspectPreset: String, CaseIterable, Identifiable, Codable, Sendable {
    case ultraSlim = "ultra_slim"
    case slimWide = "slim_wide"
    case standard = "standard"

    public var id: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .ultraSlim: return "超扁長條（1280×104 • 最小遮擋）"
        case .slimWide: return "扁長字幕條（1280×136 • 推薦預設）"
        case .standard: return "標準寬條（1080×168 • 雙行寬裕）"
        }
    }

    public var pixelWidth: Int {
        switch self {
        case .ultraSlim: return 1280
        case .slimWide: return 1280
        case .standard: return 1080
        }
    }

    public var pixelHeight: Int {
        switch self {
        case .ultraSlim: return 104
        case .slimWide: return 136
        case .standard: return 168
        }
    }

    public static func fromId(_ id: String) -> PiPSubtitleAspectPreset {
        allCases.first(where: { $0.rawValue == id }) ?? .slimWide
    }
}

/// UserDefaults-backed persistent preferences matching Android v1.6.0 low-latency defaults.
/// All 4 anti-rewrite / strict filtering toggles default to OFF.
public final class IOSPreferences: ObservableObject {
    private let defaults: UserDefaults

    @Published public var uiLanguage: IOSUiLanguage {
        didSet { defaults.set(uiLanguage.rawValue, forKey: "ui_language") }
    }

    public var resolvedUiLanguage: IOSResolvedLanguage {
        uiLanguage.resolve()
    }

    public var strings: IOSAppStrings {
        IOSAppStrings.forLanguage(resolvedUiLanguage)
    }

    @Published public var selectedModelVariant: IOSModelVariant {
        didSet { defaults.set(selectedModelVariant.rawValue, forKey: "model_variant") }
    }
    @Published public var customModelPath: String {
        didSet { defaults.set(customModelPath, forKey: "custom_model_path") }
    }
    @Published public var sourceLanguage: CohereLanguage {
        didSet { defaults.set(sourceLanguage.rawValue, forKey: "source_lang") }
    }
    @Published public var targetLanguage: TargetLanguage {
        didSet { defaults.set(targetLanguage.rawValue, forKey: "target_lang") }
    }
    @Published public var transcriptMode: TranscriptMode {
        didSet { defaults.set(transcriptMode.rawValue, forKey: "transcript_mode") }
    }
    @Published public var executionProvider: IOSExecutionProvider {
        didSet { defaults.set(executionProvider.rawValue, forKey: "ep_mode") }
    }
    @Published public var numThreads: Int {
        didSet {
            let clamped = min(8, max(1, numThreads))
            if clamped != numThreads { numThreads = clamped; return }
            defaults.set(clamped, forKey: "num_threads")
        }
    }
    @Published public var cpuAllowSpinning: Bool {
        didSet { defaults.set(cpuAllowSpinning, forKey: "cpu_allow_spinning") }
    }
    @Published public var autoTranslate: Bool {
        didSet { defaults.set(autoTranslate, forKey: "auto_translate") }
    }
    @Published public var convertChineseToTraditional: Bool {
        didSet { defaults.set(convertChineseToTraditional, forKey: "zh_to_tw") }
    }
    @Published public var translatorBackend: IOSTranslatorBackend {
        didSet { defaults.set(translatorBackend.rawValue, forKey: "translator_backend") }
    }
    @Published public var selectedQwenVariant: IOSQwenModelVariant {
        didSet { defaults.set(selectedQwenVariant.rawValue, forKey: "qwen_model_variant") }
    }
    @Published public var qwenUseMetal: Bool {
        didSet { defaults.set(qwenUseMetal, forKey: "qwen_use_metal") }
    }
    @Published public var apiEndpoint: String {
        didSet { defaults.set(apiEndpoint, forKey: "api_endpoint") }
    }
    @Published public var apiKey: String {
        didSet { defaults.set(apiKey, forKey: "api_key") }
    }
    @Published public var apiModel: String {
        didSet { defaults.set(apiModel, forKey: "api_model") }
    }

    // Silero VAD v5 low-latency defaults (v1.6.0)
    @Published public var vadThreshold: Float {
        didSet { defaults.set(min(0.75, max(0.25, vadThreshold)), forKey: "vad_threshold") }
    }
    @Published public var vadHangoverMs: Int {
        didSet { defaults.set(min(1000, max(180, vadHangoverMs)), forKey: "vad_hangover_ms") }
    }
    @Published public var vadHardSplitMs: Int {
        didSet { defaults.set(min(9000, max(2500, vadHardSplitMs)), forKey: "vad_hard_split_ms") }
    }
    @Published public var liveInterimEnabled: Bool {
        didSet { defaults.set(liveInterimEnabled, forKey: "live_interim_enabled") }
    }

    // Explicit opt-in anti-rewrite switches (all default OFF)
    @Published public var enableStickyAutoLanguage: Bool {
        didSet { defaults.set(enableStickyAutoLanguage, forKey: "sticky_auto_lang_enabled") }
    }
    @Published public var enableRepetitionGuard: Bool {
        didSet { defaults.set(enableRepetitionGuard, forKey: "repetition_guard_enabled") }
    }
    @Published public var enableTranscriptSanitizer: Bool {
        didSet { defaults.set(enableTranscriptSanitizer, forKey: "transcript_sanitizer_enabled") }
    }
    @Published public var enableStrictVadFilter: Bool {
        didSet { defaults.set(enableStrictVadFilter, forKey: "strict_vad_filter_enabled") }
    }

    // PiP subtitle appearance
    @Published public var pipShowOriginal: Bool {
        didSet { defaults.set(pipShowOriginal, forKey: "pip_show_original") }
    }
    @Published public var pipFontSize: Float {
        didSet { defaults.set(min(30, max(14, pipFontSize)), forKey: "pip_font_size") }
    }
    @Published public var pipAspectPreset: PiPSubtitleAspectPreset {
        didSet { defaults.set(pipAspectPreset.rawValue, forKey: "pip_aspect_preset") }
    }

    // v3.0.0 privacy & onboarding toggles
    @Published public var noHistoryMode: Bool {
        didSet { defaults.set(noHistoryMode, forKey: "no_history_mode") }
    }
    @Published public var onboardingDismissed: Bool {
        didSet { defaults.set(onboardingDismissed, forKey: "onboarding_dismissed") }
    }

    // v3.1.0 Auto-VAD & multi-line animated captions
    @Published public var autoVadEnabled: Bool {
        didSet { defaults.set(autoVadEnabled, forKey: "auto_vad_enabled") }
    }
    @Published public var autoVadProfile: AutoVadProfile {
        didSet { defaults.set(autoVadProfile.rawValue, forKey: "auto_vad_profile") }
    }
    @Published public var overlayHistoryLines: Int {
        didSet {
            let clamped = min(2, max(0, overlayHistoryLines))
            if clamped != overlayHistoryLines { overlayHistoryLines = clamped; return }
            defaults.set(clamped, forKey: "overlay_history_lines")
        }
    }

    // v3.5.0 / v3.7.0 Dual-Model ASR execution mode (default: Turbo Dual) & user glossary
    @Published public var asrExecutionMode: IOSAsrExecutionMode {
        didSet { defaults.set(asrExecutionMode.rawValue, forKey: "asr_execution_mode") }
    }
    @Published public var userGlossaryText: String {
        didSet { defaults.set(userGlossaryText, forKey: "user_glossary_text") }
    }
    // v3.6.0 Light/Dark/System theme mode
    @Published public var themeMode: IOSThemeMode {
        didSet { defaults.set(themeMode.rawValue, forKey: "theme_mode") }
    }

    public init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let defaultThreads = min(6, max(2, ProcessInfo.processInfo.activeProcessorCount))
        self.uiLanguage = IOSUiLanguage.fromCode(defaults.string(forKey: "ui_language") ?? "system")
        self.selectedModelVariant = IOSModelVariant(rawValue: defaults.string(forKey: "model_variant") ?? "") ?? .nanoInt8
        self.customModelPath = defaults.string(forKey: "custom_model_path") ?? ""
        self.sourceLanguage = CohereLanguage.fromCode(defaults.string(forKey: "source_lang") ?? "auto")
        self.targetLanguage = TargetLanguage.fromCode(defaults.string(forKey: "target_lang") ?? "zh-TW")
        self.transcriptMode = TranscriptMode.fromTokenName(defaults.string(forKey: "transcript_mode") ?? "clean")
        self.executionProvider = IOSExecutionProvider(rawValue: defaults.string(forKey: "ep_mode") ?? "") ?? .cpu
        let storedThreads = defaults.object(forKey: "num_threads") as? Int ?? defaultThreads
        self.numThreads = min(8, max(1, storedThreads))
        self.cpuAllowSpinning = defaults.object(forKey: "cpu_allow_spinning") as? Bool ?? false
        self.autoTranslate = defaults.object(forKey: "auto_translate") as? Bool ?? true
        self.convertChineseToTraditional = defaults.object(forKey: "zh_to_tw") as? Bool ?? true
        self.translatorBackend = IOSTranslatorBackend.fromId(defaults.string(forKey: "translator_backend") ?? "marian_mt")
        self.selectedQwenVariant = IOSQwenModelVariant.fromId(defaults.string(forKey: "qwen_model_variant") ?? "qwen3_5_0_8b_q4km")
        self.qwenUseMetal = defaults.object(forKey: "qwen_use_metal") as? Bool ?? true
        self.apiEndpoint = defaults.string(forKey: "api_endpoint") ?? "https://api.openai.com/v1/chat/completions"
        self.apiKey = defaults.string(forKey: "api_key") ?? ""
        self.apiModel = defaults.string(forKey: "api_model") ?? "gpt-4o-mini"
        self.vadThreshold = defaults.object(forKey: "vad_threshold") as? Float ?? 0.45
        self.vadHangoverMs = defaults.object(forKey: "vad_hangover_ms") as? Int ?? 300
        self.vadHardSplitMs = defaults.object(forKey: "vad_hard_split_ms") as? Int ?? 3_800
        self.liveInterimEnabled = defaults.object(forKey: "live_interim_enabled") as? Bool ?? true
        self.enableStickyAutoLanguage = defaults.object(forKey: "sticky_auto_lang_enabled") as? Bool ?? false
        self.enableRepetitionGuard = defaults.object(forKey: "repetition_guard_enabled") as? Bool ?? false
        self.enableTranscriptSanitizer = defaults.object(forKey: "transcript_sanitizer_enabled") as? Bool ?? false
        self.enableStrictVadFilter = defaults.object(forKey: "strict_vad_filter_enabled") as? Bool ?? false
        self.pipShowOriginal = defaults.object(forKey: "pip_show_original") as? Bool ?? true
        self.pipFontSize = defaults.object(forKey: "pip_font_size") as? Float ?? 20
        self.pipAspectPreset = PiPSubtitleAspectPreset.fromId(defaults.string(forKey: "pip_aspect_preset") ?? "slim_wide")
        self.noHistoryMode = defaults.object(forKey: "no_history_mode") as? Bool ?? false
        self.onboardingDismissed = defaults.object(forKey: "onboarding_dismissed") as? Bool ?? false
        self.autoVadEnabled = defaults.object(forKey: "auto_vad_enabled") as? Bool ?? true
        self.autoVadProfile = AutoVadProfile.fromId(defaults.string(forKey: "auto_vad_profile"))
        let storedLines = defaults.object(forKey: "overlay_history_lines") as? Int ?? 1
        self.overlayHistoryLines = min(2, max(0, storedLines))
        self.asrExecutionMode = IOSAsrExecutionMode.fromId(defaults.string(forKey: "asr_execution_mode") ?? "dual_model")
        self.userGlossaryText = defaults.string(forKey: "user_glossary_text") ?? ""
        self.themeMode = IOSThemeMode.fromId(defaults.string(forKey: "theme_mode") ?? "dark")
    }

    public func currentVadConfig() -> VadConfig {
        let endThresh = max(0.15, vadThreshold - 0.17)
        let softMs = max(1_400, min(vadHardSplitMs - 1_000, Int(Double(vadHardSplitMs) * 0.58)))
        return VadConfig(
            startThreshold: vadThreshold,
            endThreshold: endThresh,
            minSpeechStartFrames: 2,
            hangoverSilenceMs: vadHangoverMs,
            minSpeechMs: 260,
            softSplitMs: softMs,
            hardSplitMs: vadHardSplitMs,
            preRollMs: 160,
            interimIntervalMs: 950,
            minInterimMs: 650,
            enableInterim: liveInterimEnabled,
            enableStrictVadFilter: enableStrictVadFilter,
            autoVadEnabled: autoVadEnabled,
            autoVadProfile: autoVadProfile
        )
    }
}
