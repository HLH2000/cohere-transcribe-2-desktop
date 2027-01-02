package com.cohere.transcribe.translator

import com.cohere.transcribe.core.AppStrings
import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ResolvedUiLanguage
import com.cohere.transcribe.translator.data.HistoryItem
import com.cohere.transcribe.translator.data.HistoryRepository
import com.cohere.transcribe.translator.model.CohereModelVariant
import com.cohere.transcribe.translator.model.ExecutionProviderMode
import com.cohere.transcribe.translator.model.InputMode
import com.cohere.transcribe.translator.model.LatencyFormatter
import com.cohere.transcribe.translator.model.LatencyMeasurement
import com.cohere.transcribe.translator.model.LiveCaptureSource
import com.cohere.transcribe.translator.model.ModeLatencyStats
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import com.cohere.transcribe.translator.model.description
import com.cohere.transcribe.translator.model.displayName
import com.cohere.transcribe.translator.model.shortBadge
import com.cohere.transcribe.translator.model.subtitle
import com.cohere.transcribe.translator.translate.BergamotLanguageRouter
import com.cohere.transcribe.translator.translate.TargetLanguage
import com.cohere.transcribe.translator.translate.TranslatorBackend
import com.cohere.transcribe.translator.translate.displayName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUnitTest {

    @Test
    fun targetLanguages_coverAll14CohereLanguagesPlusZhTwAndZhCn() {
        val cohereMapped = TargetLanguage.entries.map { it.toCohereLanguage() }.toSet()
        val expected = CohereLanguage.entries.filter { it != CohereLanguage.AUTO }.toSet()
        assertEquals(expected, cohereMapped)
        assertEquals(TargetLanguage.ZH_TW, TargetLanguage.fromCode("zh-TW"))
        assertEquals(TargetLanguage.ZH_CN, TargetLanguage.fromCode("zh-CN"))
    }

    @Test
    fun modelCatalog_hasValidNanoAndFullDownloadSpecs() {
        val nano = CohereModelVariant.COHERE_2_NANO_INT8
        val full = CohereModelVariant.COHERE_2_FULL_INT8
        assertTrue(nano.isBuiltInDownload)
        assertTrue(full.isBuiltInDownload)
        assertEquals(3, nano.files.size)
        assertEquals(4, full.files.size)
        assertTrue(full.files.any { it.fileName == "encoder.int8.weights" })
        assertTrue(nano.files.all { it.url.startsWith("https://") })
        assertTrue(full.files.all { it.url.startsWith("https://") })
        assertEquals(ExecutionProviderMode.CPU, ExecutionProviderMode.fromId("unknown"))
        assertEquals(TranslatorBackend.BERGAMOT_MARIAN, TranslatorBackend.fromId("unknown"))
        assertEquals(TranslatorBackend.BERGAMOT_MARIAN, TranslatorBackend.fromId("bergamot_marian"))
        assertEquals(TranslatorBackend.BERGAMOT_MARIAN, TranslatorBackend.fromId("mlkit_offline"))
        assertEquals(TranslatorBackend.HYBRID_DIRECT, TranslatorBackend.fromId("hybrid_direct"))
        assertEquals(TranslatorBackend.LOCAL_QWEN, TranslatorBackend.fromId("local_qwen"))
        assertEquals(TranslatorBackend.CUSTOM_API, TranslatorBackend.fromId("custom_api"))
        assertEquals(
            setOf("zh-TW", "zh-CN", "en", "ja", "ko", "fr", "de", "es", "it", "la", "pt", "nl", "pl", "el", "vi", "ar"),
            TargetLanguage.entries.map { it.code }.toSet()
        )
    }

    @Test
    fun modeLatencyStats_tracksAllThreeModesIndependently() {
        val sys1 = LatencyMeasurement(
            inputMode = InputMode.SYSTEM_AUDIO,
            sourceLabel = "系統內錄（YouTube／喇叭 • pause）",
            audioDurationSec = 3.2,
            captureOrDecodeLatencyMs = 10L,
            firstTokenLatencyMs = 280L,
            asrLatencyMs = 620L,
            translateLatencyMs = 90L,
            totalLatencyMs = 720L,
            rtf = 0.19
        )
        val mic1 = LatencyMeasurement(
            inputMode = InputMode.MICROPHONE,
            sourceLabel = "單次麥克風收音",
            audioDurationSec = 4.0,
            captureOrDecodeLatencyMs = 20L,
            firstTokenLatencyMs = 300L,
            asrLatencyMs = 800L,
            translateLatencyMs = 100L,
            totalLatencyMs = 920L,
            rtf = 0.20
        )
        val mic2 = LatencyMeasurement(
            inputMode = InputMode.MICROPHONE,
            sourceLabel = "Silero VAD 連續收音 (pause)",
            audioDurationSec = 6.0,
            captureOrDecodeLatencyMs = 40L,
            firstTokenLatencyMs = 500L,
            asrLatencyMs = 1_200L,
            translateLatencyMs = 300L,
            totalLatencyMs = 1_540L,
            rtf = 0.20
        )
        val media1 = LatencyMeasurement(
            inputMode = InputMode.MEDIA_FILE,
            sourceLabel = "demo.mp4 (影片)",
            audioDurationSec = 20.0,
            captureOrDecodeLatencyMs = 600L,
            firstTokenLatencyMs = 450L,
            asrLatencyMs = 3_000L,
            translateLatencyMs = 400L,
            totalLatencyMs = 4_000L,
            rtf = 0.15
        )

        var sysStats = ModeLatencyStats(InputMode.SYSTEM_AUDIO).record(sys1)
        var micStats = ModeLatencyStats(InputMode.MICROPHONE).record(mic1).record(mic2)
        var mediaStats = ModeLatencyStats(InputMode.MEDIA_FILE).record(media1)

        assertEquals(1, sysStats.sampleCount)
        assertEquals(sys1, sysStats.latest)
        assertEquals(720L, sysStats.avgTotalLatencyMs)

        assertEquals(2, micStats.sampleCount)
        assertEquals(mic2, micStats.latest)
        assertEquals(1_230L, micStats.avgTotalLatencyMs)
        assertEquals(400L, micStats.avgFirstTokenLatencyMs)
        assertEquals(1_000L, micStats.avgAsrLatencyMs)
        assertEquals(200L, micStats.avgTranslateLatencyMs)
        assertEquals(30L, micStats.avgDecodeLatencyMs)

        assertEquals(1, mediaStats.sampleCount)
        assertEquals(media1, mediaStats.latest)
        assertEquals(4_000L, mediaStats.avgTotalLatencyMs)
        assertEquals(600L, mediaStats.avgDecodeLatencyMs)
        assertEquals(5.0, media1.processingSpeedX, 1e-6)

        val cleared = micStats.reset()
        assertEquals(0, cleared.sampleCount)
        assertNull(cleared.latest)
        assertEquals(0L, cleared.avgTotalLatencyMs)
    }

    @Test
    fun latencyFormatterAndCaptureEnums_resolveCorrectly() {
        assertEquals("0 ms", LatencyFormatter.formatMs(0L))
        assertEquals("0 ms", LatencyFormatter.formatMs(-10L))
        assertEquals("385 ms", LatencyFormatter.formatMs(385L))
        assertEquals("1.00 s", LatencyFormatter.formatMs(1_000L))
        assertEquals("2.35 s", LatencyFormatter.formatMs(2_349L))
        assertEquals("0.18", LatencyFormatter.formatRtf(0.176))
        assertEquals("5.0x", LatencyFormatter.formatSpeedX(5.0))
        assertEquals(InputMode.SYSTEM_AUDIO, InputMode.fromId("system_audio"))
        assertEquals(InputMode.MEDIA_FILE, InputMode.fromId("media_file"))
        assertEquals(InputMode.MICROPHONE, InputMode.fromId("unknown"))
        assertEquals(LiveCaptureSource.SYSTEM_PLAYBACK, LiveCaptureSource.fromId("unknown"))
        assertEquals(LiveCaptureSource.MICROPHONE, LiveCaptureSource.fromId("microphone"))
    }

    @Test
    fun localizedLabels_nonBlankAcrossAll5Languages() {
        ResolvedUiLanguage.entries.forEach { lang ->
            val strings = AppStrings.forLanguage(lang)
            assertTrue(strings.androidAppTitle.isNotBlank())
            assertTrue(strings.tabLiveShort.isNotBlank())
            assertTrue(strings.tabHistoryShort.isNotBlank())
            assertTrue(strings.tabSettingsShort.isNotBlank())
            assertTrue(strings.exportSrt.isNotBlank())
            assertTrue(strings.quickStartTitle.isNotBlank())
            assertTrue(ExecutionProviderMode.entries.all { it.displayName(lang).isNotBlank() && it.description(lang).isNotBlank() })
            assertTrue(CohereModelVariant.entries.all { it.displayName(lang).isNotBlank() && it.subtitle(lang).isNotBlank() })
            assertTrue(QwenLlmModelVariant.entries.all { it.displayName(lang).isNotBlank() && it.subtitle(lang).isNotBlank() && it.shortBadge(lang).isNotBlank() })
            assertTrue(TargetLanguage.entries.all { it.displayName(lang).isNotBlank() })
            assertTrue(TranslatorBackend.entries.all { it.displayName(lang).isNotBlank() })
            assertTrue(BergamotLanguageRouter.CURATED_PAIRS.all { it.displayLabel(lang).isNotBlank() })
        }
    }

    @Test
    fun historySrtExport_formatsCorrectly() {
        val sample = listOf(
            HistoryItem(
                timestampMs = 1_000L,
                sourceLangCode = "en",
                targetLangCode = "zh-TW",
                transcriptText = "Hello world",
                translatedText = "你好世界",
                audioDurationSec = 2.5,
                inferenceTimeMs = 200L,
                rtf = 0.08,
                backendLabel = "MarianMT"
            )
        )
        val srt = HistoryRepository.exportToSrt(sample, includeOriginal = true)
        assertTrue(srt.contains("00:00:00,000 --> 00:00:02,500"))
        assertTrue(srt.contains("Hello world"))
        assertTrue(srt.contains("你好世界"))
    }
}
