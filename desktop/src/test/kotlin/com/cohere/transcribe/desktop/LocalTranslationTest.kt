package com.cohere.transcribe.desktop

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.desktop.data.DesktopPreferences
import com.cohere.transcribe.desktop.translate.DesktopTranslationRouter
import com.cohere.transcribe.desktop.translate.DesktopTranslatorBackend
import com.cohere.transcribe.desktop.translate.HuggingFaceBpeTokenizer
import com.cohere.transcribe.desktop.translate.LocalLlmServiceDetector
import com.cohere.transcribe.desktop.translate.LocalOnnxTranslationEngine
import com.cohere.transcribe.desktop.translate.LocalTranslationModelPaths
import com.cohere.transcribe.desktop.translate.LocalTranslationModelVariant
import com.cohere.transcribe.desktop.translate.OfflineLanguageDetector
import com.cohere.transcribe.desktop.translate.TargetLanguage
import com.cohere.transcribe.desktop.translate.TraditionalToSimplifiedMap
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.StringReader
import java.net.InetSocketAddress
import java.nio.file.Files

class LocalTranslationTest {

    @Test
    fun streamingBpeTokenizerParsesMergesEncodesAndDecodes() {
        val sampleJson = """
            {
              "version": "1.0",
              "added_tokens": [
                {"id": 0, "content": "<s>", "special": true},
                {"id": 1, "content": "<pad>", "special": true},
                {"id": 2, "content": "</s>", "special": true},
                {"id": 3, "content": "<unk>", "special": true},
                {"id": 10, "content": "eng_Latn", "special": true},
                {"id": 11, "content": "zho_Hans", "special": true}
              ],
              "model": {
                "type": "BPE",
                "vocab": {
                  "<s>": 0,
                  "<pad>": 1,
                  "</s>": 2,
                  "<unk>": 3,
                  "\u2581": 4,
                  "h": 5,
                  "i": 6,
                  "\u2581h": 7,
                  "\u2581hi": 8,
                  "!": 9
                },
                "merges": [
                  "\u2581 h",
                  "\u2581h i"
                ]
              }
            }
        """.trimIndent()

        val tok = HuggingFaceBpeTokenizer.parseFromReader(StringReader(sampleJson))
        assertEquals(10, tok.tokenToId("eng_Latn"))
        assertEquals(11, tok.tokenToId("zho_Hans"))
        val encoded = tok.encode("hi!")
        // "\u2581hi!" -> "\u2581h" + "i" -> "\u2581hi" (8), "!" (9)
        assertEquals(listOf(8, 9), encoded.toList())
        assertEquals("hi!", tok.decode(intArrayOf(2, 10, 8, 9, 2)))
    }

