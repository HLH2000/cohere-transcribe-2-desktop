package com.cohere.transcribe.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class UiLocalizationTest {

    @Test
    fun systemLocaleResolvesAllSupportedLanguages() {
        assertEquals(ResolvedUiLanguage.ZH_TW, AppUiLanguage.SYSTEM.resolve(Locale.TAIWAN))
        assertEquals(ResolvedUiLanguage.ZH_TW, AppUiLanguage.SYSTEM.resolve(Locale.forLanguageTag("zh-HK")))
        assertEquals(ResolvedUiLanguage.ZH_TW, AppUiLanguage.SYSTEM.resolve(Locale.forLanguageTag("zh-Hant")))
        assertEquals(ResolvedUiLanguage.ZH_CN, AppUiLanguage.SYSTEM.resolve(Locale.SIMPLIFIED_CHINESE))
        assertEquals(ResolvedUiLanguage.ZH_CN, AppUiLanguage.SYSTEM.resolve(Locale.forLanguageTag("zh-SG")))
        assertEquals(ResolvedUiLanguage.EN, AppUiLanguage.SYSTEM.resolve(Locale.US))
        assertEquals(ResolvedUiLanguage.JA, AppUiLanguage.SYSTEM.resolve(Locale.JAPAN))
        assertEquals(ResolvedUiLanguage.KO, AppUiLanguage.SYSTEM.resolve(Locale.KOREA))
        assertEquals(ResolvedUiLanguage.EN, AppUiLanguage.SYSTEM.resolve(Locale.FRANCE))
    }

    @Test
    fun explicitLanguageFromCodeRoundTrips() {
        AppUiLanguage.entries.forEach { entry ->
            assertEquals(entry, AppUiLanguage.fromCode(entry.code))
        }
        assertEquals(AppUiLanguage.SYSTEM, AppUiLanguage.fromCode("unknown-lang"))
        assertEquals(ResolvedUiLanguage.JA, AppUiLanguage.JA.resolve(Locale.US))
        assertEquals(ResolvedUiLanguage.EN, AppUiLanguage.EN.resolve(Locale.TAIWAN))
    }

    @Test
    fun allLanguagesProvideCompleteNonBlankLabels() {
        val targetCodes = listOf(
            "zh-TW", "zh-CN", "en", "ja", "ko", "fr", "de", "es", "it", "pt", "nl", "pl", "el", "vi", "ar"
        )
        ResolvedUiLanguage.entries.forEach { lang ->
            val s = AppStrings.forLanguage(lang)
            assertTrue(s.tabLive.isNotBlank())
            assertTrue(s.tabHistory.isNotBlank())
            assertTrue(s.tabSettings.isNotBlank())
            assertTrue(s.startLiveOverlay.isNotBlank())
            assertTrue(s.historySearchPrompt.isNotBlank())
            assertTrue(s.clearHistoryDialogTitle.isNotBlank())
            assertTrue(s.uiLanguageLabel.isNotBlank())
            assertTrue(s.quickStartTitle.isNotBlank())
            assertTrue(s.overlayResetPosition.isNotBlank())

            CohereLanguage.entries.forEach { cohereLang ->
                assertTrue("Blank for $cohereLang in $lang", cohereLang.displayName(lang).isNotBlank())
            }
            TranscriptMode.entries.forEach { mode ->
                assertTrue("Blank for $mode in $lang", mode.displayName(lang).isNotBlank())
            }
            targetCodes.forEach { code ->
                assertTrue("Blank target $code in $lang", LocalizedLanguageNames.targetLanguageName(code, lang).isNotBlank())
            }
            assertTrue(LocalizedLanguageNames.pairLabel("en", "zh-Hant", lang).contains("→"))
        }

        assertNotEquals(
            AppStrings.forLanguage(ResolvedUiLanguage.EN).tabLive,
            AppStrings.forLanguage(ResolvedUiLanguage.ZH_TW).tabLive
        )
        assertNotEquals(
            AppStrings.forLanguage(ResolvedUiLanguage.JA).tabSettings,
            AppStrings.forLanguage(ResolvedUiLanguage.KO).tabSettings
        )
    }
}
