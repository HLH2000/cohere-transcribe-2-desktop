package com.cohere.transcribe.core

/**
 * Shared ASR execution mode across Windows, macOS, Android, and iOS/iPadOS.
 */
enum class AsrExecutionMode(val id: String) {
    /**
     * Cross-stage turbo dual-model mode (recommended default):
     * SenseVoice-Small delivers instant stabilized drafts & initial committed captions while
     * Cohere Transcribe 2.0 refines finalized utterances asynchronously in-place with a
     * low-churn refine gate and Chinese anti-BGM protection.
     */
    DUAL_MODEL("dual_model"),

    /**
     * Language-aware stable dual-model mode (zero post-commit rewrite):
     * SenseVoice-Small drives instant stabilized interim previews while FinalSegment runs once
     * through the empirically best engine per language (SenseVoice for high-confidence ZH/YUE,
     * Cohere Transcribe 2.0 for JA/EN/European languages).
     */
    DUAL_PREVIEW_COHERE_FINAL("dual_preview_cohere_final"),

    /**
     * Ultra-low-latency standalone SenseVoice-Small INT8 mode (5 languages: zh/en/ja/ko/yue).
     */
    FAST_STREAMING("fast_streaming"),

    /**
     * Classic single-model Cohere Transcribe 2.0 precision mode (14 languages).
     */
    COHERE_ONLY("cohere_only");

    companion object {
        fun fromId(raw: String?): AsrExecutionMode {
            val norm = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.id == norm } ?: DUAL_MODEL
        }
    }
}
