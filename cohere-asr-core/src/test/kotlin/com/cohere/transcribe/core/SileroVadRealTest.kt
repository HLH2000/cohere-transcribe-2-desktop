package com.cohere.transcribe.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.random.Random

class SileroVadRealTest {

    private fun extractBundledSileroModel(): File {
        val stream = javaClass.classLoader!!.getResourceAsStream("vad/silero_vad.onnx")
            ?: error("Missing bundled test resource vad/silero_vad.onnx")
        val tmp = Files.createTempFile("silero_vad_test_", ".onnx").toFile()
        tmp.deleteOnExit()
        stream.use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        return tmp
    }

    @Test
    fun sileroVad_rejectsSilenceAndWhiteNoise() {
        val modelFile = extractBundledSileroModel()
        SileroVadEngine(modelFile).use { vad ->
            val zeroFrame = FloatArray(SileroVadEngine.FRAME_SAMPLES)
            var maxSil = 0f
            var sumSil = 0.0
            repeat(50) {
                val p = vad.predictSpeechProbability(zeroFrame)
                if (p > maxSil) maxSil = p
                sumSil += p
            }
            val meanSil = sumSil / 50.0
            println("Silero silence: max=${"%.4f".format(maxSil)} mean=${"%.4f".format(meanSil)}")
            assertTrue("Silence max prob should be < 0.35, got $maxSil", maxSil < 0.35f)
            assertTrue("Silence mean prob should be < 0.15, got $meanSil", meanSil < 0.15)

            vad.reset()
            val rng = Random(42)
            var maxNoise = 0f
            var sumNoise = 0.0
            repeat(50) {
                val noiseFrame = FloatArray(SileroVadEngine.FRAME_SAMPLES) { (rng.nextFloat() * 2f - 1f) * 0.08f }
                val p = vad.predictSpeechProbability(noiseFrame)
                if (p > maxNoise) maxNoise = p
                sumNoise += p
            }
            val meanNoise = sumNoise / 50.0
            println("Silero white noise: max=${"%.4f".format(maxNoise)} mean=${"%.4f".format(meanNoise)}")
            assertTrue("Noise max prob should be < 0.35, got $maxNoise", maxNoise < 0.35f)
            assertTrue("Noise mean prob should be < 0.15, got $meanNoise", meanNoise < 0.15)
        }
    }

    @Test
    fun sileroVad_segmentsAndTranscribesRealSpeech() {
        val modelDirProp = System.getProperty("cohere.test.modelDir").orEmpty()
        if (modelDirProp.isBlank()) {
            println("Skipping real Cohere+Silero integration test (no cohere.test.modelDir)")
            return
        }
        val modelDir = File(modelDirProp)
        val modelPaths = ModelPaths.resolveFromDirectory(modelDir) ?: return
        val sileroFile = extractBundledSileroModel()

        val enWav = File(modelDir, "test_wavs/en_us-1671__row_000110.wav")
        val zhWav = File(modelDir, "test_wavs/cmn_hans_cn-1759__row_000709.wav")

        SileroVadEngine(sileroFile).use { vad ->
            CohereTranscribeEngine(
                modelPaths = modelPaths,
                sessionConfig = SessionConfig(numThreads = 4, allowSpinning = false, providerLabel = "CPU-VAD-Test")
            ).use { asr ->
                listOf(
                    Triple(enWav, CohereLanguage.EN, "EN"),
                    Triple(zhWav, CohereLanguage.ZH, "ZH")
                ).forEach { (wavFile, lang, tag) ->
                    if (!wavFile.isFile) return@forEach
                    val speech = WavAudioDecoder.decodeFile(wavFile)
                    // Wrap with 1s leading and 1.2s trailing silence
                    val wrapped = FloatArray(16_000 + speech.size + 19_200)
                    System.arraycopy(speech, 0, wrapped, 16_000, speech.size)

                    // 1. Default low-latency live config (enableInterim = true, enableStrictVadFilter = false)
                    vad.reset()
                    var peakProb = 0f
                    val liveInterims = mutableListOf<SegmenterEvent.InterimSnapshot>()
                    val liveFinals = mutableListOf<SegmenterEvent.FinalSegment>()
                    val liveSegmenter = LiveSpeechSegmenter(
                        config = VadConfig(),
                        speechProbProvider = { frame ->
                            val p = vad.predictSpeechProbability(frame)
                            if (p > peakProb) peakProb = p
                            p
                        }
                    )

                    val step = 1_600 // simulate 100 ms AudioRecord reads
                    var pos = 0
                    while (pos < wrapped.size) {
                        val len = minOf(step, wrapped.size - pos)
                        val chunk = wrapped.copyOfRange(pos, pos + len)
                        liveSegmenter.processSamples(chunk).forEach { ev ->
                            when (ev) {
                                is SegmenterEvent.InterimSnapshot -> liveInterims.add(ev)
                                is SegmenterEvent.FinalSegment -> liveFinals.add(ev)
                            }
                        }
                        pos += len
                    }
                    liveSegmenter.flush()?.let { liveFinals.add(it) }

                    println("Silero [$tag-default-fast]: peakProb=${"%.3f".format(peakProb)}, interims=${liveInterims.size}, finals=${liveFinals.size}, reasons=${liveFinals.map { it.reason }}")
                    assertTrue("$tag peak speech probability must be > 0.85, got $peakProb", peakProb > 0.85f)
                    assertTrue("$tag default fast config must emit >= 1 interim snapshot", liveInterims.isNotEmpty())
                    assertTrue("$tag must emit >= 1 final segment", liveFinals.isNotEmpty())

                    val joinedText = liveFinals.joinToString(" ") { seg ->
                        val res = asr.transcribe(seg.samples, lang, TranscriptMode.CLEAN, enableRepetitionGuard = false)
                        println("  [$tag] seg(${seg.reason}, ${"%.2f".format(seg.samples.size / 16000.0)}s) -> '${res.text}' (ttft=${res.firstTokenLatencyMs}ms, enc=${res.encoderTimeMs}ms, dec=${res.decoderTimeMs}ms, rtf=${"%.2f".format(res.rtf)})")
                        res.text
                    }.trim()
                    assertTrue("$tag transcribed live segments must not be blank", joinedText.isNotBlank())

                    // 2. Opt-out stable mode (enableInterim = false) emits 0 interims
                    vad.reset()
                    val optOutInterims = mutableListOf<SegmenterEvent.InterimSnapshot>()
                    val optOutFinals = mutableListOf<SegmenterEvent.FinalSegment>()
                    val stableSegmenter = LiveSpeechSegmenter(
                        config = VadConfig(enableInterim = false),
                        speechProbProvider = { frame -> vad.predictSpeechProbability(frame) }
                    )
                    pos = 0
                    while (pos < wrapped.size) {
                        val len = minOf(step, wrapped.size - pos)
                        val chunk = wrapped.copyOfRange(pos, pos + len)
                        stableSegmenter.processSamples(chunk).forEach { ev ->
                            when (ev) {
                                is SegmenterEvent.InterimSnapshot -> optOutInterims.add(ev)
                                is SegmenterEvent.FinalSegment -> optOutFinals.add(ev)
                            }
                        }
                        pos += len
                    }
                    stableSegmenter.flush()?.let { optOutFinals.add(it) }
                    println("Silero [$tag-no-interim]: interims=${optOutInterims.size}, finals=${optOutFinals.size}")
                    assertTrue("$tag enableInterim=false must emit 0 interims", optOutInterims.isEmpty())
                    assertTrue("$tag enableInterim=false must emit >= 1 final", optOutFinals.isNotEmpty())
                }
            }
        }
    }

