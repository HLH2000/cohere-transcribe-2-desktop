package com.cohere.transcribe.translator.data

import android.content.Context
import com.cohere.transcribe.core.AppThemeMode
import com.cohere.transcribe.core.AppUiLanguage
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.TranscriptMode
import com.cohere.transcribe.translator.model.CohereModelVariant
import com.cohere.transcribe.translator.model.ExecutionProviderMode
import com.cohere.transcribe.translator.model.LiveCaptureSource
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import com.cohere.transcribe.translator.translate.TargetLanguage
import com.cohere.transcribe.translator.translate.TranslatorBackend

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("cohere_translate_prefs", Context.MODE_PRIVATE)

    init {
        migrateIfNeeded()
    }

    private fun migrateIfNeeded() {
        val schema = prefs.getInt(KEY_PREF_SCHEMA_VERSION, 1)
        if (schema < CURRENT_SCHEMA_VERSION) {
            val editor = prefs.edit()
            if (schema < 3) {
                val curHangover = prefs.getInt(KEY_VAD_HANGOVER_MS, 550)
                if (curHangover == 550 || curHangover == 450) {
                    editor.putInt(KEY_VAD_HANGOVER_MS, 300)
                }
                val curHardSplit = prefs.getInt(KEY_VAD_HARD_SPLIT_MS, 6_500)
                if (curHardSplit == 6_500 || curHardSplit == 5_400) {
                    editor.putInt(KEY_VAD_HARD_SPLIT_MS, 3_800)
                }
                editor.putBoolean(KEY_LIVE_INTERIM, true)
                editor.putBoolean(KEY_STICKY_AUTO_LANG, false)
                editor.putBoolean(KEY_REPETITION_GUARD, false)
                editor.putBoolean(KEY_TRANSCRIPT_SANITIZER, false)
                editor.putBoolean(KEY_STRICT_VAD_FILTER, false)
            }
            if (schema < 4) {
                val curBackend = prefs.getString(KEY_TRANSLATOR_BACKEND, null)
                if (curBackend == null || curBackend == "mlkit_offline") {
                    editor.putString(KEY_TRANSLATOR_BACKEND, TranslatorBackend.BERGAMOT_MARIAN.id)
                }
            }
            if (schema < 5) {
                val curBackend = prefs.getString(KEY_TRANSLATOR_BACKEND, null)
                if (curBackend == null || curBackend == "mlkit_offline") {
                    editor.putString(KEY_TRANSLATOR_BACKEND, TranslatorBackend.BERGAMOT_MARIAN.id)
                }
            }
            editor.putInt(KEY_PREF_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
            editor.apply()
        }
    }

    var selectedModelVariant: CohereModelVariant
        get() = CohereModelVariant.fromId(
            prefs.getString(KEY_MODEL_VARIANT, CohereModelVariant.COHERE_2_NANO_INT8.id).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_MODEL_VARIANT, value.id).apply()

    var sourceLanguage: CohereLanguage
        get() = CohereLanguage.fromCode(
            prefs.getString(KEY_SOURCE_LANG, CohereLanguage.AUTO.code).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_SOURCE_LANG, value.code).apply()

    var targetLanguage: TargetLanguage
        get() = TargetLanguage.fromCode(
            prefs.getString(KEY_TARGET_LANG, TargetLanguage.ZH_TW.code).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_TARGET_LANG, value.code).apply()

    var transcriptMode: TranscriptMode
        get() = TranscriptMode.fromTokenName(
            prefs.getString(KEY_TRANSCRIPT_MODE, TranscriptMode.CLEAN.tokenName).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_TRANSCRIPT_MODE, value.tokenName).apply()

    var executionProvider: ExecutionProviderMode
        get() = ExecutionProviderMode.fromId(
            prefs.getString(KEY_EP_MODE, ExecutionProviderMode.CPU.id).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_EP_MODE, value.id).apply()

    var numThreads: Int
        get() = prefs.getInt(KEY_NUM_THREADS, 4).coerceIn(1, 8)
        set(value) = prefs.edit().putInt(KEY_NUM_THREADS, value.coerceIn(1, 8)).apply()

    var cpuAllowSpinning: Boolean
        get() = prefs.getBoolean(KEY_CPU_ALLOW_SPINNING, false)
        set(value) = prefs.edit().putBoolean(KEY_CPU_ALLOW_SPINNING, value).apply()

    var autoTranslate: Boolean
        get() = prefs.getBoolean(KEY_AUTO_TRANSLATE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_TRANSLATE, value).apply()

    var convertChineseToTraditional: Boolean
        get() = prefs.getBoolean(KEY_ZH_TO_TW, true)
        set(value) = prefs.edit().putBoolean(KEY_ZH_TO_TW, value).apply()

    var translatorBackend: TranslatorBackend
        get() = TranslatorBackend.fromId(
            prefs.getString(KEY_TRANSLATOR_BACKEND, TranslatorBackend.BERGAMOT_MARIAN.id).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_TRANSLATOR_BACKEND, value.id).apply()

    var selectedQwenVariant: QwenLlmModelVariant
        get() = QwenLlmModelVariant.fromId(
            prefs.getString(KEY_QWEN_MODEL_VARIANT, QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M.id).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_QWEN_MODEL_VARIANT, value.id).apply()

    var apiEndpoint: String
        get() = prefs.getString(KEY_API_ENDPOINT, "https://api.openai.com/v1/chat/completions").orEmpty()
        set(value) = prefs.edit().putString(KEY_API_ENDPOINT, value).apply()

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_API_KEY, value).apply()

    var apiModel: String
        get() = prefs.getString(KEY_API_MODEL, "gpt-4o-mini").orEmpty()
        set(value) = prefs.edit().putString(KEY_API_MODEL, value).apply()

    // Silero VAD v5 & Live Floating Subtitle preferences
    var vadThreshold: Float
        get() = prefs.getFloat(KEY_VAD_THRESHOLD, 0.45f).coerceIn(0.25f, 0.75f)
        set(value) = prefs.edit().putFloat(KEY_VAD_THRESHOLD, value.coerceIn(0.25f, 0.75f)).apply()

    var vadHangoverMs: Int
        get() = prefs.getInt(KEY_VAD_HANGOVER_MS, 300).coerceIn(180, 1_000)
        set(value) = prefs.edit().putInt(KEY_VAD_HANGOVER_MS, value.coerceIn(180, 1_000)).apply()

    var vadHardSplitMs: Int
        get() = prefs.getInt(KEY_VAD_HARD_SPLIT_MS, 3_800).coerceIn(2_500, 9_000)
        set(value) = prefs.edit().putInt(KEY_VAD_HARD_SPLIT_MS, value.coerceIn(2_500, 9_000)).apply()

    var liveInterimEnabled: Boolean
        get() = prefs.getBoolean(KEY_LIVE_INTERIM, true)
        set(value) = prefs.edit().putBoolean(KEY_LIVE_INTERIM, value).apply()

    // Explicit opt-in toggles for anti-rewrite / anti-error filters (all default OFF)
    var enableStickyAutoLanguage: Boolean
        get() = prefs.getBoolean(KEY_STICKY_AUTO_LANG, false)
        set(value) = prefs.edit().putBoolean(KEY_STICKY_AUTO_LANG, value).apply()

    var enableRepetitionGuard: Boolean
        get() = prefs.getBoolean(KEY_REPETITION_GUARD, false)
        set(value) = prefs.edit().putBoolean(KEY_REPETITION_GUARD, value).apply()

    var enableTranscriptSanitizer: Boolean
        get() = prefs.getBoolean(KEY_TRANSCRIPT_SANITIZER, false)
        set(value) = prefs.edit().putBoolean(KEY_TRANSCRIPT_SANITIZER, value).apply()

    var enableStrictVadFilter: Boolean
        get() = prefs.getBoolean(KEY_STRICT_VAD_FILTER, false)
        set(value) = prefs.edit().putBoolean(KEY_STRICT_VAD_FILTER, value).apply()

    var liveCaptureSource: LiveCaptureSource
        get() = LiveCaptureSource.fromId(
            prefs.getString(KEY_LIVE_CAPTURE_SOURCE, LiveCaptureSource.SYSTEM_PLAYBACK.id).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_LIVE_CAPTURE_SOURCE, value.id).apply()

    var overlayShowOriginal: Boolean
        get() = prefs.getBoolean(KEY_OVERLAY_SHOW_ORIG, true)
        set(value) = prefs.edit().putBoolean(KEY_OVERLAY_SHOW_ORIG, value).apply()

    var uiLanguage: AppUiLanguage
        get() = AppUiLanguage.fromCode(
            prefs.getString(KEY_UI_LANGUAGE, AppUiLanguage.SYSTEM.code).orEmpty()
        )
        set(value) = prefs.edit().putString(KEY_UI_LANGUAGE, value.code).apply()

    var overlayFontSizeSp: Float
        get() = prefs.getFloat(KEY_OVERLAY_FONT_SIZE, 18f).coerceIn(14f, 24f)
        set(value) = prefs.edit().putFloat(KEY_OVERLAY_FONT_SIZE, value.coerceIn(14f, 24f)).apply()

    var noHistoryMode: Boolean
        get() = prefs.getBoolean(KEY_NO_HISTORY_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_NO_HISTORY_MODE, value).apply()

    var onboardingDismissed: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DISMISSED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_DISMISSED, value).apply()

    var autoVadEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_VAD_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_VAD_ENABLED, value).apply()

    var overlayHistoryLines: Int
        get() = prefs.getInt(KEY_OVERLAY_HISTORY_LINES, 1).coerceIn(0, 2)
        set(value) = prefs.edit().putInt(KEY_OVERLAY_HISTORY_LINES, value.coerceIn(0, 2)).apply()

    var asrExecutionMode: com.cohere.transcribe.core.AsrExecutionMode
        get() = com.cohere.transcribe.core.AsrExecutionMode.fromId(
            prefs.getString("asr_execution_mode", com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL.id)
        )
        set(value) = prefs.edit().putString("asr_execution_mode", value.id).apply()

    var autoVadProfile: com.cohere.transcribe.core.AutoVadProfile
        get() = com.cohere.transcribe.core.AutoVadProfile.fromId(
            prefs.getString(KEY_AUTO_VAD_PROFILE, com.cohere.transcribe.core.AutoVadProfile.AUTO.id)
        )
        set(value) = prefs.edit().putString(KEY_AUTO_VAD_PROFILE, value.id).apply()

    var userGlossaryText: String
        get() = prefs.getString(KEY_USER_GLOSSARY_TEXT, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_USER_GLOSSARY_TEXT, value).apply()

    var themeMode: AppThemeMode
        get() = AppThemeMode.fromId(
            prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.id),
            default = AppThemeMode.SYSTEM
        )
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value.id).apply()

    companion object {
        private const val CURRENT_SCHEMA_VERSION = 5
        private const val KEY_PREF_SCHEMA_VERSION = "pref_schema_version"
        private const val KEY_UI_LANGUAGE = "ui_language"
        private const val KEY_MODEL_VARIANT = "model_variant"
        private const val KEY_SOURCE_LANG = "source_lang"
        private const val KEY_TARGET_LANG = "target_lang"
        private const val KEY_TRANSCRIPT_MODE = "transcript_mode"
        private const val KEY_EP_MODE = "ep_mode"
        private const val KEY_NUM_THREADS = "num_threads"
        private const val KEY_CPU_ALLOW_SPINNING = "cpu_allow_spinning"
        private const val KEY_AUTO_TRANSLATE = "auto_translate"
        private const val KEY_ZH_TO_TW = "zh_to_tw"
        private const val KEY_TRANSLATOR_BACKEND = "translator_backend"
        private const val KEY_QWEN_MODEL_VARIANT = "qwen_model_variant"
        private const val KEY_API_ENDPOINT = "api_endpoint"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_API_MODEL = "api_model"
        private const val KEY_VAD_THRESHOLD = "vad_threshold"
        private const val KEY_VAD_HANGOVER_MS = "vad_hangover_ms"
        private const val KEY_VAD_HARD_SPLIT_MS = "vad_hard_split_ms"
        private const val KEY_LIVE_INTERIM = "live_interim_enabled"
        private const val KEY_STICKY_AUTO_LANG = "sticky_auto_lang_enabled"
        private const val KEY_REPETITION_GUARD = "repetition_guard_enabled"
        private const val KEY_TRANSCRIPT_SANITIZER = "transcript_sanitizer_enabled"
        private const val KEY_STRICT_VAD_FILTER = "strict_vad_filter_enabled"
        private const val KEY_LIVE_CAPTURE_SOURCE = "live_capture_source"
        private const val KEY_OVERLAY_SHOW_ORIG = "overlay_show_original"
        private const val KEY_OVERLAY_FONT_SIZE = "overlay_font_size_sp"
        private const val KEY_NO_HISTORY_MODE = "no_history_mode"
        private const val KEY_ONBOARDING_DISMISSED = "onboarding_dismissed"
        private const val KEY_AUTO_VAD_ENABLED = "auto_vad_enabled"
        private const val KEY_AUTO_VAD_PROFILE = "auto_vad_profile"
        private const val KEY_OVERLAY_HISTORY_LINES = "overlay_history_lines"
        private const val KEY_USER_GLOSSARY_TEXT = "user_glossary_text"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
