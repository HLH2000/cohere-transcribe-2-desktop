package com.cohere.transcribe.desktop.translate

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.OfflineLanguageDetector as CoreOfflineLanguageDetector
import com.cohere.transcribe.core.TraditionalToSimplifiedMap as CoreTraditionalToSimplifiedMap

/**
 * Desktop facade delegating to the shared `:cohere-asr-core` pure-Kotlin 15-language
 * [CoreOfflineLanguageDetector] and [CoreTraditionalToSimplifiedMap], avoiding duplicated
 * stopword/script tables across Android and Desktop.
 */
object OfflineLanguageDetector {

    data class Detection(
        val baseCode: String,
        val isTraditionalChinese: Boolean = false,
        val confidence: Float = 0.85f
    )

    fun detect(text: String, configuredSource: CohereLanguage): Detection {
        val core = CoreOfflineLanguageDetector.detect(
            text = text,
            configuredSource = configuredSource,
            toTraditionalFn = OpenCcResourceLoader::toTraditional
        )
        return Detection(
            baseCode = core.baseCode,
            isTraditionalChinese = core.isTraditionalChinese,
            confidence = core.confidence
        )
    }

    internal fun detectLatinLanguage(text: String): Detection {
        val core = CoreOfflineLanguageDetector.detectLatinLanguage(text)
        return Detection(
            baseCode = core.baseCode,
            isTraditionalChinese = core.isTraditionalChinese,
            confidence = core.confidence
        )
    }

    internal fun looksTraditionalChinese(text: String): Boolean {
        return CoreOfflineLanguageDetector.looksTraditionalChinese(
            text = text,
            toTraditionalFn = OpenCcResourceLoader::toTraditional
        )
    }
}

object TraditionalToSimplifiedMap {
    fun toSimplified(text: String): String = CoreTraditionalToSimplifiedMap.toSimplified(text)
}
