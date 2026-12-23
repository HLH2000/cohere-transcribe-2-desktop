package com.cohere.transcribe.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Real end-to-end Cohere Transcribe 2.0 Nano INT8 ONNX inference test.
 * Run with `-Dcohere.test.modelDir=/path/to/cohere_test_model`.
 */
class RealCohereTranscribe2InferenceTest {

    @Test
    fun endToEndCohereTranscribe2_enZhJaAndSilence() {
        val modelDirProp = System.getProperty("cohere.test.modelDir").orEmpty()
        assumeTrue("cohere.test.modelDir not specified; skipping real model test", modelDirProp.isNotBlank())

        val modelDir = File(modelDirProp)
        val modelPaths = ModelPaths.resolveFromDirectory(modelDir)
        assertTrue("Failed to resolve Cohere model files in ${modelDir.absolutePath}", modelPaths != null)

        val stChars = javaClass.classLoader!!.getResourceAsStream("opencc/STCharacters.txt")!!
        val stPhrases = javaClass.classLoader!!.getResourceAsStream("opencc/STPhrases.txt")!!
        val twVariants = javaClass.classLoader!!.getResourceAsStream("opencc/TWVariants.txt")
        val twPhrases = javaClass.classLoader!!.getResourceAsStream("opencc/TWPhrases.txt")
        val converter = TraditionalChineseConverter.fromOpenCcStreams(stChars, stPhrases, twVariants, twPhrases)

        CohereTranscribeEngine(
            modelPaths = modelPaths!!,
            sessionConfig = SessionConfig(numThreads = 4, allowSpinning = false, providerLabel = "CPU-Test")
        ).use { engine ->
            println("Loaded model metadata: ${engine.metadata}")
            assertEquals(16_384, engine.metadata.vocabSize)

            // 1. Real tokenizer prompt assertion against official sherpa-onnx test_onnx.py
            val tokenizer = CohereTokenizer.fromFile(modelPaths.tokensPath)
            val enPrompt = tokenizer.buildV2PromptIds(CohereLanguage.EN, TranscriptMode.VERBATIM)
            assertEquals(listOf(13764L, 7L, 4L, 5L, 221L, 62L), enPrompt.toList())
            println("Official v2 EN prompt verified: ${enPrompt.toList()}")

            // 2. Digital silence -> empty string, zero hallucination
            val silence = FloatArray(16_000 * 3)
            val silRes = engine.transcribe(silence, CohereLanguage.ZH, TranscriptMode.CLEAN)
            println("Silence result: text='${silRes.text}', tokens=${silRes.tokenCount}, time=${silRes.inferenceTimeMs}ms, ttft=${silRes.firstTokenLatencyMs}ms")
            assertEquals("", silRes.text)
            assertEquals(0, silRes.tokenCount)
            assertEquals(0L, silRes.firstTokenLatencyMs)

            // 3. English WAV (explicit EN clean + verbatim + AUTO)
            val enWav = File(modelDir, "test_wavs/en_us-1671__row_000110.wav")
            if (enWav.isFile) {
                val enAudio = WavAudioDecoder.decodeFile(enWav)
                val partials = mutableListOf<String>()
                val reportedTtft = mutableListOf<Long>()
                val reportedChunks = mutableListOf<Pair<Int, Int>>()
                val enClean = engine.transcribe(
                    enAudio,
                    CohereLanguage.EN,
                    TranscriptMode.CLEAN,
                    onPartialText = { partials.add(it) },
                    onFirstToken = { reportedTtft.add(it) },
                    onChunkProgress = { done, total -> reportedChunks.add(done to total) }
                )
                val enVerbatim = engine.transcribe(enAudio, CohereLanguage.EN, TranscriptMode.VERBATIM)
                val enAuto = engine.transcribe(enAudio, CohereLanguage.AUTO, TranscriptMode.CLEAN)
                println("EN (clean):    '${enClean.text}' | dur=${"%.2f".format(enClean.audioDurationSec)}s | inf=${enClean.inferenceTimeMs}ms | feat=${enClean.featureTimeMs}ms | enc=${enClean.encoderTimeMs}ms | dec=${enClean.decoderTimeMs}ms | ttft=${enClean.firstTokenLatencyMs}ms | rtf=${"%.3f".format(enClean.rtf)} | tokens=${enClean.tokenCount} | partials=${partials.size}")
                println("EN (verbatim): '${enVerbatim.text}' | ttft=${enVerbatim.firstTokenLatencyMs}ms | tokens=${enVerbatim.tokenCount}")
                println("EN (auto):     '${enAuto.text}' | ttft=${enAuto.firstTokenLatencyMs}ms | tokens=${enAuto.tokenCount}")
                assertTrue("EN clean transcript should not be blank", enClean.text.isNotBlank())
                assertTrue("EN verbatim transcript should not be blank", enVerbatim.text.isNotBlank())
                assertTrue("EN auto transcript should not be blank", enAuto.text.isNotBlank())
                assertTrue("Streaming partial callbacks should fire", partials.isNotEmpty())
                assertTrue("onFirstToken callback should fire once", reportedTtft.size == 1 && reportedTtft[0] == enClean.firstTokenLatencyMs)
                assertTrue("onChunkProgress should report completion", reportedChunks.isNotEmpty() && reportedChunks.last().first == reportedChunks.last().second)
                assertTrue("EN TTFT must be > 0 and <= inferenceTimeMs", enClean.firstTokenLatencyMs in 1L..enClean.inferenceTimeMs)
                assertTrue("EN encoderTimeMs must be > 0", enClean.encoderTimeMs > 0L)
                assertTrue("EN decoderTimeMs must be > 0", enClean.decoderTimeMs > 0L)
                assertTrue("EN transcript should contain ASCII letters", enClean.text.any { it in 'a'..'z' || it in 'A'..'Z' })
            }

            // 4. Mandarin Chinese WAV (ZH + AUTO + OpenCC Traditional conversion)
            val zhWav = File(modelDir, "test_wavs/cmn_hans_cn-1759__row_000709.wav")
            if (zhWav.isFile) {
                val zhAudio = WavAudioDecoder.decodeFile(zhWav)
                val zhRes = engine.transcribe(zhAudio, CohereLanguage.ZH, TranscriptMode.CLEAN)
                val zhAuto = engine.transcribe(zhAudio, CohereLanguage.AUTO, TranscriptMode.CLEAN)
                val zhTw = converter.convert(zhRes.text)
                println("ZH (zh):       '${zhRes.text}' | dur=${"%.2f".format(zhRes.audioDurationSec)}s | inf=${zhRes.inferenceTimeMs}ms | feat=${zhRes.featureTimeMs}ms | enc=${zhRes.encoderTimeMs}ms | dec=${zhRes.decoderTimeMs}ms | ttft=${zhRes.firstTokenLatencyMs}ms | rtf=${"%.3f".format(zhRes.rtf)} | tokens=${zhRes.tokenCount}")
                println("ZH -> TW:      '$zhTw'")
                println("ZH (auto):     '${zhAuto.text}' | tokens=${zhAuto.tokenCount}")
                assertTrue("ZH transcript should not be blank", zhRes.text.isNotBlank())
                assertTrue("ZH auto transcript should not be blank", zhAuto.text.isNotBlank())
                assertTrue("ZH TTFT must be > 0 and <= inferenceTimeMs", zhRes.firstTokenLatencyMs in 1L..zhRes.inferenceTimeMs)
                assertTrue("ZH encoderTimeMs must be > 0", zhRes.encoderTimeMs > 0L)
                assertTrue("ZH decoderTimeMs must be > 0", zhRes.decoderTimeMs > 0L)
                assertTrue("ZH transcript should contain CJK characters", zhRes.text.any { it.code in 0x4E00..0x9FFF })
                assertTrue("ZH->TW transcript should not be blank", zhTw.isNotBlank())
            }

            // 5. Japanese WAV (JA + AUTO)
            val jaWav = File(modelDir, "test_wavs/ja_jp-1744__row_000641.wav")
            if (jaWav.isFile) {
                val jaAudio = WavAudioDecoder.decodeFile(jaWav)
                val jaRes = engine.transcribe(jaAudio, CohereLanguage.JA, TranscriptMode.CLEAN)
                val jaAuto = engine.transcribe(jaAudio, CohereLanguage.AUTO, TranscriptMode.CLEAN)
                println("JA (ja):       '${jaRes.text}' | dur=${"%.2f".format(jaRes.audioDurationSec)}s | inf=${jaRes.inferenceTimeMs}ms | feat=${jaRes.featureTimeMs}ms | enc=${jaRes.encoderTimeMs}ms | dec=${jaRes.decoderTimeMs}ms | ttft=${jaRes.firstTokenLatencyMs}ms | rtf=${"%.3f".format(jaRes.rtf)} | tokens=${jaRes.tokenCount}")
                println("JA (auto):     '${jaAuto.text}' | tokens=${jaAuto.tokenCount}")
                assertTrue("JA transcript should not be blank", jaRes.text.isNotBlank())
                assertTrue("JA auto transcript should not be blank", jaAuto.text.isNotBlank())
                assertTrue("JA TTFT must be > 0 and <= inferenceTimeMs", jaRes.firstTokenLatencyMs in 1L..jaRes.inferenceTimeMs)
                assertTrue("JA encoderTimeMs must be > 0", jaRes.encoderTimeMs > 0L)
                assertTrue("JA decoderTimeMs must be > 0", jaRes.decoderTimeMs > 0L)
                assertTrue("JA transcript should contain Japanese characters", jaRes.text.any { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF })
            }

            // 6. Repeat determinism + direct zero KV-cache buffer immutability check
            if (enWav.isFile) {
                val enAudio = WavAudioDecoder.decodeFile(enWav)
                val first = engine.transcribe(enAudio, CohereLanguage.EN, TranscriptMode.CLEAN)
                val second = engine.transcribe(enAudio, CohereLanguage.EN, TranscriptMode.CLEAN)
                assertEquals("Repeated runs must produce identical text", first.text, second.text)
                assertTrue("Reusable direct zero KV-cache buffer must remain strictly zeroed", engine.isZeroCacheIntact())
                println("Repeat determinism & zero KV-cache integrity PASSED (run1=${first.inferenceTimeMs}ms, run2=${second.inferenceTimeMs}ms)")
            } else {
                assertTrue("Reusable direct zero KV-cache buffer must remain strictly zeroed", engine.isZeroCacheIntact())
            }
        }
    }
}