    @Test
    fun offlineLanguageDetectorCoversScriptsAndLatinLanguages() {
        assertEquals("ja", OfflineLanguageDetector.detect("今日の会議は午後三時です。", CohereLanguage.AUTO).baseCode)
        assertEquals("ko", OfflineLanguageDetector.detect("안녕하세요, 오늘 날씨가 좋네요.", CohereLanguage.AUTO).baseCode)
        assertEquals("el", OfflineLanguageDetector.detect("Καλημέρα σας, τι κάνετε;", CohereLanguage.AUTO).baseCode)
        assertEquals("ar", OfflineLanguageDetector.detect("مرحبا كيف حالك اليوم", CohereLanguage.AUTO).baseCode)

        val zhTrad = OfflineLanguageDetector.detect("今天天氣很好，我們去開發應用程式。", CohereLanguage.AUTO)
        assertEquals("zh", zhTrad.baseCode)
        assertTrue(zhTrad.isTraditionalChinese)

        val zhSimp = OfflineLanguageDetector.detect("今天天气很好，我们去公园散步。", CohereLanguage.AUTO)
        assertEquals("zh", zhSimp.baseCode)
        assertFalse(zhSimp.isTraditionalChinese)

        assertEquals("en", OfflineLanguageDetector.detect("Hello, how are you today? The weather is nice.", CohereLanguage.AUTO).baseCode)
        assertEquals("fr", OfflineLanguageDetector.detect("Bonjour, nous sommes très heureux d'être avec vous.", CohereLanguage.AUTO).baseCode)
        assertEquals("de", OfflineLanguageDetector.detect("Guten Morgen, wie kann ich Ihnen heute nicht helfen?", CohereLanguage.AUTO).baseCode)
        assertEquals("es", OfflineLanguageDetector.detect("Hola, muchas gracias por estar con nosotros hoy.", CohereLanguage.AUTO).baseCode)
        assertEquals("it", OfflineLanguageDetector.detect("Ciao, non hanno una casa in questo momento, grazie.", CohereLanguage.AUTO).baseCode)
        assertEquals("pt", OfflineLanguageDetector.detect("Olá, você não está aqui hoje, muito obrigado.", CohereLanguage.AUTO).baseCode)
        assertEquals("nl", OfflineLanguageDetector.detect("Goed, wij zijn vandaag niet naar het station.", CohereLanguage.AUTO).baseCode)
        assertEquals("pl", OfflineLanguageDetector.detect("Dzień dobry, bardzo dziękuję, czy to jest blisko?", CohereLanguage.AUTO).baseCode)
        assertEquals("vi", OfflineLanguageDetector.detect("Xin chào các bạn, hôm nay thời tiết của chúng tôi rất đẹp.", CohereLanguage.AUTO).baseCode)

        val simplified = TraditionalToSimplifiedMap.toSimplified("今天天氣很好，我們去公園散步")
        assertTrue("Expected simplified characters, got: $simplified", simplified.contains("天气") && simplified.contains("我们"))
    }

    @Test
    fun localLlmServiceDetectorParsesRanksAndCleansReasoningTags() {
        val ollamaTags = """
            {"models":[
              {"name":"nomic-embed-text:latest"},
              {"name":"llama3.2:3b"},
              {"name":"qwen2.5:7b-instruct"}
            ]}
        """.trimIndent()
        val parsedOllama = LocalLlmServiceDetector.parseOllamaTagsJson(ollamaTags)
        val ranked = LocalLlmServiceDetector.rankModelsForTranslation(parsedOllama)
        assertFalse("Embedding model should be filtered out", ranked.contains("nomic-embed-text:latest"))
        assertEquals("qwen2.5:7b-instruct", ranked.first())

        val lmStudioModels = """{"data":[{"id":"bge-m3"},{"id":"gemma-3-4b-it"}]}"""
        val rankedLms = LocalLlmServiceDetector.rankModelsForTranslation(
            LocalLlmServiceDetector.parseOpenAiModelsJson(lmStudioModels)
        )
        assertEquals(listOf("gemma-3-4b-it"), rankedLms)

        val dirtyThink = "<think>\nLet me translate this into Taiwan Traditional Chinese...\n</think>\n你好，今天天氣很好。"
        assertEquals("你好，今天天氣很好。", LocalLlmServiceDetector.cleanLlmTranslationOutput(dirtyThink))
    }

