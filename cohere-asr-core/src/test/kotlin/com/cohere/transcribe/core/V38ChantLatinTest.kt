package com.cohere.transcribe.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class V38ChantLatinTest {

    private fun readWavMono16k(file: File): FloatArray {
        val bytes = file.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12 // skip RIFFxxxxWAVE
        var channels = 1
        var bitsPerSample = 16
        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4)
            pos += 8
            if (chunkId == "fmt " && chunkSize >= 16) {
                channels = buf.getShort(pos + 2).toInt() and 0xFFFF
                bitsPerSample = buf.getShort(pos + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                val end = minOf(bytes.size, pos + chunkSize)
                if (bitsPerSample == 16) {
                    val totalFrames = (end - pos) / (2 * maxOf(1, channels))
                    val out = FloatArray(totalFrames)
                    var offset = pos
                    for (i in 0 until totalFrames) {
                        var sum = 0f
                        for (c in 0 until channels) {
                            sum += buf.getShort(offset).toFloat() / 32768f
                            offset += 2
                        }
                        out[i] = sum / channels
                    }
                    return out
                }
                break
            }
            pos += chunkSize + (chunkSize and 1)
        }
        return FloatArray(0)
    }

    private fun rms(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var s = 0.0
        for (v in samples) s += v.toDouble() * v.toDouble()
        return sqrt(s / samples.size).toFloat()
    }

    @Test
    fun fireRedVadRealOnnxHandlesSilenceModulatedAudioAndScratchChants() {
        val resourceUrl = javaClass.classLoader?.getResource("vad/firered_vad.onnx")
        assertNotNull("Bundled test resource vad/firered_vad.onnx must exist", resourceUrl)
        val modelFile = File(resourceUrl!!.toURI())
        assertTrue(modelFile.isFile)

        FireRedVadEngine(modelFile).use { vad ->
            // 1. Digital silence stays near zero during drain window, then strictly 0f after drain
            val silence = FloatArray(512)
            for (i in 0 until 25) {
                val p = vad.predictSpeechProbability(silence)
                if (i < FireRedVadEngine.DIGITAL_SILENCE_DRAIN_FRAMES) {
                    assertTrue("Expected near-zero silence prob during drain frame $i, got $p", p < 0.02f)
                } else {
                    assertEquals("Expected strictly 0f after silence drain at frame $i", 0f, p, 1e-6f)
                }
            }

            // 2. Amplitude-modulated speech-band harmonic signal produces valid bounded probs
            var maxProb = 0f
            val frame = FloatArray(512)
            var idx = 0
            repeat(55) {
                for (i in 0 until 512) {
                    val t = (idx + i).toDouble() / 16_000.0
                    val env = 0.55 + 0.45 * sin(2.0 * PI * 3.5 * t)
                    val wave = 0.55 * sin(2.0 * PI * 260.0 * t) +
                        0.30 * sin(2.0 * PI * 520.0 * t) +
                        0.15 * sin(2.0 * PI * 1040.0 * t)
                    frame[i] = (0.18 * env * wave).toFloat()
                }
                idx += 512
                val p = vad.predictSpeechProbability(frame)
                assertTrue("FireRedVAD output must be finite in [0,1], got $p", p.isFinite() && p in 0f..1f)
                if (p > maxProb) maxProb = p
            }
            assertTrue("Expected finite non-zero probability on harmonic signal, got $maxProb", maxProb > 0.05f)

            // 3. Scratch real-world chant wavs (guarded for CI environments without scratch dir)
            val scratchDir = File(
                "/home/antigravity/.gemini/jetski/brain/v1/default/jetski_remote_agents_3p_devbox/9ac5204f-13a1-472c-a3fa-ce35a0d29ecd/scratch/chant_study/wavs"
            )
            val kyrieFile = File(scratchDir, "kyrie_mass.wav")
            if (kyrieFile.isFile) {
                vad.reset()
                val pcm = readWavMono16k(kyrieFile)
                var active = 0
                var total = 0
                var off = 0
                while (off + 512 <= pcm.size) {
                    val p = vad.predictSpeechProbability(pcm, off)
                    if (total >= 12) { // after fbank ring warm-up
                        if (p >= 0.42f) active++
                    }
                    total++
                    off += 512
                }
                val denom = (total - 12).coerceAtLeast(1)
                val recall = active.toFloat() / denom.toFloat()
                assertTrue("Expected FireRedVAD recall >= 0.75 on kyrie_mass.wav, got $recall", recall >= 0.75f)
            }

            val miserereFile = File(scratchDir, "miserere_allegri.wav")
            if (miserereFile.isFile) {
                vad.reset()
                val pcm = readWavMono16k(miserereFile)
                var active = 0
                var total = 0
                var off = 0
                while (off + 512 <= pcm.size) {
                    val p = vad.predictSpeechProbability(pcm, off)
                    if (total >= 12) {
                        if (p >= 0.42f) active++
                    }
                    total++
                    off += 512
                }
                val denom = (total - 12).coerceAtLeast(1)
                val recall = active.toFloat() / denom.toFloat()
                assertTrue("Expected FireRedVAD recall >= 0.60 on miserere_allegri.wav, got $recall", recall >= 0.60f)
            }
        }
    }

    @Test
    fun acousticAnalyzerSuppressesStaticBellAfterWarmupWhilePassingModulatedChant() {
        val bellAnalyzer = AcousticSpeechAnalyzer(sampleRate = 16_000, frameSamples = 512)
        val bellFrame = FloatArray(512)
        var fusedBell = 1f
        var bellSample = 0
        repeat(24) {
            for (i in 0 until 512) {
                val t = (bellSample + i).toDouble() / 16_000.0
                bellFrame[i] = (0.20 * sin(2.0 * PI * 440.0 * t)).toFloat()
            }
            bellSample += 512
            val metrics = bellAnalyzer.analyzeFrame(bellFrame, 512, rms(bellFrame))
            fusedBell = bellAnalyzer.fuseSpeechProbability(0.85f, metrics, autoVadEnabled = true, chantMode = true)
        }
        assertTrue("Static 440 Hz tone/bell must be strongly suppressed in chantMode, got $fusedBell", fusedBell < 0.25f)

        val chantAnalyzer = AcousticSpeechAnalyzer(sampleRate = 16_000, frameSamples = 512)
        val chantFrame = FloatArray(512)
        var passedCount = 0
        var chantSample = 0
        repeat(24) { step ->
            for (i in 0 until 512) {
                val t = (chantSample + i).toDouble() / 16_000.0
                val env = 0.2 + 0.8 * abs(sin(2.0 * PI * 2.5 * t))
                chantFrame[i] = (0.16 * env * (0.6 * sin(2.0 * PI * 320.0 * t) + 0.4 * sin(2.0 * PI * 640.0 * t))).toFloat()
            }
            chantSample += 512
            val metrics = chantAnalyzer.analyzeFrame(chantFrame, 512, rms(chantFrame))
            val fused = chantAnalyzer.fuseSpeechProbability(0.85f, metrics, autoVadEnabled = true, chantMode = true)
            if (step >= 10 && fused >= 0.80f) passedCount++
        }
        assertTrue("Modulated chant must pass through unattenuated, passedCount=$passedCount", passedCount >= 10)
    }

    @Test
    fun autoVadProfileChantTelemetryAndNormalSpeechUnchanged() {
        val chantSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = false, autoVadProfile = AutoVadProfile.CHANT),
            speechProbProvider = { 0.05f }
        )
        val chantTel = chantSeg.autoVadTelemetry()
        assertTrue(chantTel.enabled)
        assertEquals(AutoVadProfile.CHANT, chantTel.activeProfile)
        assertEquals(0.42f, chantTel.effectiveStartThreshold, 1e-4f)
        assertEquals(0.25f, chantTel.effectiveEndThreshold, 1e-4f)
        assertEquals(850, chantTel.effectiveHangoverMs)
        assertEquals(4_500, chantTel.effectiveSoftSplitMs)
        assertEquals(8_000, chantTel.effectiveHardSplitMs)

        // Normal speech profiles remain untouched
        val normalSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, autoVadProfile = AutoVadProfile.NORMAL),
            speechProbProvider = { 0.05f }
        )
        val normalTel = normalSeg.autoVadTelemetry()
        assertEquals(AutoVadPace.NORMAL, normalTel.speechPace)
        assertEquals(320, normalTel.effectiveHangoverMs)
        assertEquals(2_400, normalTel.effectiveSoftSplitMs)
        assertEquals(4_600, normalTel.effectiveHardSplitMs)
    }

    @Test
    fun cohereTokenizerMapsLatinToItalianPromptToken() {
        val fakeTokens = """
            <|endoftext|> 3
            <|startoftranscript|> 4
            <|pnc|> 5
            <|startofcontext|> 7
            <|unklang|> 21
            <|en|> 62
            <|it|> 88
            <|la|> 99
            <|clean|> 222
            ▁ 13764
        """.trimIndent()
        val tokenizer = CohereTokenizer.fromStream(fakeTokens.byteInputStream(Charsets.UTF_8))
        val itPrompt = tokenizer.buildV2PromptIds(CohereLanguage.IT, TranscriptMode.CLEAN)
        val laPrompt = tokenizer.buildV2PromptIds(CohereLanguage.LA, TranscriptMode.CLEAN)
        assertArrayEquals(longArrayOf(13764, 7, 4, 5, 222, 88), itPrompt)
        assertArrayEquals(itPrompt, laPrompt)
    }

    @Test
    fun offlineLanguageDetectorDistinguishesLatinItalianAndOtherLatinScripts() {
        assertEquals("la", OfflineLanguageDetector.detect("Kyrie eleison, Christe eleison, miserere nobis", CohereLanguage.AUTO).baseCode)
        assertEquals("la", OfflineLanguageDetector.detect("Gloria in excelsis Deo et in terra pax hominibus", CohereLanguage.AUTO).baseCode)
        assertEquals("la", OfflineLanguageDetector.detect("In principio erat verbum et in saecula saeculorum", CohereLanguage.AUTO).baseCode)
        assertEquals("it", OfflineLanguageDetector.detect("La chiesa in Città del Vaticano è molto bella e storica", CohereLanguage.AUTO).baseCode)
        assertEquals("it", OfflineLanguageDetector.detect("Buongiorno, siamo arrivati in Italia per il concerto delle voci", CohereLanguage.AUTO).baseCode)
        assertEquals("en", OfflineLanguageDetector.detect("This is a normal English sentence about the conference today", CohereLanguage.AUTO).baseCode)
        assertEquals("es", OfflineLanguageDetector.detect("Buenos días, ¿cómo está usted hoy? Gracias por venir", CohereLanguage.AUTO).baseCode)
        assertEquals("fr", OfflineLanguageDetector.detect("Bonjour, c'est très bien pour nous de visiter la ville", CohereLanguage.AUTO).baseCode)
    }

    @Test
    fun liturgicalChantAlignerMatchesNoisyPositivesAndRejectsNegatives() {
        // Multi-clause non-overlapping positives
        val kyrie = LiturgicalChantAligner.align("Kyrie eleison, Christe eleison", chantMode = true)
        assertNotNull(kyrie)
        assertEquals("Kyrie eleison, Christe eleison", kyrie!!.canonicalLatin)
        assertEquals(2, kyrie.matchedClauseCount)
        assertEquals("上主，求祢垂憐，基督，求祢垂憐", LiturgicalChantAligner.translateForTarget(kyrie, "zh-TW"))
        assertEquals("上主，求你垂怜，基督，求你垂怜", LiturgicalChantAligner.translateForTarget(kyrie, "zh-CN"))
        assertEquals("Lord, have mercy, Christ, have mercy", LiturgicalChantAligner.translateForTarget(kyrie, "en"))
        assertEquals("Kyrie eleison, Christe eleison", LiturgicalChantAligner.translateForTarget(kyrie, "la"))

        val diesIrae = LiturgicalChantAligner.align("Diesi e di esila, solvete come in favilla, testi da vit", chantMode = true)
        assertNotNull(diesIrae)
        assertTrue(diesIrae!!.canonicalLatin.contains("Dies irae, dies illa"))
        assertTrue(diesIrae.canonicalLatin.contains("Solvet saeclum in favilla"))
        assertTrue(diesIrae.zhTw.contains("震怒之日"))
        assertTrue(diesIrae.zhTw.contains("世界將化為灰燼"))

        val extraPositives = listOf(
            "gloria in excelsis deo",
            "ave maria gratia plena",
            "sancta maria mater dei",
            "miserere mei deus",
            "agnus dei qui tollis peccata mundi",
            "dona nobis pacem",
            "salve regina mater misericordie",
            "requiem eterna dona eis domine",
            "panis angelikus fit panis hominum",
            "alleluja",
            "amen"
        )
        for (phrase in extraPositives) {
            val res = LiturgicalChantAligner.align(phrase, chantMode = true)
            assertNotNull("Expected liturgical match for: $phrase", res)
        }

        // >= 11 negatives (zero false positives)
        val negatives = listOf(
            "Buongiorno a tutti, benvenuti alla conferenza di Roma in Vaticano.",
            "Oggi parliamo di intelligenza artificiale e computer grafica.",
            "Hello everyone, welcome back to our weekly engineering standup meeting.",
            "The cathedral choir performed beautifully during the evening broadcast.",
            "Bonjour à tous, nous allons commencer la réunion dans quelques minutes.",
            "今天的直播翻譯速度非常快，畫面也很清楚。",
            "Gallia est omnis divisa in partes tres, quarum unam incolunt Belgae.",
            "Veni, vidi, vici, dixit Caesar in epistula sua ad amicum.",
            "Si vis pacem, para bellum, inquit scriptor antiquus.",
            "Lorem ipsum dolor sit amet, consectetur adipiscing elit.",
            "Please subscribe and hit the like button before you leave!",
            "La musica classica italiana ha una lunga tradizione culturale."
        )
        for (neg in negatives) {
            val res = LiturgicalChantAligner.align(neg, chantMode = true)
            assertNull("Unexpected false positive for negative: $neg -> ${res?.canonicalLatin}", res)
        }
    }

    @Test
    fun chantAudioPreprocessorFiltersRumbleAndCompressesDuration() {
        val n = 16_000
        val low50 = FloatArray(n) { i -> (0.25 * sin(2.0 * PI * 50.0 * i / n)).toFloat() }
        val mid500 = FloatArray(n) { i -> (0.25 * sin(2.0 * PI * 500.0 * i / n)).toFloat() }
        val combined = FloatArray(n) { i -> low50[i] + mid500[i] }

        // Measure tone magnitudes at 50 Hz vs 500 Hz on combined signal (since RMS norm rescales isolated tones)
        fun toneMag(samples: FloatArray, freqHz: Double): Double {
            var re = 0.0
            var im = 0.0
            val start = samples.size / 4 // skip 1-pole initial transient
            val count = samples.size - start
            for (i in start until samples.size) {
                val angle = 2.0 * PI * freqHz * i / n
                re += samples[i] * kotlin.math.cos(angle)
                im += samples[i] * sin(angle)
            }
            return sqrt(re * re + im * im) / count
        }
        val processedCombined = ChantAudioPreprocessor.preprocessForChant(combined)
        val ratioBefore = toneMag(combined, 50.0) / toneMag(combined, 500.0)
        val ratioAfter = toneMag(processedCombined, 50.0) / toneMag(processedCombined, 500.0)
        assertTrue(
            "120 Hz HPF must strongly attenuate 50 Hz relative to 500 Hz (before=$ratioBefore, after=$ratioAfter)",
            ratioAfter < ratioBefore * 0.50
        )

        val compressed = ChantAudioPreprocessor.timeCompressWsola(combined, rate = 1.35f, sampleRate = 16_000)
        val expectedLen = n / 1.35f
        assertTrue(
            "WSOLA 1.35x length ${compressed.size} should be near $expectedLen",
            compressed.size in (expectedLen * 0.85f).toInt()..(expectedLen * 1.15f).toInt()
        )
        assertTrue(compressed.all { it.isFinite() && it in -0.96f..0.96f })
    }

    @Test
    fun repetitionGuardShouldRejectChunkAndLiturgicalGlossaryWork() {
        // 3-repeat n-gram survives with chantMode minNGramRepeats = 4; 4-repeat trims
        val threeRepeat = listOf(10, 11, 10, 11, 10, 11)
        assertNull(DecoderRepetitionGuard.detectLoopTrimLength(threeRepeat, minNGramRepeats = 4))
        assertNotNull(DecoderRepetitionGuard.detectLoopTrimLength(threeRepeat, minNGramRepeats = 3))
        val fourRepeat = listOf(10, 11, 10, 11, 10, 11, 10, 11)
        assertNotNull(DecoderRepetitionGuard.detectLoopTrimLength(fourRepeat, minNGramRepeats = 4))

        // Relaxed chant confidence rejection thresholds
        assertFalse(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 4, avgLogProb = -1.60f, noSpeechProb = 0.70f, chantMode = true))
        assertTrue(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 4, avgLogProb = -1.60f, noSpeechProb = 0.70f, chantMode = false))
        assertTrue(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 4, avgLogProb = -1.85f, noSpeechProb = 0.20f, chantMode = true))
        assertTrue(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 4, avgLogProb = -0.50f, noSpeechProb = 0.80f, chantMode = true))

        // Liturgical glossary preset parses cleanly
        val entries = GlossaryBiasing.parse(GlossaryBiasing.PRESET_LITURGICAL_CHANT)
        assertTrue("PRESET_LITURGICAL_CHANT should parse non-empty entries", entries.isNotEmpty())
        val aligned = GlossaryBiasing.applyAsrAlignment("kyrie eleison", entries)
        assertTrue(aligned.isNotBlank())
    }
}
