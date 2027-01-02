package com.cohere.transcribe.core

/**
 * Languages supported by Cohere Transcribe 2.0 (14 spoken languages + auto detection via <|unklang|>).
 */
enum class CohereLanguage(
    val code: String,
    val displayNameZh: String,
    val displayNameEn: String,
    val bcp47: String
) {
    AUTO("auto", "自動偵測", "Auto", "und"),
    ZH("zh", "中文 (國語/普通話)", "Chinese", "zh"),
    EN("en", "英文", "English", "en"),
    JA("ja", "日文", "Japanese", "ja"),
    KO("ko", "韓文", "Korean", "ko"),
    FR("fr", "法文", "French", "fr"),
    DE("de", "德文", "German", "de"),
    ES("es", "西班牙文", "Spanish", "es"),
    IT("it", "義大利文", "Italian", "it"),
    LA("la", "拉丁文（聖歌/古典）", "Latin (Chant/Classical)", "la"),
    PT("pt", "葡萄牙文", "Portuguese", "pt"),
    NL("nl", "荷蘭文", "Dutch", "nl"),
    PL("pl", "波蘭文", "Polish", "pl"),
    EL("el", "希臘文", "Greek", "el"),
    VI("vi", "越南文", "Vietnamese", "vi"),
    AR("ar", "阿拉伯文", "Arabic", "ar");

    companion object {
        fun fromCode(code: String): CohereLanguage {
            val normalized = code.lowercase().trim()
            return entries.firstOrNull { it.code == normalized } ?: AUTO
        }
    }
}

/**
 * Transcript style supported by Cohere Transcribe 2.0's prompt template.
 */
enum class TranscriptMode(
    val tokenName: String,
    val displayNameZh: String
) {
    CLEAN("clean", "精簡模式"),
    VERBATIM("verbatim", "逐字模式");

    companion object {
        fun fromTokenName(name: String): TranscriptMode {
            return entries.firstOrNull { it.tokenName.equals(name, ignoreCase = true) } ?: CLEAN
        }
    }
}
