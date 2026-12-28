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
        assertEquals(16, Ct2ModelPack.opusQuickPacks.size)
        assertEquals(6, MarianModelPack.entries.size)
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
                // Tightened VAD interim cadence
                val vad = hub.currentVadConfig()
                assertEquals(650, vad.interimIntervalMs)
                assertEquals(500, vad.minInterimMs)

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
}
