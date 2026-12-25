package com.cohere.transcribe.translator

import com.cohere.transcribe.core.CohereLanguage
import com.cohere.transcribe.core.ScriptLanguageResolver
import com.cohere.transcribe.core.StickyLanguageTracker
import com.cohere.transcribe.translator.model.QwenLlmModelVariant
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
    fun qwenCatalog_hasValid08B_2B_4B_DownloadSpecs() {
        val m08 = QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M
        val m2 = QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M
        val m4 = QwenLlmModelVariant.QWEN_3_5_4B_Q4_K_M
        val custom = QwenLlmModelVariant.CUSTOM_GGUF

        assertTrue(m08.isBuiltInDownload && m2.isBuiltInDownload && m4.isBuiltInDownload)
        assertFalse(custom.isBuiltInDownload)

        for (v in listOf(m08, m2, m4)) {
            assertTrue(
                "Expected HF unsloth Qwen3.5 URL for $v, got ${v.downloadUrl}",
                v.downloadUrl.startsWith("https://huggingface.co/unsloth/Qwen3.5-")
            )
            assertTrue(v.fileName.endsWith(".gguf"))
            assertTrue(v.expectedSizeBytes > 400_000_000L)
        }

        assertEquals(QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M, QwenLlmModelVariant.fromId("unknown"))
        assertEquals(QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M, QwenLlmModelVariant.fromId("qwen3_5_2b_q4km"))
        assertEquals(QwenLlmModelVariant.QWEN_3_5_4B_Q4_K_M, QwenLlmModelVariant.fromId("qwen3_5_4b_q4km"))
        assertEquals(TranslatorBackend.LOCAL_QWEN, TranslatorBackend.fromId("local_qwen"))
    }

    @Test
    fun qwenPromptHelper_buildsConciseNonThinkingTemplateGuardsHintsAndCleansOutput() {
        val promptAuto = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "Hello world",
            sourceHint = CohereLanguage.AUTO,
            targetLanguage = TargetLanguage.ZH_TW
        )
        val systemAuto = promptAuto.substringAfter("<|im_start|>system\n").substringBefore("<|im_end|>")
        assertTrue(systemAuto.contains("台灣繁體中文"))
        assertTrue(promptAuto.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))

        val promptJa = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "おはようございます",
            sourceHint = CohereLanguage.JA,
            targetLanguage = TargetLanguage.ZH_TW
        )
        val systemJa = promptJa.substringAfter("<|im_start|>system\n").substringBefore("<|im_end|>")
        assertEquals(systemAuto, systemJa)

        // Contradicting stale ZH hint on English CNN sentence must share identical invariant system prompt
        val promptGuarded = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "The president says he's not so",
            sourceHint = CohereLanguage.ZH,
            targetLanguage = TargetLanguage.ZH_TW
        )
        val systemLine = promptGuarded.substringAfter("<|im_start|>system\n").substringBefore("<|im_end|>")
        assertEquals(systemAuto, systemLine)
        assertFalse("System prompt must not say from Chinese for English text: $systemLine", systemLine.contains("from Chinese"))

        val strictZh = QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "The president says he's not so",
            sourceHint = CohereLanguage.EN,
            targetLanguage = TargetLanguage.ZH_TW,
            strictRetry = true
        )
        assertTrue(strictZh.contains("嚴禁保留"))

        val maxTokEnToZh = QwenPromptHelper.computeMaxTokens("The president says he's not so", TargetLanguage.ZH_TW)
        assertTrue("Expected compact maxTokens for EN->ZH, got $maxTokEnToZh", maxTokEnToZh in 48..100)

        assertEquals(
            "你好，今天天氣很好。",
            QwenPromptHelper.cleanTranslationOutput("<think>\nThinking...\n</think>\n\n你好，今天天氣很好。<|im_end|>")
        )
        assertEquals(
            "Hello world",
            QwenPromptHelper.cleanTranslationOutput("```text\nHello world\n```<|endoftext|>")
        )
        assertEquals(
            "測試",
            QwenPromptHelper.cleanTranslationOutput("測試<think>unclosed reasoning")
        )
        assertEquals(
            "總統說他並非如此。",
            QwenPromptHelper.cleanTranslationOutput("\n\n總統說他並非如此。\n\n補充說明不應出現。")
        )
    }

    @Test
    fun stickyLanguageTracker_unlocksFromZhWhenEnglishDetectedConsecutively() {
        val tracker = StickyLanguageTracker()
        val lockedZh = tracker.observe(
            configured = CohereLanguage.AUTO,
            detectedCode = "zh",
            confidence = 0.95f,
            textLength = 12
        )
        assertEquals(CohereLanguage.ZH, lockedZh)
        assertEquals(CohereLanguage.ZH, tracker.effectiveLanguage(CohereLanguage.AUTO))

        // First English utterance starts switch streak, second unlocks from ZH -> EN
        val afterFirstEn = tracker.observe(
            configured = CohereLanguage.AUTO,
            detectedCode = "en",
            confidence = 0.95f,
            textLength = 28
        )
        assertEquals(CohereLanguage.ZH, afterFirstEn)

        val afterSecondEn = tracker.observe(
            configured = CohereLanguage.AUTO,
            detectedCode = "en",
            confidence = 0.95f,
            textLength = 32
        )
        assertEquals(CohereLanguage.EN, afterSecondEn)
        assertEquals(CohereLanguage.EN, tracker.effectiveLanguage(CohereLanguage.AUTO))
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
    fun realQwen35_0_8B_gguf_streamsSixUtterancesIncludingCnnSentencesWhenPresent() {
        val modelFile = File("/tmp/qwen35/Qwen3.5-0.8B-Q4_K_M.gguf")
        assumeTrue("Skipping real Qwen3.5 GGUF test because ${modelFile.absolutePath} is absent", modelFile.isFile)
        assertTrue("Invalid GGUF magic header in ${modelFile.absolutePath}", QwenLlmModelVariant.hasGgufMagic(modelFile))

        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        QwenLlamaSession(modelFile = modelFile, numThreads = threads, label = "Qwen3.5 0.8B Test").use { session ->
            val cases = listOf(
                Triple(CohereLanguage.AUTO, TargetLanguage.ZH_TW, "The president says he's not so"),
                Triple(CohereLanguage.EN, TargetLanguage.ZH_TW, "Trump threatens to veto AI chips export bill despite unanimous support."),
                Triple(CohereLanguage.ZH, TargetLanguage.ZH_TW, "The president says he's not so"),
                Triple(CohereLanguage.JA, TargetLanguage.ZH_TW, "今日の会議は午後三時からです。"),
                Triple(CohereLanguage.KO, TargetLanguage.ZH_TW, "안녕하세요, 오늘 날씨가 정말 좋네요."),
                Triple(CohereLanguage.ZH, TargetLanguage.EN, "今天天氣很好，我們去公園散步吧。")
            )

            for ((src, tgt, text) in cases) {
                val partials = AtomicInteger(0)
                val firstTokenMs = AtomicLong(-1L)
                val t0 = System.nanoTime()
                val out = session.translateChunk(
                    text = text,
                    sourceHint = src,
                    targetLanguage = tgt,
                    onPartialText = { partial ->
                        if (partial.isNotBlank()) {
                            val count = partials.incrementAndGet()
                            if (count == 1) {
                                firstTokenMs.set((System.nanoTime() - t0) / 1_000_000L)
                            }
                        }
                    }
                )
                val ms = (System.nanoTime() - t0) / 1_000_000L
                val ttft = firstTokenMs.get()
                println("Qwen3.5-0.8B [$src -> ${tgt.code}] total=${ms}ms ttft=${ttft}ms partials=${partials.get()}: $out")

                assertTrue("Output must not be blank for [$src -> ${tgt.code}]", out.isNotBlank())
                assertTrue(
                    "Expected >=2 streamed partial updates for [$src -> ${tgt.code}], got ${partials.get()} ($out)",
                    partials.get() >= 2
                )
                if (tgt == TargetLanguage.ZH_TW) {
                    assertTrue(
                        "Expected Chinese target script for [$src -> ${tgt.code}], got: $out",
                        ScriptLanguageResolver.hasTargetScript(out, "zh")
                    )
                }
                val checkSrc = if (src == CohereLanguage.AUTO || ScriptLanguageResolver.isPureLatinForNonLatinHint(text, src)) {
                    "en"
                } else {
                    src.code
                }
                assertFalse(
                    "Output looks untranslated for [$src -> ${tgt.code}]: $out",
                    ScriptLanguageResolver.looksUntranslated(text, out, checkSrc, tgt.code)
                )
                assertFalse("Output leaked <think> tag: $out", out.contains("<think>", ignoreCase = true))
                assertFalse("Output leaked <|im_end|> tag: $out", out.contains("<|im_end|>"))
            }
        }
    }
}