    @Test
    fun localLlmRouterEndToEndViaLoopbackHttpServerAndPreferencesRoundTrip() = runTest {
        val tmpDir = Files.createTempDirectory("local_mt_test_").toFile()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/v1/chat/completions") { exchange ->
                val respJson = """{"choices":[{"message":{"content":"<think>reasoning</think>這個软件的视频很流暢。"}}]}"""
                val bytes = respJson.toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
            val port = server.address.port
            val endpoint = "http://127.0.0.1:$port/v1/chat/completions"

            // Preferences round-trip for new local translation settings
            val prefFile = File(tmpDir, "prefs.json")
            val prefs = DesktopPreferences(prefFile)
            prefs.translatorBackend = DesktopTranslatorBackend.LOCAL_ONNX
            prefs.selectedTranslationModelVariant = LocalTranslationModelVariant.M2M100_418M_INT8
            prefs.localLlmEndpoint = endpoint
            prefs.localLlmModel = "qwen2.5:7b"

            val reloaded = DesktopPreferences(prefFile)
            assertEquals(DesktopTranslatorBackend.LOCAL_ONNX, reloaded.translatorBackend)
            assertEquals(LocalTranslationModelVariant.M2M100_418M_INT8, reloaded.selectedTranslationModelVariant)
            assertEquals(endpoint, reloaded.localLlmEndpoint)
            assertEquals("qwen2.5:7b", reloaded.localLlmModel)

            // Model path resolution supports both root and onnx/ subfolder
            val fakeMtDir = File(tmpDir, "fake_mt").apply { mkdirs() }
            File(fakeMtDir, "tokenizer.json").writeText("{}")
            val onnxSub = File(fakeMtDir, "onnx").apply { mkdirs() }
            File(onnxSub, "encoder_model_quantized.onnx").writeBytes(byteArrayOf(1))
            File(onnxSub, "decoder_model_merged_quantized.onnx").writeBytes(byteArrayOf(1))
            assertNotNull(LocalTranslationModelPaths.resolveFromDirectory(fakeMtDir))

            // Router LOCAL_LLM strips <think> and applies OpenCC Taiwan conversion ("軟體", "影片")
            val router = DesktopTranslationRouter()
            val out = router.translate(
                DesktopTranslationRouter.RouteRequest(
                    text = "The video in this software is smooth.",
                    sourceLanguage = CohereLanguage.EN,
                    targetLanguage = TargetLanguage.ZH_TW,
                    backend = DesktopTranslatorBackend.LOCAL_LLM,
                    convertChineseToTraditional = true,
                    localLlmEndpoint = endpoint,
                    localLlmModel = "qwen2.5:7b"
                )
            )
            assertFalse(out.translatedText.contains("<think>"))
            assertTrue("Expected OpenCC Taiwan terms, got: ${out.translatedText}", out.translatedText.contains("軟體") && out.translatedText.contains("影片"))
            assertTrue(out.usedBackendLabel.contains("qwen2.5:7b"))
            router.close()
        } finally {
            server.stop(0)
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun realNllbAndM2mOnnxModelsTranslateAcrossAll15TargetLanguagesWhenPresent() {
        val nllbDir = File("/tmp/nllb")
        assumeTrue("Skipping heavy local ONNX integration test when /tmp/nllb is absent", nllbDir.isDirectory)
        val nllbPaths = LocalTranslationModelPaths.resolveFromDirectory(nllbDir)
        assumeTrue("Skipping when NLLB ONNX files are absent", nllbPaths != null)

        LocalOnnxTranslationEngine(nllbPaths!!, numThreads = 4, badgeLabel = "本機 NLLB-600M 離線").use { engine ->
            // Verify every single one of the 15 target languages and 14 source languages resolves in vocab
            for (tgt in TargetLanguage.entries) {
                assertTrue("Invalid target token ID for $tgt", engine.resolveTargetTagTokenId(tgt) > 3)
            }
            for (src in CohereLanguage.entries.filter { it != CohereLanguage.AUTO }) {
                assertTrue("Invalid source token ID for $src", engine.resolveSourceTagTokenId(src.code, false) > 3)
            }

            val enToTw = engine.translate(
                text = "We are developing an offline speech translation application.",
                configuredSource = CohereLanguage.AUTO,
                targetLanguage = TargetLanguage.ZH_TW,
                convertChineseToTraditional = true
            )
            println("Kotlin NLLB [AUTO->zh-TW]: ${enToTw.translatedText}")
            assertTrue("Expected Traditional Chinese output, got: ${enToTw.translatedText}", enToTw.translatedText.isNotBlank())
            assertTrue("Expected Taiwan OpenCC term 應用程式 or 離線, got: ${enToTw.translatedText}",
                enToTw.translatedText.contains("應用") || enToTw.translatedText.contains("離線")
            )

            val zhToEn = engine.translate(
                text = "今天天氣很好，我們去公園散步吧。",
                configuredSource = CohereLanguage.AUTO,
                targetLanguage = TargetLanguage.EN
            )
            println("Kotlin NLLB [AUTO(zh)->en]: ${zhToEn.translatedText}")
            assertTrue(zhToEn.translatedText.lowercase().contains("park") || zhToEn.translatedText.lowercase().contains("weather"))

            // Spot-check diverse scripts among the 15 target languages (JA, KO, EL, AR, VI, FR)
            for (tgt in listOf(TargetLanguage.JA, TargetLanguage.KO, TargetLanguage.EL, TargetLanguage.AR, TargetLanguage.VI, TargetLanguage.FR)) {
                val res = engine.translate("Where is the train station?", CohereLanguage.EN, tgt)
                println("Kotlin NLLB [en->${tgt.code}]: ${res.translatedText}")
                assertTrue("Blank translation for $tgt", res.translatedText.isNotBlank())
            }
        }

        val m2mDir = File("/tmp/m2m")
        val m2mPaths = LocalTranslationModelPaths.resolveFromDirectory(m2mDir)
        if (m2mPaths != null) {
            LocalOnnxTranslationEngine(m2mPaths, numThreads = 4, badgeLabel = "本機 M2M100-418M 離線").use { m2m ->
                for (tgt in TargetLanguage.entries) {
                    assertTrue("Invalid M2M target token ID for $tgt", m2m.resolveTargetTagTokenId(tgt) > 3)
                }
                val zhTradToEn = m2m.translate(
                    text = "今天天氣很好，我們去公園散步吧。",
                    configuredSource = CohereLanguage.AUTO,
                    targetLanguage = TargetLanguage.EN
                )
                println("Kotlin M2M100 [AUTO(zh-Hant)->en]: ${zhTradToEn.translatedText}")
                assertTrue(zhTradToEn.translatedText.isNotBlank())
            }
        }
    }

    @Test
    fun sentencePieceUnigramTokenizerAndMarianRoutePlannerWorkCorrectly() {
        val sampleJson = """
            {
              "version": "1.0",
              "added_tokens": [
                {"id": 0, "content": "</s>", "special": true},
                {"id": 1, "content": "<unk>", "special": true},
                {"id": 9, "content": "<pad>", "special": true}
              ],
              "model": {
                "type": "Unigram",
                "unk_id": 1,
                "vocab": [
                  ["</s>", 0.0],
                  ["<unk>", 0.0],
                  [">>cmn_Hant<<", -1.0],
                  ["\u2581", -2.0],
                  ["\u2581hello", -1.5],
                  ["\u2581world", -1.6],
                  ["h", -5.0],
                  ["e", -5.0],
                  ["!", -1.2],
                  ["<pad>", 0.0]
                ]
              }
            }
        """.trimIndent()

        val tok = com.cohere.transcribe.desktop.translate.SentencePieceUnigramTokenizer.parseFromReader(StringReader(sampleJson))
        assertEquals(0, tok.eosId)
        assertEquals(1, tok.unkId)
        assertEquals(9, tok.padId)
        val ids = tok.encode("hello world!", targetPrefixTag = ">>cmn_Hant<<")
        assertEquals(listOf(2, 4, 5, 8), ids.toList())
        assertEquals("hello world!", tok.decode(intArrayOf(9, 2, 4, 5, 8, 0)))

        val packs = setOf(
            com.cohere.transcribe.desktop.translate.MarianModelPack.EN_ZH,
            com.cohere.transcribe.desktop.translate.MarianModelPack.MUL_EN,
            com.cohere.transcribe.desktop.translate.MarianModelPack.JA_EN
        )
        val enToTw = com.cohere.transcribe.desktop.translate.DesktopMarianTranslator.planRoute("en", "zh", TargetLanguage.ZH_TW, packs)
        assertTrue(enToTw is com.cohere.transcribe.desktop.translate.MarianRoutePlan.Direct)
        assertEquals(
            com.cohere.transcribe.desktop.translate.MarianModelPack.EN_ZH,
            (enToTw as com.cohere.transcribe.desktop.translate.MarianRoutePlan.Direct).pack
        )

        val jaToTw = com.cohere.transcribe.desktop.translate.DesktopMarianTranslator.planRoute("ja", "zh", TargetLanguage.ZH_TW, packs)
        assertTrue(jaToTw is com.cohere.transcribe.desktop.translate.MarianRoutePlan.PivotViaEnglish)
        val pivot = jaToTw as com.cohere.transcribe.desktop.translate.MarianRoutePlan.PivotViaEnglish
        assertEquals(com.cohere.transcribe.desktop.translate.MarianModelPack.JA_EN, pivot.firstPack)
        assertEquals(com.cohere.transcribe.desktop.translate.MarianModelPack.EN_ZH, pivot.secondPack)

        val frToTw = com.cohere.transcribe.desktop.translate.DesktopMarianTranslator.planRoute("fr", "zh", TargetLanguage.ZH_TW, packs)
        assertTrue(frToTw is com.cohere.transcribe.desktop.translate.MarianRoutePlan.PivotViaEnglish)
        assertEquals(
            com.cohere.transcribe.desktop.translate.MarianModelPack.MUL_EN,
            (frToTw as com.cohere.transcribe.desktop.translate.MarianRoutePlan.PivotViaEnglish).firstPack
        )

        val enToKo = com.cohere.transcribe.desktop.translate.DesktopMarianTranslator.planRoute("en", "ko", TargetLanguage.KO, packs)
        assertTrue(enToKo is com.cohere.transcribe.desktop.translate.MarianRoutePlan.MissingPacks)
    }

    @Test
    fun realMarianMtEnZhOnnxTranslatesAndBenchmarksWhenPresent() {
        val marianDir = File("/tmp/marian_bench/en-zh")
        assumeTrue("Skipping real MarianMT ONNX benchmark when /tmp/marian_bench/en-zh is absent", marianDir.isDirectory)
        val paths = LocalTranslationModelPaths.resolveFromDirectory(marianDir)
        assumeTrue("Skipping when MarianMT ONNX files are absent", paths != null)

        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        com.cohere.transcribe.desktop.translate.MarianOnnxSession(paths!!, numThreads = threads, label = "MarianMT EN->ZH").use { session ->
            val samples = listOf(
                "The president says he's not so sure about the deal.",
                "We are developing an offline real-time speech translation application.",
                "Hello, how are you today? The weather is very nice."
            )
            for (s in samples) {
                val t0 = System.nanoTime()
                val raw = session.translateChunk(s, targetPrefixTag = null, maxNewTokens = 96)
                val ms = (System.nanoTime() - t0) / 1_000_000L
                val tw = com.cohere.transcribe.desktop.translate.OpenCcResourceLoader.toTraditional(raw)
                println("BENCH MarianMT-ONNX [no-tag] ${ms}ms: $s -> $tw")
                assertTrue("MarianMT returned blank for: $s", tw.isNotBlank())
                assertTrue("Expected Chinese script in output, got: $tw", com.cohere.transcribe.core.ScriptLanguageResolver.hasTargetScript(tw, "zh"))
            }
            // Also compare with >>cmn_Hant<< tag for verification
            val t0 = System.nanoTime()
            val tagged = session.translateChunk(samples[0], targetPrefixTag = ">>cmn_Hant<<", maxNewTokens = 96)
            val ms = (System.nanoTime() - t0) / 1_000_000L
            println("BENCH MarianMT-ONNX [>>cmn_Hant<<] ${ms}ms: ${samples[0]} -> $tagged")
        }
    }
}
