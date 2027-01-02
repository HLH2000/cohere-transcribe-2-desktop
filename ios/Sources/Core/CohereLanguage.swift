import Foundation

/// Languages supported by Cohere Transcribe 2.0 (14 spoken languages + auto detection via `<|unklang|>`).
public enum CohereLanguage: String, CaseIterable, Identifiable, Codable, Sendable {
    case auto = "auto"
    case zh = "zh"
    case en = "en"
    case ja = "ja"
    case ko = "ko"
    case fr = "fr"
    case de = "de"
    case es = "es"
    case it = "it"
    case la = "la"
    case pt = "pt"
    case nl = "nl"
    case pl = "pl"
    case el = "el"
    case vi = "vi"
    case ar = "ar"

    public var id: String { rawValue }
    public var code: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .auto: return "自動偵測"
        case .zh: return "中文 (國語/普通話)"
        case .en: return "英文"
        case .ja: return "日文"
        case .ko: return "韓文"
        case .fr: return "法文"
        case .de: return "德文"
        case .es: return "西班牙文"
        case .it: return "義大利文"
        case .la: return "拉丁文（聖歌/古典）"
        case .pt: return "葡萄牙文"
        case .nl: return "荷蘭文"
        case .pl: return "波蘭文"
        case .el: return "希臘文"
        case .vi: return "越南文"
        case .ar: return "阿拉伯文"
        }
    }

    public var displayNameEn: String {
        switch self {
        case .auto: return "Auto"
        case .zh: return "Chinese"
        case .en: return "English"
        case .ja: return "Japanese"
        case .ko: return "Korean"
        case .fr: return "French"
        case .de: return "German"
        case .es: return "Spanish"
        case .it: return "Italian"
        case .la: return "Latin (Chant/Classical)"
        case .pt: return "Portuguese"
        case .nl: return "Dutch"
        case .pl: return "Polish"
        case .el: return "Greek"
        case .vi: return "Vietnamese"
        case .ar: return "Arabic"
        }
    }

    public var bcp47: String {
        self == .auto ? "und" : rawValue
    }

    public static func fromCode(_ code: String) -> CohereLanguage {
        let normalized = code.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        return allCases.first(where: { $0.rawValue == normalized }) ?? .auto
    }
}

/// Transcript style supported by Cohere Transcribe 2.0's prompt template.
public enum TranscriptMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case clean = "clean"
    case verbatim = "verbatim"

    public var id: String { rawValue }
    public var tokenName: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .clean: return "精簡模式"
        case .verbatim: return "逐字模式"
        }
    }

    public static func fromTokenName(_ name: String) -> TranscriptMode {
        let normalized = name.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        return allCases.first(where: { $0.rawValue == normalized }) ?? .clean
    }
}

/// Target translation languages supported across Google Direct, Apple Translation (iOS 18+), and custom APIs.
public enum TargetLanguage: String, CaseIterable, Identifiable, Codable, Sendable {
    case zhTW = "zh-TW"
    case zhCN = "zh-CN"
    case en = "en"
    case ja = "ja"
    case ko = "ko"
    case fr = "fr"
    case de = "de"
    case es = "es"
    case it = "it"
    case la = "la"
    case pt = "pt"
    case nl = "nl"
    case pl = "pl"
    case el = "el"
    case vi = "vi"
    case ar = "ar"

    public var id: String { rawValue }
    public var code: String { rawValue }

    public var displayNameZh: String {
        switch self {
        case .zhTW: return "繁體中文 (台灣)"
        case .zhCN: return "簡體中文"
        case .en: return "英文"
        case .ja: return "日文"
        case .ko: return "韓文"
        case .fr: return "法文"
        case .de: return "德文"
        case .es: return "西班牙文"
        case .it: return "義大利文"
        case .la: return "拉丁文"
        case .pt: return "葡萄牙文"
        case .nl: return "荷蘭文"
        case .pl: return "波蘭文"
        case .el: return "希臘文"
        case .vi: return "越南文"
        case .ar: return "阿拉伯文"
        }
    }

    public var appleLocaleIdentifier: String {
        switch self {
        case .zhTW: return "zh-Hant-TW"
        case .zhCN: return "zh-Hans"
        default: return rawValue
        }
    }

    public static func fromCode(_ code: String) -> TargetLanguage {
        let norm = code.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return allCases.first(where: { $0.rawValue.lowercased() == norm }) ?? .zhTW
    }
}
