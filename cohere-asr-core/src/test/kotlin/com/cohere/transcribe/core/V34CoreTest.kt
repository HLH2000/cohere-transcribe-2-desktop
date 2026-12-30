package com.cohere.transcribe.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File

class V34CoreTest {
    private val expDir = File(
        "/home/antigravity/.gemini/jetski/brain/v1/default/jetski_remote_agents_3p_devbox/9ac5204f-13a1-472c-a3fa-ce35a0d29ecd/scratch/v34_exp"
    )

    @Test
    fun wavBenchmarkReaderLoadsBundledPresets() {
        val en = WavBenchmarkReader.readBundledPreset("en")
        val ja = WavBenchmarkReader.readBundledPreset("ja")
        val zh = WavBenchmarkReader.readBundledPreset("zh")
        assertEquals(16_000, en.sampleRate)
        assertTrue(en.durationSec in 6.5..7.5)
        assertTrue(ja.durationSec in 6.5..7.5)
        assertTrue(zh.durationSec in 5.0..6.0)
    }

    @Test
    fun senseVoiceFbankShapeAndLfr() {
        val negMean = FloatArray(560) { 0f }
        val invStd = FloatArray(560) { 1f }
        val ext = SenseVoiceFbankExtractor(negMean, invStd, lfrWindowSize = 7, lfrWindowShift = 6, normalizeSamples = 0)
        val audio = FloatArray(16_000) { 0.1f * kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * it / 16_000.0).toFloat() }
        val feats = ext.extract(audio)
        assertEquals(560, feats.featureDim)
        // 1 + (16000 - 400)/160 = 98 frames -> ceil(98 / 6) = 17 LFR frames
        assertEquals(17, feats.numFrames)
        assertEquals(17 * 560, feats.data.size)
        assertTrue(feats.data.all { it.isFinite() })
    }

    @Test
    fun localAgreementStabilizesWordBoundary() {
        val st = LocalAgreementStabilizer()
        val s1 = st.observe("Hello world this is")
        assertEquals("", s1.stablePrefix)
        val s2 = st.observe("Hello world this should work")
        assertEquals("Hello world this", s2.stablePrefix)
        assertEquals("should work", s2.tentativeSuffix)
        st.reset()
        val s3 = st.observe("New sentence")
        assertEquals("", s3.stablePrefix)
    }

    @Test
    fun dualModelReconcilerPrefersCohereAndSuppressesGhosts() {
        val ghost = DualModelReconciler.reconcile(
            draftText = "",
            draftIsSpeech = false,
            cohereText = "",
            cohereAvgLogProb = -3.0f,
            cohereNoSpeechProb = 0.8f
        )
        assertEquals("", ghost.finalText)
        assertFalse(ghost.shouldRetranslate)

        val punctOnly = DualModelReconciler.reconcile(
            draftText = "Hello world",
            draftIsSpeech = true,
            cohereText = "Hello, world.",
            cohereAvgLogProb = -0.3f,
            cohereNoSpeechProb = 0.05f
        )
        assertEquals("Hello, world.", punctOnly.finalText)
        assertFalse(punctOnly.shouldUpdateDisplay)
        assertFalse(punctOnly.shouldRetranslate)

        val substantive = DualModelReconciler.reconcile(
            draftText = "50 pieces of code",
            draftIsSpeech = true,
            cohereText = "fifty pieces of gold.",
            cohereAvgLogProb = -0.25f,
            cohereNoSpeechProb = 0.02f
        )
        assertTrue(substantive.shouldUpdateDisplay)
        assertTrue(substantive.shouldRetranslate)

        val fallback = DualModelReconciler.reconcile(
            draftText = "開飯時間早上9點",
            draftIsSpeech = true,
            cohereText = "",
            cohereAvgLogProb = -3.0f,
            cohereNoSpeechProb = 0.1f
        )
        assertEquals("開飯時間早上9點", fallback.finalText)
        assertEquals("SenseVoice", fallback.sourceBadge)
    }

    @Test
    fun incrementalClauseTranslatorReusesPrefixAndRespectsBypassCache() {
        val translator = IncrementalClauseTranslator()
        var callCount = 0
        val rawFn: (String) -> String = { piece ->
            callCount++
            "[$callCount:$piece]"
        }

        // Comma-separated single sentence must stay intact (never break SOV<->SVO reordering)
        val commaOnly = IncrementalClauseTranslator.splitIntoClauses("Hello everyone today, welcome to the live stream,")
        assertEquals(1, commaOnly.size)

        val r1 = translator.translateIncremental(
            text = "Hello everyone today! Welcome to the live stream?",
            srcCode = "en",
            tgtCode = "zh-TW",
            backendTag = "ct2",
            isInterim = true,
            bypassCache = false,
            translateRaw = rawFn
        )
        assertEquals(2, r1.totalClauseCount)
        assertEquals(2, callCount)

        val r2 = translator.translateIncremental(
            text = "Hello everyone today! Welcome to the live stream? Let us begin now!",
            srcCode = "en",
            tgtCode = "zh-TW",
            backendTag = "ct2",
            isInterim = false,
            bypassCache = false,
            translateRaw = rawFn
        )
        assertEquals(2, r2.reusedClauseCount)
        assertEquals(3, r2.totalClauseCount)
        assertEquals(3, callCount)

        val beforeBypass = callCount
        translator.translateIncremental(
            text = "Hello everyone. Welcome to the stream. Let us begin now.",
            srcCode = "en",
            tgtCode = "zh-TW",
            backendTag = "ct2",
            isInterim = false,
            bypassCache = true,
            translateRaw = rawFn
        )
        translator.translateIncremental(
            text = "Hello everyone. Welcome to the stream. Let us begin now.",
            srcCode = "en",
            tgtCode = "zh-TW",
            backendTag = "ct2",
            isInterim = false,
            bypassCache = true,
            translateRaw = rawFn
        )
        assertEquals(beforeBypass + 2, callCount)
    }

    @Test
    fun realSenseVoiceEngineMatchesPhase1Transcripts() {
        val paths = SenseVoiceModelPaths.resolveFromDirectory(File(expDir, "sensevoice"))
        Assume.assumeTrue("Local SenseVoice model not present in scratch dir", paths != null && paths.existsAll())

        SenseVoiceEngine(paths!!, numThreads = 4).use { engine ->
            val en = engine.transcribe(WavBenchmarkReader.readBundledPreset("en").samples, CohereLanguage.AUTO)
            val ja = engine.transcribe(WavBenchmarkReader.readBundledPreset("ja").samples, CohereLanguage.AUTO)
            val zh = engine.transcribe(WavBenchmarkReader.readBundledPreset("zh").samples, CohereLanguage.AUTO)

            println("KT SenseVoice [en] (${en.inferenceTimeMs}ms, RTF=${"%.3f".format(en.rtf)}, lang=${en.detectedLanguageCode}, ev=${en.eventTag}): ${en.text}")
            println("KT SenseVoice [ja] (${ja.inferenceTimeMs}ms, RTF=${"%.3f".format(ja.inferenceTimeMs / 1000.0 / ja.audioDurationSec)}, lang=${ja.detectedLanguageCode}, ev=${ja.eventTag}): ${ja.text}")
            println("KT SenseVoice [zh] (${zh.inferenceTimeMs}ms, RTF=${"%.3f".format(zh.rtf)}, lang=${zh.detectedLanguageCode}, ev=${zh.eventTag}): ${zh.text}")

            assertTrue("Expected English chieftain transcript, got: ${en.text}", en.text.contains("chieftain", ignoreCase = true))
            assertTrue("Expected Japanese bento transcript, got: ${ja.text}", ja.text.contains("弁当") || ja.text.contains("パン"))
            assertTrue("Expected Chinese schedule transcript, got: ${zh.text}", zh.text.contains("时间") || zh.text.contains("9点"))
            assertTrue(en.isSpeechEvent && ja.isSpeechEvent && zh.isSpeechEvent)
        }
    }
}
