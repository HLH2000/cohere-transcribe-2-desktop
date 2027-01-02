package com.cohere.transcribe.desktop

import com.cohere.transcribe.core.ResolvedUiLanguage
import com.cohere.transcribe.desktop.data.DesktopHistoryItem
import com.cohere.transcribe.desktop.data.DesktopHistoryRepository
import com.cohere.transcribe.desktop.data.DesktopPreferences
import com.cohere.transcribe.desktop.model.DesktopGuideEngineId
import com.cohere.transcribe.desktop.model.DesktopModelGuideCatalog
import com.cohere.transcribe.desktop.model.DesktopModelVariant
import com.cohere.transcribe.desktop.model.InputMode
import com.cohere.transcribe.desktop.model.LatencyMeasurement
import com.cohere.transcribe.desktop.service.DesktopEngineHub
import com.cohere.transcribe.desktop.translate.Ct2ModelPack
import com.cohere.transcribe.desktop.translate.DesktopCTranslate2Translator
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.MarianModelPack
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopV3FeaturesTest {

    @Test
    fun defaultsUseOpusMtCt2AndFirstClassEngines() {
        val dir = Files.createTempDirectory("cohere-v3-prefs").toFile()
        try {
            val prefsFile = File(dir, "prefs.json")
            val prefs = DesktopPreferences(prefsFile)
            assertEquals(DesktopTranslatorBackend.CTRANSLATE2, prefs.translatorBackend)
            assertEquals("opus_mt", prefs.ct2PreferredMode)
            assertFalse(prefs.noHistoryMode)
            assertFalse(prefs.onboardingDismissed)

            prefs.noHistoryMode = true
            prefs.onboardingDismissed = true
            val reloaded = DesktopPreferences(prefsFile)
            assertTrue(reloaded.noHistoryMode)
            assertTrue(reloaded.onboardingDismissed)

            val primary = DesktopTranslatorBackend.primaryList()
            assertTrue(primary.contains(DesktopTranslatorBackend.CTRANSLATE2))
            assertTrue(primary.contains(DesktopTranslatorBackend.MARIAN_MT))
            assertTrue(primary.contains(DesktopTranslatorBackend.LOCAL_ONNX))
            assertTrue(primary.contains(DesktopTranslatorBackend.EMBEDDED_GGUF))
            assertTrue(primary.contains(DesktopTranslatorBackend.GOOGLE_DIRECT))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun modelGuideCoversAllAsrAndTranslationEnginesWithLanguages() {
        for (lang in ResolvedUiLanguage.entries) {
            for (asr in DesktopModelVariant.entries) {
                val spec = DesktopModelGuideCatalog.asrGuide(asr, lang)
                assertTrue(spec.title.isNotBlank())
                assertTrue(spec.supportedMainstreamLanguages.isNotBlank())
                assertTrue(spec.expertNote.isNotBlank())
            }
            for (eng in DesktopGuideEngineId.entries) {
                val spec = DesktopModelGuideCatalog.engineGuide(eng, lang)
                assertTrue(spec.title.isNotBlank())
                assertTrue(spec.supportedMainstreamLanguages.isNotBlank())
                assertTrue(spec.expertNote.isNotBlank())
            }
        }
        assertEquals(17, Ct2ModelPack.opusQuickPacks.size)
        assertEquals(8, MarianModelPack.entries.size)
    }

    @Test
    fun noHistoryModeAndClearSemanticsBehaveCorrectly() = runTest {
        val dir = Files.createTempDirectory("cohere-v3-hub").toFile()
        try {
            val prefs = DesktopPreferences(File(dir, "prefs.json"))
            val hub = DesktopEngineHub(
                prefs = prefs,
                historyRepo = DesktopHistoryRepository(File(dir, "hist.json"))
            )
            try {
                // Tuned v3.6.0 VAD defaults
                val vad = hub.currentVadConfig()
                assertEquals(950, vad.interimIntervalMs)
                assertEquals(650, vad.minInterimMs)
                assertEquals(160, vad.preRollMs)

                val micMeasurement = LatencyMeasurement(
                    inputMode = InputMode.MICROPHONE,
                    sourceLabel = "TestMic",
                    audioDurationSec = 1.0,
                    captureOrDecodeLatencyMs = 5L,
                    firstTokenLatencyMs = 15L,
                    asrLatencyMs = 20L,
                    translateLatencyMs = 17L,
                    totalLatencyMs = 42L,
                    rtf = 0.08
                )
                val micItem = DesktopHistoryItem(
                    sourceLangCode = "en",
                    targetLangCode = "zh-TW",
                    transcriptText = "Hello",
                    translatedText = "你好",
                    audioDurationSec = 1.0,
                    inferenceTimeMs = 20L,
                    rtf = 0.08,
                    backendLabel = "OPUS-MT",
                    inputModeId = InputMode.MICROPHONE.id,
                    sourceLabel = "TestMic",
                    totalLatencyMs = 42L
                )
                val sysItem = micItem.copy(
                    id = "sys-1",
                    inputModeId = InputMode.SYSTEM_AUDIO.id,
                    sourceLabel = "TestSys",
                    transcriptText = "Video line",
                    translatedText = "影片台詞"
                )

                // Incognito mode skips history persistence while recording latency stats
                hub.setNoHistoryMode(true)
                assertTrue(hub.noHistoryMode.value)
                assertTrue(hub.liveOverlayState.value.noHistoryMode)
                hub.appendHistoryAndRecordStats(micItem, micMeasurement)
                assertTrue(hub.history.value.isEmpty())
                assertNotNull(hub.micStats.value.latest)

                // Disable incognito and add two categories
                hub.setNoHistoryMode(false)
                hub.appendHistoryAndRecordStats(micItem, micMeasurement)
                hub.appendHistoryAndRecordStats(sysItem, micMeasurement.copy(inputMode = InputMode.SYSTEM_AUDIO))
                assertEquals(2, hub.history.value.size)

                // Local clear wipes live display only (keeps saved history)
                val signalBefore = hub.clearLiveSignal.value
                hub.updateLiveOverlayState { it.copy(latestOriginal = "live", latestTranslated = "即時") }
                hub.clearLiveDisplayOnly()
                assertTrue(hub.liveOverlayState.value.latestOriginal.isEmpty())
                assertEquals(signalBefore, hub.clearLiveSignal.value)
                assertEquals(2, hub.history.value.size)

                // Category clear removes only matching InputMode
                hub.clearHistoryByCategory(InputMode.MICROPHONE)
                assertEquals(1, hub.history.value.size)
                assertEquals(InputMode.SYSTEM_AUDIO.id, hub.history.value.first().inputModeId)

                // Unified clear all wipes BOTH history and live display
                hub.updateLiveOverlayState { it.copy(latestOriginal = "again") }
                val signalBeforeAll = hub.clearLiveSignal.value
                hub.clearHistoryAllIncludingLive()
                assertTrue(hub.history.value.isEmpty())
                assertTrue(hub.liveOverlayState.value.latestOriginal.isEmpty())
                assertEquals(signalBeforeAll + 1L, hub.clearLiveSignal.value)
            } finally {
                hub.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun v31AutoVadOverlayLinesAndSmartAutoConfig() {
        val dir = Files.createTempDirectory("cohere-v31-hub").toFile()
        try {
            val prefsFile = File(dir, "prefs.json")
            val prefs = DesktopPreferences(prefsFile)
            assertTrue(prefs.autoVadEnabled)
            assertEquals(1, prefs.overlayHistoryLines)

            prefs.overlayHistoryLines = 9
            assertEquals(2, prefs.overlayHistoryLines)
            prefs.overlayHistoryLines = -3
            assertEquals(0, prefs.overlayHistoryLines)
            prefs.autoVadEnabled = false
            val reloaded = DesktopPreferences(prefsFile)
            assertFalse(reloaded.autoVadEnabled)
            assertEquals(0, reloaded.overlayHistoryLines)

            val hub = DesktopEngineHub(
                prefs = prefs,
                historyRepo = DesktopHistoryRepository(File(dir, "hist.json"))
            )
            try {
                assertFalse(hub.currentVadConfig().autoVadEnabled)
                val summary = hub.applySmartAutoConfig()
                assertTrue(summary.isNotBlank())
                assertTrue(prefs.autoVadEnabled)
                assertTrue(hub.currentVadConfig().autoVadEnabled)
                assertEquals(DesktopTranslatorBackend.CTRANSLATE2, prefs.translatorBackend)
                assertEquals("opus_mt", prefs.ct2PreferredMode)
                assertEquals(1, prefs.overlayHistoryLines)
            } finally {
                hub.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun v32OverlayVerticalStackAndAudioMeterDecoupling() {
        val line3 = com.cohere.transcribe.desktop.service.LiveSubtitleLine(
            id = "3",
            originalText = "Third sentence",
            translatedText = "第三句",
            latencyMs = 120L,
            rtf = 0.1,
            captureSource = com.cohere.transcribe.desktop.model.LiveCaptureSource.SYSTEM_PLAYBACK,
            reason = "pause"
        )
        val line2 = line3.copy(id = "2", originalText = "Second sentence", translatedText = "第二句")
        val line1 = line3.copy(id = "1", originalText = "First sentence", translatedText = "第一句")

        // 1-line committed mode
        val committedState = com.cohere.transcribe.desktop.service.LiveOverlayState(
            latestOriginal = line3.originalText,
            latestTranslated = line3.translatedText,
            recentLines = listOf(line3, line2, line1)
        )
        val oneLine = com.cohere.transcribe.desktop.ui.resolveOverlayStack(committedState, 0, true, "standby", "paused")
        assertEquals("", oneLine.prev2Text)
        assertEquals("", oneLine.prev1Text)
        assertFalse(oneLine.showDivider)
        assertEquals("Third sentence", oneLine.currentOrig)
        assertEquals("第三句", oneLine.currentTrans)

        // 2-line committed mode
        val twoLine = com.cohere.transcribe.desktop.ui.resolveOverlayStack(committedState, 1, true, "standby", "paused")
        assertEquals("", twoLine.prev2Text)
        assertEquals("Second sentence", twoLine.prev1Orig)
        assertEquals("第二句", twoLine.prev1Text)
        assertTrue(twoLine.showDivider)
        assertEquals("第三句", twoLine.currentTrans)

        // 3-line committed mode (oldest top -> prev1 -> current bottom)
        val threeLine = com.cohere.transcribe.desktop.ui.resolveOverlayStack(committedState, 2, true, "standby", "paused")
        assertEquals("第一句", threeLine.prev2Text)
        assertEquals("第二句", threeLine.prev1Text)
        assertTrue(threeLine.showDivider)
        assertEquals("第三句", threeLine.currentTrans)

        // Interim non-duplication when interimTranslated is empty
        val interimState = committedState.copy(interimOriginal = "Streaming now", interimTranslated = "")
        val interimWithOrig = com.cohere.transcribe.desktop.ui.resolveOverlayStack(interimState, 2, true, "standby", "paused")
        assertTrue(interimWithOrig.isStreaming)
        assertEquals("第三句", interimWithOrig.prev1Text)
        assertEquals("第二句", interimWithOrig.prev2Text)
        assertEquals("Streaming now", interimWithOrig.currentOrig)
        assertEquals("", interimWithOrig.currentTrans)

        val interimNoOrig = com.cohere.transcribe.desktop.ui.resolveOverlayStack(interimState, 2, false, "standby", "paused")
        assertEquals("", interimNoOrig.currentOrig)
        assertEquals("Streaming now", interimNoOrig.currentTrans)

        // AudioMeterState updates must not touch liveOverlayState
        val dir = Files.createTempDirectory("cohere-v32-meter").toFile()
        try {
            val hub = DesktopEngineHub(
                prefs = DesktopPreferences(File(dir, "prefs.json")),
                historyRepo = DesktopHistoryRepository(File(dir, "hist.json"))
            )
            try {
                val beforeLive = hub.liveOverlayState.value
                hub.updateAudioMeterState(
                    com.cohere.transcribe.desktop.service.AudioMeterState(
                        audioLevel = 0.65f,
                        vadSpeechProb = 0.91f,
                        autoVadStatus = "Auto-VAD • Quiet"
                    )
                )
                assertEquals(0.65f, hub.audioMeterState.value.audioLevel, 1e-4f)
                assertEquals(0.91f, hub.audioMeterState.value.vadSpeechProb, 1e-4f)
                assertEquals("Auto-VAD • Quiet", hub.audioMeterState.value.autoVadStatus)
                assertEquals(beforeLive, hub.liveOverlayState.value)
            } finally {
                hub.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun v33FixedOverlayHeightInvarianceAndZhTwForcedConversion() = runTest {
        val h0 = com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(
            clampedHistory = 0, showOriginal = false, fontSizeSp = 20f, hasWarningBanner = false
        )
        val h1 = com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(
            clampedHistory = 1, showOriginal = false, fontSizeSp = 20f, hasWarningBanner = false
        )
        val h2 = com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(
            clampedHistory = 2, showOriginal = false, fontSizeSp = 20f, hasWarningBanner = false
        )
        val h2Orig = com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(
            clampedHistory = 2, showOriginal = true, fontSizeSp = 20f, hasWarningBanner = false
        )
        val h2OrigWarn = com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(
            clampedHistory = 2, showOriginal = true, fontSizeSp = 20f, hasWarningBanner = true
        )
        val h2LargerFont = com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(
            clampedHistory = 2, showOriginal = true, fontSizeSp = 26f, hasWarningBanner = false
        )
        val h0NoAuto = com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(
            clampedHistory = 0, showOriginal = true, fontSizeSp = 20f, hasWarningBanner = false, autoTranslate = false
        )
        assertEquals("Disabling autoTranslate must collapse original slot space", h0, h0NoAuto, 0.001f)
        val h2OrigNoAuto = com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(
            clampedHistory = 2, showOriginal = true, fontSizeSp = 20f, hasWarningBanner = false, autoTranslate = false
        )
        assertEquals("Disabling autoTranslate must collapse prev1+current original slots", h2, h2OrigNoAuto, 0.001f)
        assertTrue("Expected monotonic height across history 0->1->2 ($h0, $h1, $h2)", h0 < h1 && h1 < h2)
        assertTrue("Expected showOriginal to increase height", h2 < h2Orig)
        assertTrue("Expected warning banner to increase height", h2Orig < h2OrigWarn)
        assertTrue("Expected larger font size to increase height", h2Orig < h2LargerFont)
        // Ensure bogus 3-line single-slot inflation is gone (48dp unclipped pill header + 56dp 2-line slot = 104dp <= 108dp)
        assertTrue("Expected compact 1-line ceiling without 3f inflation, got $h0", h0 <= 108f)

        // Strict determinism (zero drift across calls)
        assertEquals(
            h2Orig,
            com.cohere.transcribe.desktop.ui.computeFixedOverlayHeightDp(2, true, 20f, false),
            0.001f
        )

        // ZH_TW must ALWAYS convert to Taiwan Traditional Chinese even if convertChineseToTraditional = false
        val router = com.cohere.transcribe.desktop.translate.DesktopTranslationRouter()
        try {
            val out = router.translate(
                com.cohere.transcribe.desktop.translate.DesktopTranslationRouter.RouteRequest(
                    text = "这 个 软 件 的 视 频 很 流 畅",
                    sourceLanguage = com.cohere.transcribe.core.CohereLanguage.AUTO,
                    targetLanguage = com.cohere.transcribe.desktop.translate.TargetLanguage.ZH_TW,
                    backend = DesktopTranslatorBackend.GOOGLE_DIRECT,
                    convertChineseToTraditional = false
                )
            )
            assertEquals("OpenCC 繁中轉換", out.usedBackendLabel)
            assertEquals("這個軟體的影片很流暢", out.translatedText)
        } finally {
            router.close()
        }
    }

    @Test
    fun v37RoundedClipRectAndDualDefaultPrefs() {
        val rect = com.cohere.transcribe.desktop.platform.NativeWindowBridge.computeRoundedClipRect(
            cardLeft = 10f,
            cardTop = 8f,
            cardRight = 410f,
            cardBottom = 108f,
            rootW = 420f,
            rootH = 120f,
            physW = 840,
            physH = 240,
            cornerRadiusDp = 12f,
            scaleX = 2.0
        )
        assertNotNull(rect)
        assertEquals(20, rect!![0])
        assertEquals(16, rect[1])
        assertEquals(821, rect[2]) // exclusive +1 bound
        assertEquals(217, rect[3]) // exclusive +1 bound
        assertEquals(48, rect[4])  // 12dp * 2 * 2.0 scale

        val invalid = com.cohere.transcribe.desktop.platform.NativeWindowBridge.computeRoundedClipRect(
            0f, 0f, 0f, 0f, 0f, 0f, 0, 0, 12f, 1.0
        )
        assertEquals(null, invalid)

        val dir = Files.createTempDirectory("cohere-v37-prefs").toFile()
        try {
            val prefsFile = File(dir, "prefs.json")
            val prefs = DesktopPreferences(prefsFile)
            assertEquals(com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL, prefs.asrExecutionMode)
            assertEquals(com.cohere.transcribe.core.AutoVadProfile.AUTO, prefs.autoVadProfile)
            prefs.autoVadProfile = com.cohere.transcribe.core.AutoVadProfile.DELIBERATE
            val reloaded = DesktopPreferences(prefsFile)
            assertEquals(com.cohere.transcribe.core.AutoVadProfile.DELIBERATE, reloaded.autoVadProfile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun v38ChantItalianAndLatinRouting() = runTest {
        // MarianMT IT_EN pack exists and is preferred for Italian
        val installedMarian = setOf(MarianModelPack.IT_EN, MarianModelPack.MUL_EN, MarianModelPack.EN_ZH)
        val itRoute = com.cohere.transcribe.desktop.translate.DesktopMarianTranslator.planRoute(
            sourceBase = "it",
            targetBase = "zh",
            targetLanguage = com.cohere.transcribe.desktop.translate.TargetLanguage.ZH_TW,
            installedPacks = installedMarian
        )
        assertTrue(itRoute is com.cohere.transcribe.desktop.translate.MarianRoutePlan.PivotViaEnglish)
        assertEquals(MarianModelPack.IT_EN, (itRoute as com.cohere.transcribe.desktop.translate.MarianRoutePlan.PivotViaEnglish).firstPack)
        assertEquals(MarianModelPack.EN_ZH, itRoute.secondPack)

        // Latin routes via MUL_EN when translating to zh, and rejects Latin as target
        val laRoute = com.cohere.transcribe.desktop.translate.DesktopMarianTranslator.planRoute(
            sourceBase = "la",
            targetBase = "zh",
            targetLanguage = com.cohere.transcribe.desktop.translate.TargetLanguage.ZH_TW,
            installedPacks = installedMarian
        )
        assertTrue(laRoute is com.cohere.transcribe.desktop.translate.MarianRoutePlan.PivotViaEnglish)
        assertEquals(MarianModelPack.MUL_EN, (laRoute as com.cohere.transcribe.desktop.translate.MarianRoutePlan.PivotViaEnglish).firstPack)

        val toLatin = com.cohere.transcribe.desktop.translate.DesktopMarianTranslator.planRoute(
            sourceBase = "en",
            targetBase = "la",
            targetLanguage = com.cohere.transcribe.desktop.translate.TargetLanguage.LA,
            installedPacks = installedMarian
        )
        assertTrue(toLatin is com.cohere.transcribe.desktop.translate.MarianRoutePlan.MissingPacks)
        assertNotNull((toLatin as com.cohere.transcribe.desktop.translate.MarianRoutePlan.MissingPacks).unsupportedReason)

        // CTranslate2 rejects Latin and prioritizes OPUS_TC_BIG_IT_EN -> OPUS_EN_ZH over M2M100_418M under auto
        val installedCt2 = setOf(Ct2ModelPack.OPUS_TC_BIG_IT_EN, Ct2ModelPack.OPUS_EN_ZH, Ct2ModelPack.M2M100_418M)
        val ct2La = DesktopCTranslate2Translator.planRoute("la", "zh", installedCt2, preferredMode = "auto")
        assertTrue(ct2La is com.cohere.transcribe.desktop.translate.Ct2RoutePlan.MissingPacks)
        assertTrue((ct2La as com.cohere.transcribe.desktop.translate.Ct2RoutePlan.MissingPacks).recommendedPacks.isEmpty())

        val ct2It = DesktopCTranslate2Translator.planRoute("it", "zh", installedCt2, preferredMode = "auto")
        assertTrue(ct2It is com.cohere.transcribe.desktop.translate.Ct2RoutePlan.PivotViaEnglish)
        assertEquals(Ct2ModelPack.OPUS_TC_BIG_IT_EN, (ct2It as com.cohere.transcribe.desktop.translate.Ct2RoutePlan.PivotViaEnglish).firstPack)
        assertEquals(Ct2ModelPack.OPUS_EN_ZH, ct2It.secondPack)

        // Tier-1 LiturgicalChantAligner short-circuits offline before external MT dispatch
        val router = com.cohere.transcribe.desktop.translate.DesktopTranslationRouter()
        try {
            val out = router.translate(
                com.cohere.transcribe.desktop.translate.DesktopTranslationRouter.RouteRequest(
                    text = "Kyrie eleison",
                    sourceLanguage = com.cohere.transcribe.core.CohereLanguage.LA,
                    targetLanguage = com.cohere.transcribe.desktop.translate.TargetLanguage.ZH_TW,
                    backend = DesktopTranslatorBackend.CTRANSLATE2,
                    convertChineseToTraditional = true,
                    chantMode = true
                )
            )
            assertEquals("上主，求祢垂憐", out.translatedText)
            assertEquals("la", out.detectedSourceLanguageCode)
        } finally {
            router.close()
        }
    }
}