    @Test
    fun sileroVadV3_rejectsBumperJingleRadioBgmAndSuddenRockTrailer() {
        val modelFile = extractBundledSileroModel()
        val sr = 16_000
        val n = SileroVadEngine.FRAME_SAMPLES
        val totalFrames = 125 // 4.0 seconds
        val rng = Random(20261229)

        fun nextGauss(): Double {
            val u1 = kotlin.math.max(1e-7, rng.nextDouble())
            val u2 = rng.nextDouble()
            return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2.0 * kotlin.math.PI * u2)
        }

        val scenarios = listOf(
            "Bloomberg-bumper-jingle" to { idx: Int ->
                FloatArray(n) { i ->
                    val t = (idx * n + i).toDouble() / sr
                    (0.09 * (0.45 * kotlin.math.sin(2.0 * kotlin.math.PI * 130.0 * t) +
                        0.35 * kotlin.math.sin(2.0 * kotlin.math.PI * 523.0 * t) +
                        0.20 * kotlin.math.sin(2.0 * kotlin.math.PI * 1046.0 * t))).toFloat()
                }
            },
            "Seiyuu-radio-BGM-bed" to { idx: Int ->
                FloatArray(n) { i ->
                    val t = (idx * n + i).toDouble() / sr
                    (0.035 * (0.55 * kotlin.math.sin(2.0 * kotlin.math.PI * 110.0 * t) +
                        0.25 * kotlin.math.sin(2.0 * kotlin.math.PI * 220.0 * t) +
                        0.12 * kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * t) +
                        0.08 * nextGauss())).toFloat()
                }
            },
            "Anime-trailer-rock-bass" to { idx: Int ->
                FloatArray(n) { i ->
                    val t = (idx * n + i).toDouble() / sr
                    (0.22 * (0.55 * kotlin.math.sin(2.0 * kotlin.math.PI * 95.0 * t) +
                        0.20 * kotlin.math.sin(2.0 * kotlin.math.PI * 190.0 * t) +
                        0.15 * kotlin.math.sin(2.0 * kotlin.math.PI * 4800.0 * t) +
                        0.10 * nextGauss())).toFloat()
                }
            }
        )

        SileroVadEngine(modelFile).use { vad ->
            for ((label, generator) in scenarios) {
                vad.reset()
                var maxRaw = 0f
                val segmenter = LiveSpeechSegmenter(
                    config = VadConfig(autoVadEnabled = true, enableInterim = false),
                    speechProbProvider = { frame ->
                        val p = vad.predictSpeechProbability(frame)
                        if (p > maxRaw) maxRaw = p
                        p
                    }
                )
                val finals = mutableListOf<SegmenterEvent.FinalSegment>()
                // Seed quiet studio noise floor before sudden audio event
                repeat(25) {
                    val q = FloatArray(n) { (nextGauss() * 0.002).toFloat() }
                    segmenter.processSamples(q).filterIsInstance<SegmenterEvent.FinalSegment>().forEach(finals::add)
                }
                for (idx in 0 until totalFrames) {
                    segmenter.processSamples(generator(idx)).filterIsInstance<SegmenterEvent.FinalSegment>().forEach(finals::add)
                }
                repeat(20) {
                    val q = FloatArray(n) { (nextGauss() * 0.002).toFloat() }
                    segmenter.processSamples(q).filterIsInstance<SegmenterEvent.FinalSegment>().forEach(finals::add)
                }
                segmenter.flush()?.let(finals::add)
                println("Silero+AutoVADv3 [$label]: maxRaw=${"%.4f".format(maxRaw)}, finals=${finals.size}, regime=${segmenter.autoVadTelemetry().regime}")
                assertTrue("$label must emit zero false FinalSegments, got ${finals.size}", finals.isEmpty())
            }
        }
    }
}
