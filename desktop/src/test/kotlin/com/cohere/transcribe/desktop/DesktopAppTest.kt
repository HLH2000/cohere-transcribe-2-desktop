package com.cohere.transcribe.desktop

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.SileroVadEngine
import com.cohere.transcribe.desktop.audio.DesktopAudioCapture
import com.cohere.transcribe.desktop.audio.DesktopMediaDecoder
import com.cohere.transcribe.desktop.data.DesktopHistoryItem
import com.cohere.transcribe.desktop.data.DesktopHistoryRepository
import com.cohere.transcribe.desktop.data.DesktopPreferences
import com.cohere.transcribe.desktop.model.InputMode
import com.cohere.transcribe.desktop.model.LatencyFormatter
import com.cohere.transcribe.desktop.model.LatencyMeasurement
import com.cohere.transcribe.desktop.model.LiveCaptureSource
import com.cohere.transcribe.desktop.model.ModeLatencyStats
import com.cohere.transcribe.desktop.service.DesktopEngineHub
import com.cohere.transcribe.desktop.service.DesktopLiveController
import com.cohere.transcribe.desktop.translate.AppleOfflineTranslatorBridge
import com.cohere.transcribe.desktop.translate.DesktopCustomApiTranslator
import com.cohere.transcribe.desktop.translate.DesktopGoogleDirectTranslator
import com.cohere.transcribe.desktop.translate.DesktopTranslationRouter
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.OpenCcResourceLoader
import com.cohere.transcribe.desktop.translate.TargetLanguage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class DesktopAppTest {

    @Test
    fun sileroVadLoadsFromDesktopResourcesAndRejectsSilenceAndNoise() {
        val tmpDir = Files.createTempDirectory("desktop_vad_test_").toFile()
        try {
            val hub = DesktopEngineHub(
                prefs = DesktopPreferences(File(tmpDir, "prefs.json")),
                historyRepo = DesktopHistoryRepository(File(tmpDir, "hist.json"))
            )
            val vadFile = hub.extractSileroVadResource(tmpDir)
            assertTrue("Extracted silero_vad.onnx should exist", vadFile.isFile && vadFile.length() > 100_000L)

            SileroVadEngine(vadFile).use { vad ->
                val zeroFrame = FloatArray(SileroVadEngine.FRAME_SAMPLES)
                var maxSil = 0f
                repeat(40) {
                    val p = vad.predictSpeechProbability(zeroFrame)
                    assertTrue("Probability must be finite in [0,1]", p in 0f..1f)
                    if (p > maxSil) maxSil = p
                }
                assertTrue("Silence max prob should be < 0.35, got $maxSil", maxSil < 0.35f)

                vad.reset()
                val rng = Random(123)
                var maxNoise = 0f
                repeat(40) {
                    val noise = FloatArray(SileroVadEngine.FRAME_SAMPLES) { (rng.nextFloat() * 2f - 1f) * 0.08f }
                    val p = vad.predictSpeechProbability(noise)
                    assertTrue("Probability must be finite in [0,1]", p in 0f..1f)
                    if (p > maxNoise) maxNoise = p
                }
                assertTrue("Noise max prob should be < 0.35, got $maxNoise", maxNoise < 0.35f)
            }
            hub.close()
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun openCcConvertsChineseAndProtectsJapaneseKanji() {
        val converted = OpenCcResourceLoader.toTraditional("这个软件的视频字幕非常流畅")
        assertTrue("Expected Taiwan Traditional Chinese terms, got: $converted", converted.contains("軟體") && converted.contains("影片"))

        val jpMixed = "Samuraiは分かりません。"
        assertFalse(
            "Japanese mixed-script sentence must NOT be treated as pure Chinese",
            ScriptLanguageResolver.isPureChineseCandidate(jpMixed, CohereLanguage.AUTO)
        )
        assertTrue(
            "Pure Chinese sentence must be eligible for OpenCC shortcut",
            ScriptLanguageResolver.isPureChineseCandidate("这个软件很好用", CohereLanguage.AUTO)
        )
    }

    @Test
    fun preferencesDefaultsMatchV160AndRoundTrip() {
        val tmpFile = Files.createTempFile("desktop_prefs_", ".json").toFile()
        tmpFile.delete()
        try {
            val prefs = DesktopPreferences(tmpFile)
            assertEquals(0.45f, prefs.vadThreshold, 0.001f)
            assertEquals(300, prefs.vadHangoverMs)
            assertEquals(3800, prefs.vadHardSplitMs)
            assertTrue(prefs.liveInterimEnabled)
            assertFalse(prefs.enableStickyAutoLanguage)
            assertFalse(prefs.enableRepetitionGuard)
            assertFalse(prefs.enableTranscriptSanitizer)
            assertFalse(prefs.enableStrictVadFilter)
            assertEquals(DesktopTranslatorBackend.CTRANSLATE2, prefs.translatorBackend)

            prefs.vadHangoverMs = 240
            prefs.enableStickyAutoLanguage = true
            prefs.targetLanguage = TargetLanguage.JA
            prefs.preferredOutputDeviceId = "dev-out-1"
            prefs.overlayClickThrough = true
            assertEquals(com.cohere.transcribe.core.AppUiLanguage.SYSTEM, prefs.uiLanguage)
            assertEquals("wide", prefs.overlayWidthPreset)
            assertEquals(-1, prefs.overlayPosX)
            assertEquals(-1, prefs.overlayPosY)
            prefs.uiLanguage = com.cohere.transcribe.core.AppUiLanguage.JA
            prefs.overlayWidthPreset = "ultra_wide"
            prefs.overlayPosX = 120
            prefs.overlayPosY = 640

            val reloaded = DesktopPreferences(tmpFile)
            assertEquals(240, reloaded.vadHangoverMs)
            assertTrue(reloaded.enableStickyAutoLanguage)
            assertEquals(TargetLanguage.JA, reloaded.targetLanguage)
            assertEquals("dev-out-1", reloaded.preferredOutputDeviceId)
            assertTrue(reloaded.overlayClickThrough)
            assertEquals(com.cohere.transcribe.core.AppUiLanguage.JA, reloaded.uiLanguage)
            assertEquals("ultra_wide", reloaded.overlayWidthPreset)
            assertEquals(120, reloaded.overlayPosX)
            assertEquals(640, reloaded.overlayPosY)
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun historyPersistenceAndSrtTxtExport() {
        val tmpFile = Files.createTempFile("desktop_hist_", ".json").toFile()
        tmpFile.delete()
        try {
            val repo = DesktopHistoryRepository(tmpFile)
            val items = listOf(
                DesktopHistoryItem(
                    id = "2",
                    timestampMs = 1_700_000_005_000L,
                    sourceLangCode = "it",
                    targetLangCode = "zh-TW",
                    transcriptText = "Non hanno una casa.",
                    translatedText = "他們沒有家。",
                    audioDurationSec = 2.5,
                    inferenceTimeMs = 310L,
                    rtf = 0.12,
                    inputModeId = InputMode.SYSTEM_AUDIO.id
                ),
                DesktopHistoryItem(
                    id = "1",
                    timestampMs = 1_700_000_001_000L,
                    sourceLangCode = "en",
                    targetLangCode = "zh-TW",
                    transcriptText = "Hello world.",
                    translatedText = "哈囉，世界。",
                    audioDurationSec = 1.8,
                    inferenceTimeMs = 220L,
                    rtf = 0.12,
                    inputModeId = InputMode.MICROPHONE.id
                )
            )
            repo.saveAll(items)
            val loaded = repo.loadAll()
            assertEquals(2, loaded.size)
            assertEquals("Non hanno una casa.", loaded[0].transcriptText)

            val srt = DesktopHistoryRepository.exportToSrt(loaded, includeOriginal = true)
            assertTrue("SRT should start chronologically with item 1", srt.indexOf("Hello world.") < srt.indexOf("Non hanno una casa."))
            assertTrue("SRT must contain timing arrow", srt.contains("00:00:00,000 --> 00:00:01,800"))
            assertTrue("SRT must contain translated Chinese", srt.contains("他們沒有家。"))

            val txt = DesktopHistoryRepository.exportToTxt(loaded)
            assertTrue(txt.contains("en → zh-TW"))
            assertTrue(txt.contains("it → zh-TW"))
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun translationRouterAndParsersHandleScriptsAndBackends() = runTest {
        val router = DesktopTranslationRouter()

        // 1. Pure Chinese OpenCC shortcut (no network required)
        val zhOut = router.translate(
            DesktopTranslationRouter.RouteRequest(
                text = "视频软件测试",
                sourceLanguage = CohereLanguage.AUTO,
                targetLanguage = TargetLanguage.ZH_TW,
                backend = DesktopTranslatorBackend.GOOGLE_DIRECT,
                convertChineseToTraditional = true
            )
        )
        assertEquals("OpenCC 繁中轉換", zhOut.usedBackendLabel)
        assertTrue(zhOut.translatedText.contains("影片軟體"))

        // 2. Strong script override when source matches target
        val jaOut = router.translate(
            DesktopTranslationRouter.RouteRequest(
                text = "これはテストです。",
                sourceLanguage = CohereLanguage.AUTO,
                targetLanguage = TargetLanguage.JA,
                backend = DesktopTranslatorBackend.GOOGLE_DIRECT,
                convertChineseToTraditional = true
            )
        )
        assertEquals("ja", jaOut.detectedSourceLanguageCode)
        assertEquals("原語言直出", jaOut.usedBackendLabel)

        // 3. Latin under AUTO always sends sl=auto (prevents Italian sticky deadlock)
        assertEquals("auto", DesktopTranslationRouter.computeGoogleSourceHint("Non hanno una casa.", CohereLanguage.AUTO, "zh"))
        assertEquals("ja", DesktopTranslationRouter.computeGoogleSourceHint("Samuraiは分かりません。", CohereLanguage.AUTO, "zh"))
        assertEquals("auto", DesktopTranslationRouter.computeGoogleSourceHint("Non hanno una casa.", CohereLanguage.JA, "zh"))
        assertEquals("zh-CN", DesktopGoogleDirectTranslator.normalizeSlParam("zh-TW"))

        // 4. Custom API (OpenAI & Ollama formats)
        val openAiResp = """{"choices":[{"message":{"content":"他們沒有家。"}}]}"""
        assertEquals("他們沒有家。", DesktopCustomApiTranslator.parseOpenAiCompatibleResponse(openAiResp))
        val ollamaResp = """{"message":{"content":"你好，世界。"}}"""
        assertEquals("你好，世界。", DesktopCustomApiTranslator.parseOpenAiCompatibleResponse(ollamaResp))

        // 5. Apple offline JSON-line parser
        val appleResp = """{"id":7,"ok":true,"text":"測試成功","source":"en","target":"zh-Hant"}"""
        val appleParsed = AppleOfflineTranslatorBridge.parseDaemonLine(appleResp)
        assertEquals("測試成功", appleParsed.translatedText)
        assertEquals("Apple 原生離線", appleParsed.usedBackendLabel)

        router.close()
    }

    @Test
    fun pcmDecodingDeviceCatalogSilenceWarningAndLatencyStats() {
        // PCM16 LE decoding
        val bb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0)
        bb.putShort(16384)
        bb.putShort(-16384)
        bb.putShort(32767)
        val floats = FloatArray(4)
        val n = DesktopAudioCapture.pcm16LeBytesToFloat(bb.array(), 8, floats)
        assertEquals(4, n)
        assertEquals(0.0f, floats[0], 0.001f)
        assertEquals(0.5f, floats[1], 0.001f)
        assertEquals(-0.5f, floats[2], 0.001f)
        assertTrue(floats[3] > 0.99f)

        // Device JSON parsing
        val devJson = """{"outputs":[{"id":"out1","name":"Speakers (Realtek)","isOutput":true,"isDefault":true}],"inputs":[{"id":"in1","name":"USB Mic","isOutput":false,"isDefault":true}]}"""
        val catalog = DesktopAudioCapture.parseDeviceCatalogJson(devJson)
        assertEquals(1, catalog.outputs.size)
        assertEquals("Speakers (Realtek)", catalog.outputs[0].name)
        assertTrue(catalog.outputs[0].isDefault)
        assertEquals("USB Mic", catalog.inputs[0].name)

        // Silence warning triggers ONLY for SYSTEM_PLAYBACK beyond threshold
        assertFalse(DesktopLiveController.shouldWarnSilence(LiveCaptureSource.SYSTEM_PLAYBACK, 10))
        assertTrue(DesktopLiveController.shouldWarnSilence(LiveCaptureSource.SYSTEM_PLAYBACK, DesktopLiveController.SILENCE_WARNING_FRAMES))
        assertFalse(DesktopLiveController.shouldWarnSilence(LiveCaptureSource.MICROPHONE, 500))

        // Separate 3-mode latency statistics
        val sysStats = ModeLatencyStats(InputMode.SYSTEM_AUDIO).record(
            LatencyMeasurement(
                inputMode = InputMode.SYSTEM_AUDIO,
                audioDurationSec = 3.0,
                captureOrDecodeLatencyMs = 15L,
                firstTokenLatencyMs = 180L,
                asrLatencyMs = 420L,
                translateLatencyMs = 110L,
                totalLatencyMs = 545L,
                rtf = 0.14
            )
        )
        assertEquals(1, sysStats.sampleCount)
        assertEquals(545L, sysStats.avgTotalLatencyMs)
        assertEquals("545 ms", LatencyFormatter.formatMs(sysStats.avgTotalLatencyMs))
        assertEquals("1.25 s", LatencyFormatter.formatMs(1250L))
    }

    @Test
    fun mediaDecoderDecodesSyntheticWavViaWavAudioDecoder() = runTest {
        val wavFile = Files.createTempFile("desktop_test_", ".wav").toFile()
        try {
            val sampleRate = 16_000
            val numSamples = 16_000 // 1 sec
            val pcm = ByteArray(numSamples * 2)
            for (i in 0 until numSamples) {
                val sample = (sin(2.0 * PI * 440.0 * i / sampleRate) * 16000.0).toInt().toShort()
                pcm[i * 2] = (sample.toInt() and 0xFF).toByte()
                pcm[i * 2 + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
            }
            val bos = ByteArrayOutputStream()
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + pcm.size)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(1) // mono
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(pcm.size)
            bos.write(header.array())
            bos.write(pcm)
            wavFile.writeBytes(bos.toByteArray())

            val decoded = DesktopMediaDecoder.decodeFile(wavFile)
            assertEquals("WavAudioDecoder", decoded.backendLabel)
            assertEquals(16_000, decoded.samples.size)
        } finally {
            wavFile.delete()
        }
    }

    @Test
    fun v34DirectRoutesAndAsrModePersistence() {
        val ct2Pool = setOf(
            com.cohere.transcribe.desktop.translate.Ct2ModelPack.OPUS_JA_EN,
            com.cohere.transcribe.desktop.translate.Ct2ModelPack.OPUS_EN_ZH,
            com.cohere.transcribe.desktop.translate.Ct2ModelPack.OPUS_JA_ZH
        )
        val ct2Route = com.cohere.transcribe.desktop.translate.DesktopCTranslate2Translator.planRoute(
            sourceBaseCode = "ja",
            targetBaseCode = "zh",
            installed = ct2Pool,
            preferredMode = "opus_mt"
        )
        assertTrue("Expected direct ja->zh route, got $ct2Route", ct2Route is com.cohere.transcribe.desktop.translate.Ct2RoutePlan.Direct)
        assertEquals(
            com.cohere.transcribe.desktop.translate.Ct2ModelPack.OPUS_JA_ZH,
            (ct2Route as com.cohere.transcribe.desktop.translate.Ct2RoutePlan.Direct).pack
        )
        assertEquals(17, com.cohere.transcribe.desktop.translate.Ct2ModelPack.opusQuickPacks.size)

        val marianPool = setOf(
            com.cohere.transcribe.desktop.translate.MarianModelPack.ZH_EN,
            com.cohere.transcribe.desktop.translate.MarianModelPack.EN_MUL,
            com.cohere.transcribe.desktop.translate.MarianModelPack.OPUS_TC_BIG_ZH_JA
        )
        val marianRoute = com.cohere.transcribe.desktop.translate.DesktopMarianTranslator.planRoute(
            sourceBase = "zh",
            targetBase = "ja",
            targetLanguage = TargetLanguage.JA,
            installedPacks = marianPool
        )
        assertTrue("Expected direct zh->ja MarianMT route, got $marianRoute", marianRoute is com.cohere.transcribe.desktop.translate.MarianRoutePlan.Direct)
        assertEquals(
            com.cohere.transcribe.desktop.translate.MarianModelPack.OPUS_TC_BIG_ZH_JA,
            (marianRoute as com.cohere.transcribe.desktop.translate.MarianRoutePlan.Direct).pack
        )

        val tmpFile = Files.createTempFile("desktop_v34_prefs_", ".json").toFile()
        tmpFile.delete()
        try {
            val prefs = DesktopPreferences(tmpFile)
            assertEquals(com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL, prefs.asrExecutionMode)
            prefs.asrExecutionMode = com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING
            prefs.userGlossaryText = "wifi => Wi-Fi\nクライアント -> 客戶端"
            val reloaded = DesktopPreferences(tmpFile)
            assertEquals(
                com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING,
                reloaded.asrExecutionMode
            )
            assertEquals("wifi => Wi-Fi\nクライアント -> 客戶端", reloaded.userGlossaryText)
        } finally {
            tmpFile.delete()
        }
    }
}
