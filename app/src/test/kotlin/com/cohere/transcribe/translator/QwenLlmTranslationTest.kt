package com.cohere.transcribe.translator

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.StickyLanguageTracker
import com.cohere.transcribe.translator.model.LlmPromptFamily
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
import com.cohere.transcribe.translator.translate.BergamotLanguageRouter
import com.cohere.transcribe.translator.translate.BergamotRoute
import com.cohere.transcribe.translator.translate.QwenLlamaSession
import com.cohere.transcribe.translator.translate.QwenPromptHelper
import com.cohere.transcribe.translator.translate.TargetLanguage
import com.cohere.transcribe.translator.translate.TranslatorBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class QwenLlmTranslationTest {

    @Test
    fun llmCatalog_hasOnlyTwoBuiltInQwenModelsAndCoreLanguageDetector() {
        val builtIns = QwenLlmModelVariant.entries.filter { it.isBuiltInDownload }
        assertEquals(
            listOf(
                QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M,
                QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M
            ),
            builtIns
        )
        for (v in builtIns) {
            assertTrue("$v URL must be HuggingFace https: ${v.downloadUrl}", v.downloadUrl.startsWith("https://huggingface.co/"))
            assertTrue("$v must end with .gguf", v.fileName.endsWith(".gguf"))
            assertTrue("$v size must be > 400 MB", v.expectedSizeBytes > 400_000_000L)
            assertEquals(LlmPromptFamily.QWEN_NON_THINKING, v.promptFamily)
        }
        assertFalse(QwenLlmModelVariant.CUSTOM_GGUF.isBuiltInDownload)

        assertEquals(QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M, QwenLlmModelVariant.fromId("qwen3_5_0_8b_q4km"))
        assertEquals(QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M, QwenLlmModelVariant.fromId("qwen3_5_2b_q4km"))
        // Legacy removed variants safely migrate to default Qwen3.5 0.8B
        assertEquals(QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M, QwenLlmModelVariant.fromId("lfm2_5_350m_q4km"))
        assertEquals(QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M, QwenLlmModelVariant.fromId("gemma3_270m_it_qat_q4km"))
        assertEquals(QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M, QwenLlmModelVariant.fromId("qwen3_0_6b_q4km"))
        assertEquals(QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M, QwenLlmModelVariant.fromId("unknown"))

        // Legacy mlkit_offline migrates cleanly to promoted BERGAMOT_MARIAN
        assertEquals(TranslatorBackend.BERGAMOT_MARIAN, TranslatorBackend.fromId("mlkit_offline"))
        assertEquals(TranslatorBackend.BERGAMOT_MARIAN, TranslatorBackend.fromId("bergamot_marian"))
        assertEquals(TranslatorBackend.LOCAL_QWEN, TranslatorBackend.fromId("local_qwen"))

        assertEquals(LlmPromptFamily.GEMMA_TURN, QwenPromptHelper.detectPromptFamily("gemma3", null, "custom.gguf"))
        assertEquals(LlmPromptFamily.CHATML_PLAIN, QwenPromptHelper.detectPromptFamily("lfm2", null, "custom.gguf"))
        assertEquals(LlmPromptFamily.QWEN_NON_THINKING, QwenPromptHelper.detectPromptFamily("qwen3", null, "custom.gguf"))
        assertEquals(LlmPromptFamily.QWEN_NON_THINKING, QwenPromptHelper.detectPromptFamily("qwen35", "<think>", "custom.gguf"))

        // Verify shared core OfflineLanguageDetector (replaced ML Kit language-id)
        assertEquals("zh", com.cohere.transcribe.core.OfflineLanguageDetector.detect("今天天氣很好，我們去公園散步吧。", CohereLanguage.AUTO).baseCode)
        assertEquals("ja", com.cohere.transcribe.core.OfflineLanguageDetector.detect("今日の会議は午後三時からです。", CohereLanguage.AUTO).baseCode)
        assertEquals("ko", com.cohere.transcribe.core.OfflineLanguageDetector.detect("안녕하세요 오늘 날씨가 정말 좋네요", CohereLanguage.AUTO).baseCode)
        assertEquals("en", com.cohere.transcribe.core.OfflineLanguageDetector.detect("The president says he's not so sure about the deal.", CohereLanguage.AUTO).baseCode)
    }

    @Test
    fun bergamotLanguageRouter_mapsAll15TargetsAndPlansDirectAndPivotRoutes() {
        assertEquals("zh-Hant", BergamotLanguageRouter.mapTargetTag(TargetLanguage.ZH_TW))
        assertEquals("zh-Hans", BergamotLanguageRouter.mapTargetTag(TargetLanguage.ZH_CN))
        for (tgt in TargetLanguage.entries) {
            val tag = BergamotLanguageRouter.mapTargetTag(tgt)
            assertTrue("Target tag blank for $tgt", tag.isNotBlank())
        }
        assertEquals("zh-Hant", BergamotLanguageRouter.mapSourceTag("zh-TW"))
        assertEquals("zh-Hant", BergamotLanguageRouter.mapSourceTag("zh", preferTraditionalSource = true))
        assertEquals("zh-Hans", BergamotLanguageRouter.mapSourceTag("zh", preferTraditionalSource = false))

        assertEquals(BergamotRoute.SameLanguage, BergamotLanguageRouter.planRoute("zh-Hans", "zh-Hant"))
        assertEquals(BergamotRoute.SameLanguage, BergamotLanguageRouter.planRoute("en", "en"))
        assertEquals(BergamotRoute.Direct("en", "zh-Hant"), BergamotLanguageRouter.planRoute("en", "zh-Hant"))
        assertEquals(BergamotRoute.Direct("zh-Hant", "en"), BergamotLanguageRouter.planRoute("zh-Hant", "en"))
        assertEquals(BergamotRoute.Direct("ja", "en"), BergamotLanguageRouter.planRoute("ja", "en"))
        assertEquals(BergamotRoute.Pivot("ja", "en", "en", "zh-Hant"), BergamotLanguageRouter.planRoute("ja", "zh-Hant"))
        assertEquals(BergamotRoute.Pivot("ko", "en", "en", "zh-Hant"), BergamotLanguageRouter.planRoute("ko", "zh-Hant"))
        assertEquals(BergamotRoute.Pivot("it", "en", "en", "zh-Hant"), BergamotLanguageRouter.planRoute("it", "zh-Hant"))

        assertTrue(BergamotLanguageRouter.CURATED_PAIRS.any { it.key == "en->zh-Hant" })
        assertTrue(BergamotLanguageRouter.CURATED_PAIRS.any { it.key == "zh-Hant->en" })
        assertTrue(BergamotLanguageRouter.CURATED_PAIRS.all { it.approxSizeMb in 15..80 })

        // Verify Foxlet v0.5.0 runtime stdlib dependency (Kotlin 2.4.10 SpillingKt) is present on runtime classpath
        Class.forName("kotlin.coroutines.jvm.internal.SpillingKt")
        Class.forName("io.github.yinvoker.foxlet.Foxlet")
    }

    @Test
    fun qwenPromptHelper_supportsAllThreePromptFamiliesAndTokenCleaning() {
        val promptQwen = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "Hello world",
            sourceHint = CohereLanguage.AUTO,
            targetLanguage = TargetLanguage.ZH_TW,
            promptFamily = LlmPromptFamily.QWEN_NON_THINKING
        )
        val systemQwen = promptQwen.substringAfter("<|im_start|>system\n").substringBefore("<|im_end|>")
        assertTrue(systemQwen.contains("台灣繁體中文"))
        assertTrue(promptQwen.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))

        val promptJa = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "おはようございます",
            sourceHint = CohereLanguage.JA,
            targetLanguage = TargetLanguage.ZH_TW,
            promptFamily = LlmPromptFamily.QWEN_NON_THINKING
        )
        assertEquals(systemQwen, promptJa.substringAfter("<|im_start|>system\n").substringBefore("<|im_end|>"))

        val promptLfm = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "Hello world",
            sourceHint = CohereLanguage.EN,
            targetLanguage = TargetLanguage.ZH_TW,
            promptFamily = LlmPromptFamily.CHATML_PLAIN
        )
        assertTrue(promptLfm.endsWith("<|im_start|>assistant\n"))
        assertFalse(promptLfm.contains("<think>"))
        assertFalse(promptLfm.contains("<|startoftext|>"))

        val promptGemma = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "The president says he's not so",
            sourceHint = CohereLanguage.EN,
            targetLanguage = TargetLanguage.ZH_TW,
            promptFamily = LlmPromptFamily.GEMMA_TURN
        )
        assertTrue(promptGemma.startsWith("<start_of_turn>user\n"))
        assertTrue(promptGemma.contains("<end_of_turn>\n<start_of_turn>model\nThe Chinese translation is:\n\n"))
        assertFalse(promptGemma.contains("<bos>"))
        assertTrue(QwenPromptHelper.stopStringsForFamily(LlmPromptFamily.GEMMA_TURN).contains("<end_of_turn>"))

        val strictZh = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "The president says he's not so",
            sourceHint = CohereLanguage.EN,
            targetLanguage = TargetLanguage.ZH_TW,
            strictRetry = true,
            promptFamily = LlmPromptFamily.QWEN_NON_THINKING
        )
        assertTrue(strictZh.contains("嚴禁保留"))

        assertEquals(
            "你好，今天天氣很好。",
            QwenPromptHelper.cleanTranslationOutput("<|startoftext|><think>\nThinking...\n</think>\n\n你好，今天天氣很好。<|im_end|>")
        )
        assertEquals(
            "總統說他並非如此。",
            QwenPromptHelper.cleanTranslationOutput("總統說他並非如此。<end_of_turn><eos><start_of_turn>user\nnext")
        )
        assertEquals(
            "總統說他並非如此。",
            QwenPromptHelper.cleanTranslationOutput("\n\n總統說他並非如此。\n\n補充說明不應出現。")
        )
        assertEquals(
            "今天会议是下午三点。",
            QwenPromptHelper.cleanTranslationOutput("**今天会议是下午三点。**")
        )
        assertEquals(
            "Today it's nice.",
            QwenPromptHelper.cleanTranslationOutput("\"Today it's nice.\"")
        )
    }

    @Test
    fun stickyLanguageTracker_unlocksFromZhWhenEnglishDetectedConsecutively() {
        val tracker = StickyLanguageTracker()
        assertEquals(CohereLanguage.ZH, tracker.observe(CohereLanguage.AUTO, "zh", 0.95f, 12))
        assertEquals(CohereLanguage.ZH, tracker.observe(CohereLanguage.AUTO, "en", 0.95f, 28))
        assertEquals(CohereLanguage.EN, tracker.observe(CohereLanguage.AUTO, "en", 0.95f, 32))
    }

    @Test
    fun ggufMagicValidator_acceptsValidHeaderAndRejectsInvalid() {
        val valid = Files.createTempFile("qwen_valid_", ".gguf").toFile()
        val invalid = Files.createTempFile("qwen_invalid_", ".gguf").toFile()
        try {
            valid.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0))
            invalid.writeText("<html>404 Not Found</html>")
            assertTrue(QwenLlmModelVariant.hasGgufMagic(valid))
            assertFalse(QwenLlmModelVariant.hasGgufMagic(invalid))
        } finally {
            valid.delete()
            invalid.delete()
        }
    }

    @Test
    fun realLfm25_350M_gguf_benchmarksWhenPresent() {
        runRealGgufBenchmark(
            tag = "LFM2.5-350M",
            file = File("/tmp/llm_bench/LFM2.5-350M-Q4_K_M.gguf"),
            family = LlmPromptFamily.CHATML_PLAIN,
            requireJapaneseChinese = false
        )
    }

    @Test
    fun realGemma3_270M_gguf_benchmarksWhenPresent() {
        runRealGgufBenchmark(
            tag = "Gemma3-270M-IT",
            file = File("/tmp/llm_bench/gemma-3-270m-it-qat-Q4_K_M.gguf"),
            family = LlmPromptFamily.GEMMA_TURN,
            requireJapaneseChinese = true
        )
    }

    @Test
    fun realQwen3_0_6B_gguf_benchmarksWhenPresent() {
        runRealGgufBenchmark(
            tag = "Qwen3-0.6B",
            file = File("/tmp/llm_bench/Qwen3-0.6B-Q4_K_M.gguf"),
            family = LlmPromptFamily.QWEN_NON_THINKING,
            requireJapaneseChinese = true
        )
    }

    @Test
    fun realQwen35_0_8B_gguf_streamsSixUtterancesWhenPresent() {
        runRealGgufBenchmark(
            tag = "Qwen3.5-0.8B",
            file = File("/tmp/qwen35/Qwen3.5-0.8B-Q4_K_M.gguf"),
            family = LlmPromptFamily.QWEN_NON_THINKING,
            requireJapaneseChinese = true
        )
    }

    private fun runRealGgufBenchmark(
        tag: String,
        file: File,
        family: LlmPromptFamily,
        requireJapaneseChinese: Boolean
    ) {
        assumeTrue("Skipping real $tag GGUF test because ${file.absolutePath} is absent", file.isFile)
        assertTrue("Invalid GGUF magic header in ${file.absolutePath}", QwenLlmModelVariant.hasGgufMagic(file))

        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        QwenLlamaSession(modelFile = file, numThreads = threads, label = tag, promptFamily = family).use { session ->
            val cases = listOf(
                Triple(CohereLanguage.EN, TargetLanguage.ZH_TW, "The president says he's not so"),
                Triple(CohereLanguage.EN, TargetLanguage.ZH_TW, "Trump threatens to veto AI chips export bill despite unanimous support."),
                Triple(CohereLanguage.JA, TargetLanguage.ZH_TW, "今日の会議は午後三時からです。"),
                Triple(CohereLanguage.ZH, TargetLanguage.EN, "今天天氣很好，我們去公園散步吧。")
            )
            for ((src, tgt, text) in cases) {
                val partials = AtomicInteger(0)
                val firstTokenMs = AtomicLong(-1L)
                val t0 = System.nanoTime()
                var out = session.translateChunk(
                    text = text,
                    sourceHint = src,
                    targetLanguage = tgt,
                    onPartialText = { p ->
                        if (p.isNotBlank() && partials.incrementAndGet() == 1) {
                            firstTokenMs.set((System.nanoTime() - t0) / 1_000_000L)
                        }
                    }
                )
                var retried = false
                if (out.isBlank() || ScriptLanguageResolver.looksUntranslated(text, out, src.code, tgt.code)) {
                    retried = true
                    val retryOut = session.translateChunk(
                        text = text,
                        sourceHint = src,
                        targetLanguage = tgt,
                        strictRetry = true,
                        usePromptCache = false
                    )
                    if (retryOut.isNotBlank()) {
                        out = retryOut
                    }
                }
                val totalMs = (System.nanoTime() - t0) / 1_000_000L
                val retryTag = if (retried) " [RETRY]" else ""
                println("BENCH $tag [$src -> ${tgt.code}]$retryTag total=${totalMs}ms ttft=${firstTokenMs.get()}ms partials=${partials.get()}: $out")

                assertTrue("$tag returned blank for [$src -> ${tgt.code}]", out.isNotBlank())
                assertFalse("$tag leaked <think>: $out", out.contains("<think>", ignoreCase = true))
                assertFalse("$tag leaked <|im_end|>: $out", out.contains("<|im_end|>"))
                assertFalse("$tag leaked <end_of_turn>: $out", out.contains("<end_of_turn>"))
                if (src == CohereLanguage.EN && tgt == TargetLanguage.ZH_TW) {
                    assertTrue(
                        "$tag EN->ZH_TW must contain Chinese script, got: $out",
                        ScriptLanguageResolver.hasTargetScript(out, "zh")
                    )
                }
                if (src == CohereLanguage.JA && tgt == TargetLanguage.ZH_TW && requireJapaneseChinese) {
                    assertFalse(
                        "$tag JA->ZH_TW looks untranslated: $out",
                        ScriptLanguageResolver.looksUntranslated(text, out, "ja", "zh-TW")
                    )
                }
            }
        }
    }
}
