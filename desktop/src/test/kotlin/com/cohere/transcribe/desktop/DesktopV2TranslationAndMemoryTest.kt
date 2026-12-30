package com.cohere.transcribe.desktop

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.desktop.data.DesktopHistoryRepository
import com.cohere.transcribe.desktop.data.DesktopPreferences
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import com.cohere.transcribe.desktop.service.DesktopEngineHub
import com.cohere.transcribe.desktop.translate.Ct2ModelPack
import com.cohere.transcribe.desktop.translate.Ct2RoutePlan
import com.cohere.transcribe.desktop.translate.DesktopCTranslate2Translator
import com.cohere.transcribe.desktop.translate.DesktopEmbeddedGgufTranslator
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.EmbeddedGgufModelVariant
import com.cohere.transcribe.desktop.translate.TargetLanguage
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class DesktopV2TranslationAndMemoryTest {

    @Test
    fun hyMt3AndTranslateGemmaPromptBuildersFormatCorrectly() {
        val hyTw = DesktopEmbeddedGgufTranslator.buildHyMt3UserPrompt("Hello world", TargetLanguage.ZH_TW)
        assertTrue(hyTw.contains("繁体中文"))
        assertTrue(hyTw.contains("Hello world"))

        val hyCn = DesktopEmbeddedGgufTranslator.buildHyMt3UserPrompt("Hello world", TargetLanguage.ZH_CN)
        assertTrue(hyCn.contains("将以下文本翻译为中文"))

        val hyEn = DesktopEmbeddedGgufTranslator.buildHyMt3UserPrompt("こんにちは", TargetLanguage.EN)
        assertTrue(hyEn.contains("Translate the following text into English"))
        assertTrue(hyEn.contains("こんにちは"))

        val hyJa = DesktopEmbeddedGgufTranslator.buildHyMt3UserPrompt("Good morning", TargetLanguage.JA)
        assertTrue(hyJa.contains("Japanese"))

        val gemmaEnTw = DesktopEmbeddedGgufTranslator.buildTranslateGemmaRawPrompt(
            text = "Real-time captions work offline.",
            sourceBaseCode = "en",
            isTraditionalSource = false,
            targetLanguage = TargetLanguage.ZH_TW
        )
        assertTrue(gemmaEnTw.startsWith("<start_of_turn>user\n"))
        assertTrue(gemmaEnTw.contains("English (en) to Chinese (zh-TW)"))
        assertTrue(gemmaEnTw.contains("Real-time captions work offline."))
        assertTrue(gemmaEnTw.endsWith("<end_of_turn>\n<start_of_turn>model\n"))

        val gemmaJaTw = DesktopEmbeddedGgufTranslator.buildTranslateGemmaRawPrompt(
            text = "テストです",
            sourceBaseCode = "ja",
            isTraditionalSource = false,
            targetLanguage = TargetLanguage.ZH_TW
        )
        assertTrue(gemmaJaTw.contains("Japanese (ja) to Chinese (zh-TW)"))

        val gemmaZhEn = DesktopEmbeddedGgufTranslator.buildTranslateGemmaRawPrompt(
            text = "测试完成",
            sourceBaseCode = "zh",
            isTraditionalSource = false,
            targetLanguage = TargetLanguage.EN
        )
        assertTrue(gemmaZhEn.contains("Chinese (zh-Hans) to English (en)"))
    }

    @Test
    fun embeddedGgufTranslatorUsesCorrectEndpointsAndCleansOutput() = runTest {
        val lastPath = AtomicReference("")
        val lastBody = AtomicReference("")

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { exchange ->
            lastPath.set(exchange.requestURI.path)
            lastBody.set(exchange.requestBody.readBytes().toString(Charsets.UTF_8))
            val respJson = """{"choices":[{"message":{"content":"<think>check</think>这个软件的视频字幕很好用<｜hy_place▁holder▁no▁2｜>"}}]}"""
            val bytes = respJson.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/completion") { exchange ->
            lastPath.set(exchange.requestURI.path)
            lastBody.set(exchange.requestBody.readBytes().toString(Charsets.UTF_8))
            val respJson = """{"content":"这个软件支持离线翻译<end_of_turn><eos>"}"""
            val bytes = respJson.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        val baseUrl = "http://127.0.0.1:${server.address.port}"
        val tmpDir = Files.createTempDirectory("gguf_mock_test_").toFile()
        try {
            DesktopEmbeddedGgufTranslator(tmpDir).use { translator ->
                // 1. Hy-MT3 uses /v1/chat/completions
                val hyOut = translator.translate(
                    text = "This software has great video subtitles.",
                    sourceLanguage = CohereLanguage.EN,
                    targetLanguage = TargetLanguage.ZH_TW,
                    variant = EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M,
                    useGpu = true,
                    numThreads = 4,
                    convertChineseToTraditional = true,
                    overrideBaseUrl = baseUrl
                )
                assertEquals("/v1/chat/completions", lastPath.get())
                val hyReq = JSONObject(lastBody.get())
                assertTrue(hyReq.has("messages"))
                assertTrue(hyReq.has("max_tokens"))
                assertFalse(hyOut.translatedText.contains("<think>"))
                assertFalse(hyOut.translatedText.contains("hy_place"))

                // 1b. Hy-MT3 official Terminology Intervention prompt + cache separation
                val glossary = com.cohere.transcribe.core.GlossaryBiasing.parse("クライアント -> 客戶端")
                val hyTermPrompt = DesktopEmbeddedGgufTranslator.buildHyMt3UserPrompt(
                    "クライアントの接続",
                    TargetLanguage.ZH_TW,
                    com.cohere.transcribe.core.GlossaryBiasing.matchTranslationTerms("クライアントの接続", glossary)
                )
                assertTrue(hyTermPrompt.startsWith("参考下面的翻译：\nクライアント 翻译成 客戶端\n将以下文本翻译为繁体中文"))
                translator.translate(
                    text = "クライアントの接続",
                    sourceLanguage = CohereLanguage.JA,
                    targetLanguage = TargetLanguage.ZH_TW,
                    variant = EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M,
                    useGpu = true,
                    numThreads = 4,
                    overrideBaseUrl = baseUrl,
                    glossaryEntries = glossary
                )
                val termReqBody = JSONObject(lastBody.get())
                val termMsgContent = termReqBody.getJSONArray("messages").getJSONObject(0).getString("content")
                assertTrue("Expected official Hy-MT3 terminology prompt, got: $termMsgContent", termMsgContent.contains("参考下面的翻译：\nクライアント 翻译成 客戶端"))
                assertTrue("Expected Taiwan Traditional Chinese terms, got: ${hyOut.translatedText}", hyOut.translatedText.contains("軟體") && hyOut.translatedText.contains("影片"))

                // 2. TranslateGemma uses /completion with raw Gemma 3 prompt & cache_prompt=true
                val gemmaOut = translator.translate(
                    text = "This software supports offline translation.",
                    sourceLanguage = CohereLanguage.EN,
                    targetLanguage = TargetLanguage.ZH_TW,
                    variant = EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M,
                    useGpu = true,
                    numThreads = 4,
                    convertChineseToTraditional = true,
                    overrideBaseUrl = baseUrl
                )
                assertEquals("/completion", lastPath.get())
                val gemmaReq = JSONObject(lastBody.get())
                assertTrue(gemmaReq.getString("prompt").contains("<start_of_turn>user"))
                assertTrue(gemmaReq.getBoolean("cache_prompt"))
                val stops = gemmaReq.getJSONArray("stop").toString()
                assertTrue(stops.contains("<end_of_turn>"))
                assertFalse(gemmaOut.translatedText.contains("<end_of_turn>"))
                assertFalse(gemmaOut.translatedText.contains("<eos>"))
                assertTrue("Expected Taiwan Traditional Chinese terms, got: ${gemmaOut.translatedText}", gemmaOut.translatedText.contains("軟體") && gemmaOut.translatedText.contains("離線"))
            }
        } finally {
            server.stop(0)
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun ctranslate2RoutingAndLangTokensWorkAcrossModes() {
        assertEquals("__zh__", DesktopCTranslate2Translator.m2mLangToken("zh-TW"))
        assertEquals("__zh__", DesktopCTranslate2Translator.m2mLangToken("cmn"))
        assertEquals("__ja__", DesktopCTranslate2Translator.m2mLangToken("ja"))
        assertEquals("__en__", DesktopCTranslate2Translator.m2mLangToken("en-US"))

        assertEquals(
            Ct2RoutePlan.SameLanguage,
            DesktopCTranslate2Translator.planRoute("zh-TW", "zh", setOf(Ct2ModelPack.M2M100_418M))
        )

        val bothInstalled = setOf(Ct2ModelPack.M2M100_418M, Ct2ModelPack.OPUS_EN_ZH, Ct2ModelPack.OPUS_JA_EN)
        // auto prefers direct OPUS when present
        assertEquals(
            Ct2RoutePlan.Direct(Ct2ModelPack.OPUS_EN_ZH),
            DesktopCTranslate2Translator.planRoute("en", "zh", bothInstalled, "auto")
        )
        // m2m100 prefers single pack
        assertEquals(
            Ct2RoutePlan.Direct(Ct2ModelPack.M2M100_418M),
            DesktopCTranslate2Translator.planRoute("en", "zh", bothInstalled, "m2m100")
        )
        // opus_mt prefers 2-hop English pivot over M2M100
        assertEquals(
            Ct2RoutePlan.PivotViaEnglish(Ct2ModelPack.OPUS_JA_EN, Ct2ModelPack.OPUS_EN_ZH),
            DesktopCTranslate2Translator.planRoute("ja", "zh", bothInstalled, "opus_mt")
        )
        // auto prefers M2M100 over 2-hop pivot when no direct OPUS exists
        assertEquals(
            Ct2RoutePlan.Direct(Ct2ModelPack.M2M100_418M),
            DesktopCTranslate2Translator.planRoute("ja", "zh", bothInstalled, "auto")
        )
        // prefers tc-big over standard OPUS when both are installed
        val koPair = setOf(Ct2ModelPack.OPUS_KO_EN, Ct2ModelPack.OPUS_TC_BIG_KO_EN)
        assertEquals(
            Ct2RoutePlan.Direct(Ct2ModelPack.OPUS_TC_BIG_KO_EN),
            DesktopCTranslate2Translator.planRoute("ko", "en", koPair, "auto")
        )
        // missing pack recommends best direct pack + M2M100
        val missing = DesktopCTranslate2Translator.planRoute("en", "zh", emptySet(), "auto")
        assertTrue(missing is Ct2RoutePlan.MissingPacks)
        val rec = (missing as Ct2RoutePlan.MissingPacks).recommendedPacks
        assertTrue(rec.contains(Ct2ModelPack.OPUS_EN_ZH))
        assertTrue(rec.contains(Ct2ModelPack.M2M100_418M))
    }

    @Test
    fun v2PreferencesAndMemoryGovernorLifecycleWork() = runTest {
        val tmpDir = Files.createTempDirectory("desktop_v2_prefs_").toFile()
        try {
            val prefsFile = File(tmpDir, "prefs.json")
            val prefs = DesktopPreferences(prefsFile)
            assertEquals(DesktopTranslatorBackend.CTRANSLATE2, prefs.translatorBackend)
            assertEquals(EmbeddedGgufModelVariant.HY_MT3_1_8B_Q4_K_M, prefs.selectedGgufModelVariant)
            assertTrue(prefs.ggufUseGpu)
            assertEquals("opus_mt", prefs.ct2PreferredMode)
            assertEquals(3, prefs.autoUnloadIdleMinutes)

            prefs.selectedGgufModelVariant = EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M
            prefs.customGgufModelPath = "/models/custom.gguf"
            prefs.ggufUseGpu = false
            prefs.ct2PreferredMode = "m2m100"
            prefs.customCt2ModelDir = "/models/ct2"
            prefs.autoUnloadIdleMinutes = 5

            val reloaded = DesktopPreferences(prefsFile)
            assertEquals(EmbeddedGgufModelVariant.TRANSLATEGEMMA_4B_Q4_K_M, reloaded.selectedGgufModelVariant)
            assertEquals("/models/custom.gguf", reloaded.customGgufModelPath)
            assertFalse(reloaded.ggufUseGpu)
            assertEquals("m2m100", reloaded.ct2PreferredMode)
            assertEquals("/models/ct2", reloaded.customCt2ModelDir)
            assertEquals(5, reloaded.autoUnloadIdleMinutes)

            val hub = DesktopEngineHub(
                prefs = reloaded,
                historyRepo = DesktopHistoryRepository(File(tmpDir, "hist.json"))
            )
            try {
                hub.selectGgufVariant(EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0)
                assertEquals(EmbeddedGgufModelVariant.HY_MT3_1_8B_Q8_0, hub.prefs.selectedGgufModelVariant)

                hub.selectTranslatorBackend(DesktopTranslatorBackend.CTRANSLATE2)
                assertEquals(DesktopTranslatorBackend.CTRANSLATE2, hub.prefs.translatorBackend)

                hub.releaseAllUnusedMemory(includeAsr = true)
                assertEquals("", hub.memorySnapshot.value.asrLoadedLabel)
                assertEquals("", hub.memorySnapshot.value.translatorLoadedLabel)
            } finally {
                hub.close()
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun bundledNativeTranslationBinariesRespondToVersionWhenPresent() {
        val llamaBin = DesktopPlatform.locateLlamaServerBinary()
        if (llamaBin != null) {
            val proc = ProcessBuilder(llamaBin.absolutePath, "--version")
                .directory(llamaBin.parentFile)
                .redirectErrorStream(true)
                .start()
            assertTrue("llama-server --version timed out", proc.waitFor(10, TimeUnit.SECONDS))
            val out = proc.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals("llama-server --version failed: $out", 0, proc.exitValue())
        }

        val ct2Bin = DesktopPlatform.locateCt2WorkerBinary()
        if (ct2Bin != null) {
            val proc = ProcessBuilder(ct2Bin.absolutePath, "--version")
                .directory(ct2Bin.parentFile)
                .redirectErrorStream(true)
                .start()
            assertTrue("cohere-ct2-worker --version timed out", proc.waitFor(10, TimeUnit.SECONDS))
            val out = proc.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals("cohere-ct2-worker --version failed: $out", 0, proc.exitValue())
        }
    }
}
