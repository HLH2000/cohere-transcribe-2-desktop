package com.cohere.transcribe.core

/**
 * Shared ASR execution mode across Windows, macOS, Android, and iOS/iPadOS.
 */
enum class AsrExecutionMode(val id: String) {
    /**
     * Cross-stage dual-model mode: SenseVoice-Small delivers instant stabilized drafts & initial
     * committed captions while Cohere Transcribe 2.0 refines finalized utterances asynchronously
     * in-place without blocking the next utterance.
     */
    DUAL_MODEL("dual_model"),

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
