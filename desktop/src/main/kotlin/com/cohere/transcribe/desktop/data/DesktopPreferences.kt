package com.cohere.transcribe.desktop.data

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.TranscriptMode
import com.cohere.transcribe.desktop.model.DesktopExecutionProvider
import com.cohere.transcribe.desktop.model.DesktopModelVariant
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.LocalLlmServiceDetector
import com.cohere.transcribe.desktop.translate.LocalTranslationModelVariant
import com.cohere.transcribe.desktop.translate.TargetLanguage
import org.json.JSONObject
import java.io.File

/**
 * JSON-backed persistent desktop preferences matching Android v1.6.0 defaults.
 * All anti-rewrite / strict filtering toggles default to OFF so latency stays minimal.
 */
class DesktopPreferences(
    private val file: File = File(DesktopPlatform.appDataDir, "preferences.json")
) {
    private val lock = Any()
    private val store: JSONObject = loadInternal()

    private fun loadInternal(): JSONObject {
        if (!file.isFile) return JSONObject()
        return runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun saveInternal() {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(store.toString(2), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(store.toString(2), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun getString(key: String, default: String): String = synchronized(lock) {
        if (store.has(key) && !store.isNull(key)) store.optString(key, default) else default
    }

    private fun putString(key: String, value: String) = synchronized(lock) {
        store.put(key, value)
        saveInternal()
    }

    private fun getInt(key: String, default: Int): Int = synchronized(lock) {
        if (store.has(key) && !store.isNull(key)) store.optInt(key, default) else default
    }

    private fun putInt(key: String, value: Int) = synchronized(lock) {
        store.put(key, value)
        saveInternal()
    }

    private fun getFloat(key: String, default: Float): Float = synchronized(lock) {
        if (store.has(key) && !store.isNull(key)) store.optDouble(key, default.toDouble()).toFloat() else default
    }

    private fun putFloat(key: String, value: Float) = synchronized(lock) {
        store.put(key, value.toDouble())
        saveInternal()
    }

    private fun getBoolean(key: String, default: Boolean): Boolean = synchronized(lock) {
        if (store.has(key) && !store.isNull(key)) store.optBoolean(key, default) else default
    }

    private fun putBoolean(key: String, value: Boolean) = synchronized(lock) {
        store.put(key, value)
        saveInternal()
    }

    var selectedModelVariant: DesktopModelVariant
        get() = DesktopModelVariant.fromId(getString("model_variant", DesktopModelVariant.COHERE_2_NANO_INT8.id))
        set(value) = putString("model_variant", value.id)

    var customModelDir: String
        get() = getString("custom_model_dir", "")
        set(value) = putString("custom_model_dir", value)

    var sourceLanguage: CohereLanguage
        get() = CohereLanguage.fromCode(getString("source_lang", CohereLanguage.AUTO.code))
        set(value) = putString("source_lang", value.code)

    var targetLanguage: TargetLanguage
        get() = TargetLanguage.fromCode(getString("target_lang", TargetLanguage.ZH_TW.code))
        set(value) = putString("target_lang", value.code)

    var transcriptMode: TranscriptMode
        get() = TranscriptMode.fromTokenName(getString("transcript_mode", TranscriptMode.CLEAN.tokenName))
        set(value) = putString("transcript_mode", value.tokenName)

    var executionProvider: DesktopExecutionProvider
        get() = DesktopExecutionProvider.fromId(getString("ep_mode", DesktopExecutionProvider.CPU.id))
        set(value) = putString("ep_mode", value.id)

    var preferredGpuAdapterKey: String
        get() = getString("preferred_gpu_adapter_key", "auto").ifBlank { "auto" }
        set(value) = putString("preferred_gpu_adapter_key", value.ifBlank { "auto" })

    var preferredCudaMajor: Int
        get() = getInt("preferred_cuda_major", 0).let { if (it == 12 || it == 13) it else 0 }
        set(value) = putInt("preferred_cuda_major", if (value == 12 || value == 13) value else 0)

    var numThreads: Int
        get() = getInt("num_threads", DesktopPlatform.cpuCores.coerceIn(4, 8)).coerceIn(1, 16)
        set(value) = putInt("num_threads", value.coerceIn(1, 16))

    var cpuAllowSpinning: Boolean
        get() = getBoolean("cpu_allow_spinning", false)
        set(value) = putBoolean("cpu_allow_spinning", value)

    var autoTranslate: Boolean
        get() = getBoolean("auto_translate", true)
        set(value) = putBoolean("auto_translate", value)

    var convertChineseToTraditional: Boolean
        get() = getBoolean("zh_to_tw", true)
        set(value) = putBoolean("zh_to_tw", value)

    var translatorBackend: DesktopTranslatorBackend
        get() = DesktopTranslatorBackend.fromId(getString("translator_backend", DesktopTranslatorBackend.CTRANSLATE2.id))
        set(value) = putString("translator_backend", value.id)

    var selectedGgufModelVariant: com.cohere.transcribe.desktop.translate.EmbeddedGgufModelVariant
        get() = com.cohere.transcribe.desktop.translate.EmbeddedGgufModelVariant.fromId(
            getString("gguf_model_variant", com.cohere.transcribe.desktop.translate.EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M.id)
        )
        set(value) = putString("gguf_model_variant", value.id)

    var customGgufModelPath: String
        get() = getString("custom_gguf_model_path", "")
        set(value) = putString("custom_gguf_model_path", value)

    var ggufUseGpu: Boolean
        get() = getBoolean("gguf_use_gpu", true)
        set(value) = putBoolean("gguf_use_gpu", value)

    var ct2PreferredMode: String
        get() = getString("ct2_preferred_mode", "opus_mt").takeIf { it in setOf("auto", "m2m100", "opus_mt") } ?: "opus_mt"
        set(value) = putString("ct2_preferred_mode", if (value in setOf("auto", "m2m100", "opus_mt")) value else "opus_mt")

    var customCt2ModelDir: String
        get() = getString("custom_ct2_model_dir", "")
        set(value) = putString("custom_ct2_model_dir", value)

    var autoUnloadIdleMinutes: Int
        get() = getInt("auto_unload_idle_minutes", 3).let { if (it in setOf(0, 1, 3, 5, 10)) it else 3 }
        set(value) = putInt("auto_unload_idle_minutes", if (value in setOf(0, 1, 3, 5, 10)) value else 3)

    var apiEndpoint: String
        get() = getString("api_endpoint", "https://api.openai.com/v1/chat/completions")
        set(value) = putString("api_endpoint", value)

    var apiKey: String
        get() = getString("api_key", "")
        set(value) = putString("api_key", value)

    var apiModel: String
        get() = getString("api_model", "gpt-4o-mini")
        set(value) = putString("api_model", value)

    var selectedTranslationModelVariant: LocalTranslationModelVariant
        get() = LocalTranslationModelVariant.fromId(
            getString("translation_model_variant", LocalTranslationModelVariant.NLLB_200_DISTILLED_600M_INT8.id)
        )
        set(value) = putString("translation_model_variant", value.id)

    var customTranslationModelDir: String
        get() = getString("custom_translation_model_dir", "")
        set(value) = putString("custom_translation_model_dir", value)

    var localLlmEndpoint: String
        get() = getString("local_llm_endpoint", LocalLlmServiceDetector.OLLAMA_CHAT_URL)
        set(value) = putString("local_llm_endpoint", value.ifBlank { LocalLlmServiceDetector.OLLAMA_CHAT_URL })

    var localLlmModel: String
        get() = getString("local_llm_model", "")
        set(value) = putString("local_llm_model", value)

    // Silero VAD v5 & live subtitle settings (v1.6.0 low-latency defaults)
    var vadThreshold: Float
        get() = getFloat("vad_threshold", 0.45f).coerceIn(0.25f, 0.75f)
        set(value) = putFloat("vad_threshold", value.coerceIn(0.25f, 0.75f))

    var vadHangoverMs: Int
        get() = getInt("vad_hangover_ms", 300).coerceIn(180, 1_000)
        set(value) = putInt("vad_hangover_ms", value.coerceIn(180, 1_000))

    var vadHardSplitMs: Int
        get() = getInt("vad_hard_split_ms", 3_800).coerceIn(2_500, 9_000)
        set(value) = putInt("vad_hard_split_ms", value.coerceIn(2_500, 9_000))

    var liveInterimEnabled: Boolean
        get() = getBoolean("live_interim_enabled", true)
        set(value) = putBoolean("live_interim_enabled", value)

    // Explicit opt-in anti-rewrite switches (all default OFF)
    var enableStickyAutoLanguage: Boolean
        get() = getBoolean("sticky_auto_lang_enabled", false)
        set(value) = putBoolean("sticky_auto_lang_enabled", value)

    var enableRepetitionGuard: Boolean
        get() = getBoolean("repetition_guard_enabled", false)
        set(value) = putBoolean("repetition_guard_enabled", value)

    var enableTranscriptSanitizer: Boolean
        get() = getBoolean("transcript_sanitizer_enabled", false)
        set(value) = putBoolean("transcript_sanitizer_enabled", value)

    var enableStrictVadFilter: Boolean
        get() = getBoolean("strict_vad_filter_enabled", false)
        set(value) = putBoolean("strict_vad_filter_enabled", value)

    var liveCaptureSource: LiveCaptureSource
        get() = LiveCaptureSource.fromId(getString("live_capture_source", LiveCaptureSource.SYSTEM_PLAYBACK.id))
        set(value) = putString("live_capture_source", value.id)

    var preferredOutputDeviceId: String
        get() = getString("preferred_output_device_id", "default")
        set(value) = putString("preferred_output_device_id", value.ifBlank { "default" })

    var preferredInputDeviceId: String
        get() = getString("preferred_input_device_id", "default")
        set(value) = putString("preferred_input_device_id", value.ifBlank { "default" })

    var overlayShowOriginal: Boolean
        get() = getBoolean("overlay_show_original", true)
        set(value) = putBoolean("overlay_show_original", value)

    var overlayFontSizeSp: Float
        get() = getFloat("overlay_font_size_sp", 20f).coerceIn(14f, 34f)
        set(value) = putFloat("overlay_font_size_sp", value.coerceIn(14f, 34f))

    var overlayClickThrough: Boolean
        get() = getBoolean("overlay_click_through", false)
        set(value) = putBoolean("overlay_click_through", value)

    var uiLanguage: com.cohere.transcribe.core.AppUiLanguage
        get() = com.cohere.transcribe.core.AppUiLanguage.fromCode(
            getString("ui_language", com.cohere.transcribe.core.AppUiLanguage.SYSTEM.code)
        )
        set(value) = putString("ui_language", value.code)

    var overlayWidthPreset: String
        get() = getString("overlay_width_preset", "wide").takeIf { it in setOf("compact", "wide", "ultra_wide") } ?: "wide"
        set(value) = putString("overlay_width_preset", if (value in setOf("compact", "wide", "ultra_wide")) value else "wide")

    var overlayPosX: Int
        get() = getInt("overlay_pos_x", -1)
        set(value) = putInt("overlay_pos_x", value)

    var overlayPosY: Int
        get() = getInt("overlay_pos_y", -1)
        set(value) = putInt("overlay_pos_y", value)

    var noHistoryMode: Boolean
        get() = getBoolean("no_history_mode", false)
        set(value) = putBoolean("no_history_mode", value)

    var onboardingDismissed: Boolean
        get() = getBoolean("onboarding_dismissed", false)
        set(value) = putBoolean("onboarding_dismissed", value)

    var autoVadEnabled: Boolean
        get() = getBoolean("auto_vad_enabled", true)
        set(value) = putBoolean("auto_vad_enabled", value)

    var overlayHistoryLines: Int
        get() = getInt("overlay_history_lines", 1).coerceIn(0, 2)
        set(value) = putInt("overlay_history_lines", value.coerceIn(0, 2))

    var asrExecutionMode: com.cohere.transcribe.core.AsrExecutionMode
        get() = com.cohere.transcribe.core.AsrExecutionMode.fromId(
            getString("asr_execution_mode", com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL.id)
        )
        set(value) = putString("asr_execution_mode", value.id)

    var autoVadProfile: com.cohere.transcribe.core.AutoVadProfile
        get() = com.cohere.transcribe.core.AutoVadProfile.fromId(
            getString("auto_vad_profile", com.cohere.transcribe.core.AutoVadProfile.AUTO.id)
        )
        set(value) = putString("auto_vad_profile", value.id)

    var userGlossaryText: String
        get() = getString("user_glossary_text", "")
        set(value) = putString("user_glossary_text", value)

    var themeMode: com.cohere.transcribe.core.AppThemeMode
        get() = com.cohere.transcribe.core.AppThemeMode.fromId(
            getString("theme_mode", com.cohere.transcribe.core.AppThemeMode.DARK.id),
            default = com.cohere.transcribe.core.AppThemeMode.DARK
        )
        set(value) = putString("theme_mode", value.id)
}
