package com.cohere.transcribe.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class CohereCoreUnitTest {

    @Test
    fun melFeatureExtractor_handlesSilenceAndSpeechShapes() {
        val extractor = CohereMelFeatureExtractor()

        // All-zero clip (2 seconds) -> hasSignal must be false
        val silence = FloatArray(32_000)
        val silMel = extractor.extract(silence)
        assertFalse("Zero waveform must be detected as silence", silMel.hasSignal)
        assertEquals(128, silMel.numMels)
        assertEquals(200, silMel.numFrames)

        // Very low amplitude noise (below RMS threshold) -> hasSignal must be false
        val lowNoise = FloatArray(32_000) { i -> (sin(i * 0.1) * 1e-6).toFloat() }
        assertFalse("Ultra-quiet waveform must be detected as silence", extractor.extract(lowNoise).hasSignal)

        // Chirp signal (1 second, 200 Hz -> 3000 Hz)
        val chirp = FloatArray(16_000) { i ->
            val t = i / 16_000.0
            val phase = 2.0 * PI * (200.0 * t + 1400.0 * t * t)
            (0.4 * sin(phase)).toFloat()
        }
        val mel = extractor.extract(chirp)
        assertTrue("Chirp signal must have hasSignal=true", mel.hasSignal)
        assertEquals(128, mel.numMels)
        assertEquals(100, mel.numFrames)
        assertEquals(128 * 100, mel.data.size)

        // Every value must be finite and normalized (per-bin mean ~ 0, std ~ 1 for active bins)
        for (v in mel.data) {
            assertTrue("Mel value must be finite, got $v", v.isFinite())
        }
        var activeBins = 0
        for (m in 0 until mel.numMels) {
            val offset = m * mel.numFrames
            var sum = 0.0
            for (t in 0 until mel.numFrames) sum += mel.data[offset + t]
            val mean = sum / mel.numFrames
            var varSum = 0.0
            for (t in 0 until mel.numFrames) {
                val d = mel.data[offset + t] - mean
                varSum += d * d
            }
            val std = sqrt(varSum / (mel.numFrames - 1))
            assertTrue("Bin $m mean should be near 0, got $mean", abs(mean) < 1e-4)
            if (std > 0.1) {
                activeBins++
                assertTrue("Active bin $m std should be near 1, got $std", abs(std - 1.0) < 0.02)
            }
        }
        assertTrue("Expected many active mel bins for chirp, got $activeBins", activeBins >= 60)
    }

    @Test
    fun melFeatureExtractor_matchesIndependentReferenceCalculation() {
        // Independent naive DFT + Slaney mel reference matching CohereAsrFeatureExtractor
        val sampleRate = 16_000
        val nFft = 512
        val winLength = 400
        val hopLength = 160
        val numMels = 128
        val numFreqs = nFft / 2 + 1
        val samples = FloatArray(1600) { i ->
            val t = i.toDouble() / sampleRate
            (0.35 * sin(2.0 * PI * 440.0 * t) + 0.25 * sin(2.0 * PI * 1320.0 * t)).toFloat()
        }

        val extractor = CohereMelFeatureExtractor()
        val actual = extractor.extract(samples)
        val numFrames = samples.size / hopLength
        assertEquals(numFrames, actual.numFrames)

        // Independent pre-emphasis
        val pe = DoubleArray(samples.size)
        pe[0] = samples[0].toDouble()
        for (i in 1 until samples.size) {
            pe[i] = samples[i].toDouble() - 0.97 * samples[i - 1].toDouble()
        }
        val win = DoubleArray(winLength) { n -> 0.5 * (1.0 - cos(2.0 * PI * n / (winLength - 1))) }
        val logStep = ln(6.4) / 27.0
        fun hz2mel(f: Double) = if (f < 1000.0) 3.0 * f / 200.0 else 15.0 + ln(f / 1000.0) / logStep
        fun mel2hz(m: Double) = if (m < 15.0) 200.0 * m / 3.0 else 1000.0 * exp((m - 15.0) * logStep)
        val melMin = hz2mel(0.0)
        val melMax = hz2mel(8000.0)
        val fPts = DoubleArray(numMels + 2) { i -> mel2hz(melMin + (melMax - melMin) * i / (numMels + 1)) }
        val fb = Array(numMels) { m ->
            val enorm = 2.0 / (fPts[m + 2] - fPts[m])
            DoubleArray(numFreqs) { k ->
                val f = 8000.0 * k / (numFreqs - 1)
                val lo = (f - fPts[m]) / (fPts[m + 1] - fPts[m])
                val hi = (fPts[m + 2] - f) / (fPts[m + 2] - fPts[m + 1])
                max(0.0, min(lo, hi)) * enorm
            }
        }
        val pad = nFft / 2
        val winOff = (nFft - winLength) / 2
        val logMel = Array(numMels) { DoubleArray(numFrames) }
        for (t in 0 until numFrames) {
            val frame = DoubleArray(nFft)
            val start = t * hopLength - pad
            for (n in 0 until winLength) {
                val idx = start + winOff + n
                if (idx in pe.indices) frame[winOff + n] = pe[idx] * win[n]
            }
            val power = DoubleArray(numFreqs)
            for (k in 0 until numFreqs) {
                var re = 0.0
                var im = 0.0
                val coef = -2.0 * PI * k / nFft
                for (n in 0 until nFft) {
                    val v = frame[n]
                    if (v != 0.0) {
                        re += v * cos(coef * n)
                        im += v * sin(coef * n)
                    }
                }
                power[k] = re * re + im * im
            }
            for (m in 0 until numMels) {
                var e = 0.0
                for (k in 0 until numFreqs) e += fb[m][k] * power[k]
                logMel[m][t] = ln(e + (1.0 / 16_777_216.0))
            }
        }
        var maxDiff = 0.0
        for (m in 0 until numMels) {
            val mean = logMel[m].average()
            val variance = logMel[m].sumOf { (it - mean) * (it - mean) } / (numFrames - 1)
            val std = sqrt(variance)
            for (t in 0 until numFrames) {
                val expected = ((logMel[m][t] - mean) / (std + 1e-5)).toFloat()
                val diff = abs(actual.data[m * numFrames + t] - expected).toDouble()
                if (diff > maxDiff) maxDiff = diff
            }
        }
        assertTrue("Max abs diff vs reference DFT must be < 1e-3, was $maxDiff", maxDiff < 1e-3)
    }

    @Test
    fun melFeatureExtractor_tooShortAudioReturnsEmpty() {
        val extractor = CohereMelFeatureExtractor()
        val shortAudio = FloatArray(200) { 0.1f }
        val result = extractor.extract(shortAudio)
        assertFalse(result.hasSignal)
        assertEquals(0, result.numFrames)
    }

    @Test
    fun audioChunker_shortUntouchedAndLongSplitsAtQuietValley() {
        // 25s clip <= 30s -> single chunk
        val shortClip = FloatArray(25 * 16_000) { 0.2f }
        val shortChunks = CohereAudioChunker.splitIntoChunks(shortClip)
        assertEquals(1, shortChunks.size)
        assertEquals(shortClip.size, shortChunks[0].size)

        // 70s clip with silent valley around 32.0s - 32.5s
        val longClip = FloatArray(70 * 16_000) { 0.3f }
        val valleyStart = 32 * 16_000
        val valleyEnd = valleyStart + 8_000
        for (i in valleyStart until valleyEnd) longClip[i] = 0.0f

        val chunks = CohereAudioChunker.splitIntoChunks(longClip)
        assertTrue("Expected >= 3 chunks for 70s audio, got ${chunks.size}", chunks.size >= 3)
        val totalSamples = chunks.sumOf { it.size }
        assertEquals("No samples may be lost during chunking", longClip.size, totalSamples)
        assertTrue(
            "First split point (${chunks[0].size}) should fall in silent valley [$valleyStart, $valleyEnd]",
            chunks[0].size in valleyStart until valleyEnd
        )
    }

    @Test
    fun energyVadDetector_emitsSpeechSegmentAfterHangover() {
        val vad = EnergyVadDetector(
            sampleRate = 16_000,
            speechThresholdRms = 0.02f,
            hangoverSilenceMs = 500,
            minSpeechMs = 300,
            maxSegmentMs = 5_000
        )
        val silenceFrame = FloatArray(1_600) // 100 ms
        val speechFrame = FloatArray(1_600) { i -> (0.2 * sin(i * 0.2)).toFloat() }

        // Initial silence -> nothing
        repeat(5) { assertEquals(null, vad.processChunk(silenceFrame)) }
        // 600ms speech -> still accumulating
        repeat(6) { assertEquals(null, vad.processChunk(speechFrame)) }
        // 500ms silence -> emits on 5th silence frame
        var emitted: FloatArray? = null
        repeat(5) {
            val res = vad.processChunk(silenceFrame)
            if (res != null) emitted = res
        }
        assertTrue("Expected VAD to emit speech segment after hangover", emitted != null)
        assertTrue("Emitted segment must be longer than minSpeech", emitted!!.size >= 4_800)
    }

    @Test
    fun tokenizer_buildsV2PromptsAndDecodesByteFallback() {
        val fakeTokens = """
            <unk> 0
            <|nospeech|> 1
            <pad> 2
            <|endoftext|> 3
            <|startoftranscript|> 4
            <|pnc|> 5
            <|nopnc|> 6
            <|startofcontext|> 7
            <|unklang|> 21
            <|en|> 62
            <|zh|> 150
            <|verbatim|> 221
            <|clean|> 222
            ▁ 13764
            ▁hello 300
            ▁world 301
            <0xE4> 400
            <0xB8> 401
            <0xAD> 402
        """.trimIndent()
        val tokenizer = CohereTokenizer.fromStream(fakeTokens.byteInputStream(Charsets.UTF_8))
        assertArrayEquals(
            longArrayOf(13764, 7, 4, 5, 221, 62),
            tokenizer.buildV2PromptIds(CohereLanguage.EN, TranscriptMode.VERBATIM)
        )
        assertArrayEquals(
            longArrayOf(13764, 7, 4, 5, 222, 21),
            tokenizer.buildV2PromptIds(CohereLanguage.AUTO, TranscriptMode.CLEAN)
        )
        assertEquals(3, tokenizer.eosId)

        assertEquals(
            "hello world",
            tokenizer.decodeIds(listOf(4, 300, 301, 3))
        )
        assertEquals(
            "中",
            tokenizer.decodeIds(listOf(400, 401, 402))
        )
        assertEquals(
            "hello 中",
            tokenizer.decodeIds(listOf(300, 13764, 400, 401, 402, 2))
        )
    }

    @Test
    fun wavAudioDecoder_decodes16kMonoAnd48kStereo() {
        val wav16k = createPcm16Wav(sampleRate = 16_000, channels = 1, durationSamples = 16_000)
        val decoded16 = WavAudioDecoder.decodeBytes(wav16k)
        assertEquals(16_000, decoded16.size)
        assertTrue(abs(decoded16[100]) > 0.0f)

        val wav48kStereo = createPcm16Wav(sampleRate = 48_000, channels = 2, durationSamples = 48_000)
        val decoded48 = WavAudioDecoder.decodeBytes(wav48kStereo)
        assertEquals(16_000, decoded48.size)
        val rms = EnergyVadDetector.computeRms(decoded48)
        assertTrue("Resampled stereo sine RMS should be > 0.2, got $rms", rms > 0.2f)
    }

    @Test
    fun traditionalChineseConverter_convertsSimplifiedToTaiwanTraditional() {
        val stChars = javaClass.classLoader!!.getResourceAsStream("opencc/STCharacters.txt")!!
        val stPhrases = javaClass.classLoader!!.getResourceAsStream("opencc/STPhrases.txt")!!
        val twVariants = javaClass.classLoader!!.getResourceAsStream("opencc/TWVariants.txt")
        val twPhrases = javaClass.classLoader!!.getResourceAsStream("opencc/TWPhrases.txt")

        val converter = TraditionalChineseConverter.fromOpenCcStreams(
            stCharacters = stChars,
            stPhrases = stPhrases,
            twVariants = twVariants,
            twPhrases = twPhrases
        )
        assertEquals("語音識別與翻譯軟體", converter.convert("语音识别与翻译软件"))
        assertEquals("伺服器記憶體最佳化", converter.convert("服务器内存优化"))
        assertEquals("資訊處理", converter.convert("信息处理"))
        assertEquals("Hello 世界", converter.convert("Hello 世界"))
    }

    @Test
    fun liveSpeechSegmenter_handlesSpikePauseSoftSplitHardSplitAndInterim() {
        var frameIdx = 0
        // Scripted speech probabilities per 512-sample frame (32 ms)
        // 0..9: silence, 10..11: 2-frame noise spike (ignored!), 12..19: silence
        // 20..59: speech (40 frames = 1.28s), 60..85: silence -> pause commit
        // 90..310: long continuous speech (~7.0s) with dip at 240..244 (5 frames @ 4.8s -> soft split)
        val probs = FloatArray(450) { 0.05f }
        probs[10] = 0.8f; probs[11] = 0.8f
        for (i in 20..59) probs[i] = 0.9f
        for (i in 90..310) probs[i] = 0.88f
        for (i in 240..244) probs[i] = 0.1f

        val interims = mutableListOf<SegmenterEvent.InterimSnapshot>()
        val finals = mutableListOf<SegmenterEvent.FinalSegment>()
        val segmenter = LiveSpeechSegmenter(
            config = VadConfig(
                startThreshold = 0.45f,
                endThreshold = 0.28f,
                minSpeechStartFrames = 3,
                hangoverSilenceMs = 550,
                minSpeechMs = 320,
                softSplitMs = 4_500,
                hardSplitMs = 6_500,
                preRollMs = 320,
                interimIntervalMs = 1_000,
                enableInterim = true
            ),
            speechProbProvider = {
                val p = if (frameIdx < probs.size) probs[frameIdx] else 0.05f
                frameIdx++
                p
            }
        )

        val frame = FloatArray(512) { 0.1f }
        repeat(probs.size) {
            segmenter.processSamples(frame).forEach { ev ->
                when (ev) {
                    is SegmenterEvent.InterimSnapshot -> interims.add(ev)
                    is SegmenterEvent.FinalSegment -> finals.add(ev)
                }
            }
        }
        segmenter.flush()?.let { finals.add(it) }

        assertTrue("Noise spike must not trigger premature final segment; reasons=${finals.map { it.reason }}", finals.size >= 2)
        assertEquals("First real segment should commit on pause", "pause", finals[0].reason)
        assertTrue("First segment must retain pre-roll + speech (> 40 frames)", finals[0].samples.size > 40 * 512)
        assertTrue("Expected soft_split on 4.8s micro-pause, got ${finals.map { it.reason }}", finals.any { it.reason == "soft_split" })
        assertTrue("Expected periodic interim snapshots", interims.isNotEmpty())

        // Now verify hard_split preserves suffix frames (zero dropped samples!)
        var hardIdx = 0
        val hardFinals = mutableListOf<SegmenterEvent.FinalSegment>()
        val hardSegmenter = LiveSpeechSegmenter(
            config = VadConfig(
                startThreshold = 0.45f,
                endThreshold = 0.28f,
                minSpeechStartFrames = 2,
                hangoverSilenceMs = 500,
                minSpeechMs = 200,
                softSplitMs = 2_000,
                hardSplitMs = 3_000,
                preRollMs = 0,
                enableInterim = false
            ),
            speechProbProvider = {
                // Distinct dip at frame 80 so hard split chooses it, followed by 20 more frames
                val p = if (hardIdx == 80) 0.35f else 0.9f
                hardIdx++
                p
            }
        )
        // Tag every sample with its global frame index so we can assert suffix preservation!
        for (i in 0 until 105) {
            val tagged = FloatArray(512) { i.toFloat() }
            hardSegmenter.processSamples(tagged).forEach { ev ->
                if (ev is SegmenterEvent.FinalSegment) hardFinals.add(ev)
            }
        }
        hardSegmenter.flush()?.let { hardFinals.add(it) }
        assertTrue("Hard split must emit >= 2 segments", hardFinals.size >= 2)
        assertEquals("hard_split", hardFinals[0].reason)
        val lastTagOfFirst = hardFinals[0].samples.last().toInt()
        val firstTagOfSecond = hardFinals[1].samples.first().toInt()
        assertEquals("Suffix must start right after split frame with zero dropped samples", lastTagOfFirst + 1, firstTagOfSecond)
    }

    @Test
    fun adaptiveEnergyVad_tracksElevatedNoiseFloorWithoutLocking() {
        val vad = EnergyVadDetector(sampleRate = 16_000, speechThresholdRms = 0.018f)
        // Feed 4 seconds of steady elevated noise (RMS ~0.03)
        val noisyFrame = FloatArray(512) { i -> if (i % 2 == 0) 0.03f else -0.03f }
        var speechTriggerCount = 0
        repeat(125) {
            vad.adaptiveSpeechProbability(noisyFrame)
            if (it > 80 && vad.adaptiveSpeechProbability(noisyFrame) >= 0.65f) {
                speechTriggerCount++
            }
        }
        assertTrue("Adaptive noise floor should stop treating steady noise as speech, got $speechTriggerCount triggers", speechTriggerCount < 10)
    }

    @Test
    fun decoderRepetitionGuard_detectsSingleAndNGramLoopsOnly() {
        // Normal speech -> null
        assertEquals(null, DecoderRepetitionGuard.detectLoopTrimLength(listOf(10, 11, 12, 13, 14, 15)))
        // Short natural repeat ("000") -> null
        assertEquals(null, DecoderRepetitionGuard.detectLoopTrimLength(listOf(10, 20, 20, 20)))
        // Single-token loop with prefix (5x 42) -> trim to keep 2 occurrences
        assertEquals(3, DecoderRepetitionGuard.detectLoopTrimLength(listOf(9, 42, 42, 42, 42, 42)))
        // Entire output is a single repeated token hallucination -> trim to 0
        assertEquals(0, DecoderRepetitionGuard.detectLoopTrimLength(listOf(42, 42, 42, 42, 42)))
        // 2-gram loop repeated 3x -> keep 1 occurrence (prefix 1 + 2 = 3)
        assertEquals(3, DecoderRepetitionGuard.detectLoopTrimLength(listOf(7, 100, 101, 100, 101, 100, 101)))
        // 4-gram loop repeated 3x -> keep 1 occurrence (prefix 0 + 4 = 4)
        val fourGram = listOf(1, 2, 3, 4, 1, 2, 3, 4, 1, 2, 3, 4)
        assertEquals(4, DecoderRepetitionGuard.detectLoopTrimLength(fourGram))
        // Non-matching 2-gram -> null
        assertEquals(null, DecoderRepetitionGuard.detectLoopTrimLength(listOf(100, 101, 100, 102, 100, 101)))
    }

    @Test
    fun transcriptSanitizer_dropsPunctuationOnlyAndCollapsesSpaces() {
        assertEquals("", TranscriptSanitizer.clean(""))
        assertEquals("", TranscriptSanitizer.clean("   ...  - ! ? "))
        assertEquals("Hello world", TranscriptSanitizer.clean("  Hello   \n\t world  "))
        assertEquals("你好 世界", TranscriptSanitizer.clean(" 你好   世界 "))
        assertEquals("2026.", TranscriptSanitizer.clean("  2026.  "))
    }

    @Test
    fun stickyLanguageTracker_locksSwitchesAndResetsCleanly() {
        val tracker = StickyLanguageTracker()
        assertEquals(CohereLanguage.AUTO, tracker.effectiveLanguage(CohereLanguage.AUTO))

        // High-confidence long utterance locks immediately
        assertEquals(
            CohereLanguage.EN,
            tracker.observe(CohereLanguage.AUTO, "en", confidence = 0.92f, textLength = 14)
        )
        assertEquals(CohereLanguage.EN, tracker.effectiveLanguage(CohereLanguage.AUTO))

        // Single noisy short JA result does NOT flip lock
        assertEquals(
            CohereLanguage.EN,
            tracker.observe(CohereLanguage.AUTO, "ja", confidence = 0.70f, textLength = 4)
        )

        // Two consecutive high-confidence long JA utterances switch the lock
        assertEquals(
            CohereLanguage.EN,
            tracker.observe(CohereLanguage.AUTO, "ja", confidence = 0.91f, textLength = 10)
        )
        assertEquals(
            CohereLanguage.JA,
            tracker.observe(CohereLanguage.AUTO, "ja", confidence = 0.90f, textLength = 12)
        )

        // Three blank results unlock back to AUTO
        tracker.onEmptyOrBlankResult()
        tracker.onEmptyOrBlankResult()
        assertEquals(CohereLanguage.JA, tracker.effectiveLanguage(CohereLanguage.AUTO))
        tracker.onEmptyOrBlankResult()
        assertEquals(CohereLanguage.AUTO, tracker.effectiveLanguage(CohereLanguage.AUTO))

        // Two consecutive medium-confidence short segments lock
        tracker.observe(CohereLanguage.AUTO, "zh", confidence = 0.72f, textLength = 4)
        assertEquals(CohereLanguage.AUTO, tracker.effectiveLanguage(CohereLanguage.AUTO))
        tracker.observe(CohereLanguage.AUTO, "zh", confidence = 0.75f, textLength = 5)
        assertEquals(CohereLanguage.ZH, tracker.effectiveLanguage(CohereLanguage.AUTO))

        // Explicit language always bypasses and resets lock
        assertEquals(CohereLanguage.KO, tracker.effectiveLanguage(CohereLanguage.KO))
        assertEquals(null, tracker.observe(CohereLanguage.KO, "en", confidence = 0.99f, textLength = 20))
        assertEquals(CohereLanguage.AUTO, tracker.effectiveLanguage(CohereLanguage.AUTO))
    }

    @Test
    fun liveSpeechSegmenter_defaultsAndSmoothedValleyHardSplit() {
        val defaultCfg = VadConfig()
        assertTrue("Default enableInterim should be true for lowest perceived latency", defaultCfg.enableInterim)
        assertFalse("Default enableStrictVadFilter should be false", defaultCfg.enableStrictVadFilter)
        assertEquals(2, defaultCfg.minSpeechStartFrames)
        assertEquals(300, defaultCfg.hangoverSilenceMs)
        assertEquals(2_200, defaultCfg.softSplitMs)
        assertEquals(3_800, defaultCfg.hardSplitMs)
        assertEquals(192, defaultCfg.preRollMs)
        assertEquals(1_000, defaultCfg.interimIntervalMs)
        assertEquals(800, defaultCfg.minInterimMs)

        // 1. enableStrictVadFilter = true -> smoothed 3-frame valley prefers frames 74..76 over single glitch frame 60
        var strictIdx = 0
        val strictFinals = mutableListOf<SegmenterEvent.FinalSegment>()
        val strictSeg = LiveSpeechSegmenter(
            config = VadConfig(
                startThreshold = 0.45f,
                endThreshold = 0.28f,
                minSpeechStartFrames = 2,
                hangoverSilenceMs = 500,
                minSpeechMs = 200,
                softSplitMs = 2_000,
                hardSplitMs = 3_000,
                preRollMs = 0,
                enableInterim = false,
                enableStrictVadFilter = true
            ),
            speechProbProvider = {
                val p = when {
                    strictIdx == 60 -> 0.30f // single-frame dip surrounded by 0.92f -> smoothed 0.765f
                    strictIdx in 74..76 -> 0.32f // 3-frame natural gap -> smoothed 0.32f
                    else -> 0.92f
                }
                strictIdx++
                p
            }
        )
        for (i in 0 until 105) {
            val tagged = FloatArray(512) { i.toFloat() }
            strictSeg.processSamples(tagged).forEach { ev ->
                if (ev is SegmenterEvent.FinalSegment) strictFinals.add(ev)
            }
        }
        strictSeg.flush()?.let { strictFinals.add(it) }
        assertTrue("Expected hard_split segment", strictFinals.size >= 2)
        assertEquals("hard_split", strictFinals[0].reason)
        val strictLastFrame = strictFinals[0].samples.last().toInt()
        assertTrue("Smoothed valley split should pick frames 74..76, got $strictLastFrame", strictLastFrame in 74..76)
        assertEquals(strictLastFrame + 1, strictFinals[1].samples.first().toInt())

        // 2. enableStrictVadFilter = false -> direct lowest-prob frame picks frame 60 immediately
        var directIdx = 0
        val directFinals = mutableListOf<SegmenterEvent.FinalSegment>()
        val directSeg = LiveSpeechSegmenter(
            config = VadConfig(
                startThreshold = 0.45f,
                endThreshold = 0.28f,
                minSpeechStartFrames = 2,
                hangoverSilenceMs = 500,
                minSpeechMs = 200,
                softSplitMs = 2_000,
                hardSplitMs = 3_000,
                preRollMs = 0,
                enableInterim = false,
                enableStrictVadFilter = false
            ),
            speechProbProvider = {
                val p = when {
                    directIdx == 60 -> 0.30f
                    directIdx in 74..76 -> 0.32f
                    else -> 0.92f
                }
                directIdx++
                p
            }
        )
        for (i in 0 until 105) {
            val tagged = FloatArray(512) { i.toFloat() }
            directSeg.processSamples(tagged).forEach { ev ->
                if (ev is SegmenterEvent.FinalSegment) directFinals.add(ev)
            }
        }
        directSeg.flush()?.let { directFinals.add(it) }
        assertTrue("Expected direct hard_split segment", directFinals.size >= 2)
        assertEquals("hard_split", directFinals[0].reason)
        val directLastFrame = directFinals[0].samples.last().toInt()
        assertEquals("Direct valley split should pick lowest-prob frame 60", 60, directLastFrame)
        assertEquals(directLastFrame + 1, directFinals[1].samples.first().toInt())
    }

    @Test
    fun scriptLanguageResolver_detectsJaKoViArElAndIgnoresLatnTags() {
        // Kanji-heavy Japanese with Kana overrides erroneous ML Kit "zh" prediction
        val jaRes = ScriptLanguageResolver.resolve(
            text = "東京大学で研究しています",
            hint = CohereLanguage.AUTO,
            mlKitCandidates = listOf(LanguageCandidate("zh", 0.95f))
        )
        assertEquals("ja", jaRes.code)
        assertTrue(jaRes.confidence >= 0.95f)

        // Korean Hangul resolves cleanly even if ML Kit returns "und"
        val koRes = ScriptLanguageResolver.resolve(
            text = "안녕하세요 반갑습니다",
            hint = CohereLanguage.AUTO,
            mlKitCandidates = listOf(LanguageCandidate("und", 0.2f))
        )
        assertEquals("ko", koRes.code)

        // Vietnamese diacritics resolve cleanly even if ML Kit returns "und"
        val viRes = ScriptLanguageResolver.resolve(
            text = "Xin chào, cảm ơn bạn rất nhiều",
            hint = CohereLanguage.AUTO,
            mlKitCandidates = listOf(LanguageCandidate("und", 0.1f))
        )
        assertEquals("vi", viRes.code)

        // Arabic and Greek
        assertEquals("ar", ScriptLanguageResolver.resolve("مرحبا بالعالم", CohereLanguage.AUTO, emptyList()).code)
        assertEquals("el", ScriptLanguageResolver.resolve("Γεια σου κόσμε", CohereLanguage.AUTO, emptyList()).code)

        // Romanized *-Latn tags are ignored so English is not misrouted
        val enRes = ScriptLanguageResolver.resolve(
            text = "Tokyo station is open now",
            hint = CohereLanguage.AUTO,
            mlKitCandidates = listOf(
                LanguageCandidate("ja-Latn", 0.92f),
                LanguageCandidate("zh-Latn", 0.85f),
                LanguageCandidate("en", 0.65f)
            )
        )
        assertEquals("en", enRes.code)

        // Explicit non-AUTO hint wins even on pure Kanji
        val explicitJa = ScriptLanguageResolver.resolve(
            text = "日本経済新聞",
            hint = CohereLanguage.JA,
            mlKitCandidates = listOf(LanguageCandidate("zh", 0.99f))
        )
        assertEquals("ja", explicitJa.code)
        assertEquals(1.0f, explicitJa.confidence, 1e-5f)

        // Untranslated echo/blank detection
        assertTrue(ScriptLanguageResolver.looksUntranslated("こんにちは", "", "ja", "zh"))
        assertTrue(ScriptLanguageResolver.looksUntranslated("こんにちは", "こんにちは", "ja", "zh"))
        assertFalse(ScriptLanguageResolver.looksUntranslated("こんにちは", "你好", "ja", "zh"))
        assertFalse(ScriptLanguageResolver.looksUntranslated("你好", "你好", "zh", "zh-TW"))
    }

    @Test
    fun scriptLanguageResolver_fixesMixedScriptJapaneseGarblingScenario() {
        val sample = "Samuraiは分かりません。"

        // Strong script override beats wrong user hint (AUTO, EN, ZH)
        assertEquals("ja", ScriptLanguageResolver.resolve(sample, CohereLanguage.AUTO, emptyList()).code)
        assertEquals("ja", ScriptLanguageResolver.resolve(sample, CohereLanguage.EN, emptyList()).code)
        assertEquals("ja", ScriptLanguageResolver.resolve(sample, CohereLanguage.ZH, emptyList()).code)

        // Pure Latin with non-Latin hint (e.g. JA/ZH/KO) resolves via candidates/fallback
        val pureLatinUnderJa = ScriptLanguageResolver.resolve(
            text = "Starship flight test",
            hint = CohereLanguage.JA,
            mlKitCandidates = listOf(LanguageCandidate("en", 0.94f))
        )
        assertEquals("en", pureLatinUnderJa.code)

        // Pure Kanji with explicit JA hint stays JA
        assertEquals(
            "ja",
            ScriptLanguageResolver.resolve("日本経済新聞", CohereLanguage.JA, listOf(LanguageCandidate("zh", 0.98f))).code
        )

        // Strong overrides for KO, AR, EL, VI even if hint is EN
        assertEquals("ko", ScriptLanguageResolver.resolve("Hello 안녕", CohereLanguage.EN, emptyList()).code)
        assertEquals("ar", ScriptLanguageResolver.resolve("مرحبا بكم", CohereLanguage.EN, emptyList()).code)
        assertEquals("el", ScriptLanguageResolver.resolve("Γεια σας", CohereLanguage.EN, emptyList()).code)
        assertEquals("vi", ScriptLanguageResolver.resolve("cảm ơn bạn rất nhiều", CohereLanguage.EN, emptyList()).code)

        // OpenCC Chinese-only guard protects Japanese transcripts
        assertFalse(ScriptLanguageResolver.isPureChineseCandidate(sample, CohereLanguage.AUTO))
        assertFalse(ScriptLanguageResolver.isPureChineseCandidate("江戸幕府の天才官僚", CohereLanguage.AUTO))
        assertFalse(ScriptLanguageResolver.isPureChineseCandidate("小栗忠順", CohereLanguage.JA))
        assertFalse(ScriptLanguageResolver.isPureChineseCandidate("한국어 中文", CohereLanguage.AUTO))
        assertTrue(ScriptLanguageResolver.isPureChineseCandidate("语音识别软件", CohereLanguage.AUTO))
        assertTrue(ScriptLanguageResolver.isPureChineseCandidate("语音识别软件", CohereLanguage.ZH))

        // Boundary spacing separates ASCII letters <-> East Asian scripts, preserving digits + CJK
        assertEquals("Samurai は分かりません。", ScriptLanguageResolver.normalizeForTranslation(sample))
        assertEquals("私は Samurai です", ScriptLanguageResolver.normalizeForTranslation("私はSamuraiです"))
        assertEquals("2027年大河ドラマ", ScriptLanguageResolver.normalizeForTranslation("2027年大河ドラマ"))

        // Leaked source-script detection catches partial ML Kit corruption ("Samuraiは分享ません。")
        assertTrue(ScriptLanguageResolver.looksUntranslated(sample, "Samuraiは分享ません。", "ja", "zh-TW"))
        assertFalse(ScriptLanguageResolver.looksUntranslated(sample, "我不知道武士。", "ja", "zh-TW"))
        assertTrue(ScriptLanguageResolver.countLeakedSourceScriptChars(sample, "Samuraiは分享ません。", "zh-TW") == 4)
        assertEquals(0, ScriptLanguageResolver.countLeakedSourceScriptChars(sample, "我不知道武士。", "zh-TW"))

        // Korean / Arabic / Greek / CJK leaks
        assertTrue(ScriptLanguageResolver.looksUntranslated("안녕 hello", "안녕 你好", "ko", "zh-TW"))
        assertTrue(ScriptLanguageResolver.looksUntranslated("مرحبا", "مرحبا hello", "ar", "en"))
        assertTrue(ScriptLanguageResolver.looksUntranslated("Γεια σου", "Γεια you", "el", "en"))
        assertTrue(ScriptLanguageResolver.looksUntranslated("你好世界", "你好 world", "zh", "en"))
        assertFalse(ScriptLanguageResolver.looksUntranslated("你好世界", "Hello world", "zh", "en"))

        // Mixed-script run splitter
        val runs = ScriptLanguageResolver.splitMixedScriptRuns("Samurai は分かりません。")
        assertEquals(
            listOf(
                ScriptRun("Samurai", true),
                ScriptRun("は分かりません。", false)
            ),
            runs
        )
        val multiRuns = ScriptLanguageResolver.splitMixedScriptRuns("Last Samurai は東京で。")
        assertEquals(
            listOf(
                ScriptRun("Last Samurai", true),
                ScriptRun("は東京で。", false)
            ),
            multiRuns
        )
        // Non-mixed stays single run
        assertEquals(1, ScriptLanguageResolver.splitMixedScriptRuns("Hello world").size)
        assertEquals(1, ScriptLanguageResolver.splitMixedScriptRuns("分かりません。").size)

        // Leading Japanese topic particle stripper
        assertEquals("分かりません。", ScriptLanguageResolver.stripLeadingJapaneseTopicParticle("は分かりません。"))
        assertEquals("は", ScriptLanguageResolver.stripLeadingJapaneseTopicParticle("は"))
        assertEquals("東京", ScriptLanguageResolver.stripLeadingJapaneseTopicParticle("東京"))

        // HTTP chunking drops zero characters and respects maxChars
        val longJa = "江戸幕府の天才官僚・小栗忠順は、なぜ逆賊として葬られたのか。".repeat(15)
        val chunks = ScriptLanguageResolver.splitForHttpChunks(longJa, maxChars = 120)
        assertTrue("Expected multiple chunks", chunks.size > 2)
        assertTrue("All chunks must be <= 120 chars", chunks.all { it.length <= 120 })
        assertEquals("Chunking must preserve every single character", longJa, chunks.joinToString(""))

        val singleUnbroken = "a".repeat(250)
        val hardChunks = ScriptLanguageResolver.splitForHttpChunks(singleUnbroken, maxChars = 100)
        assertEquals(listOf(100, 100, 50), hardChunks.map { it.length })
        assertEquals(singleUnbroken, hardChunks.joinToString(""))
    }

    @Test
    fun googleTranslateResponseParser_parsesSegmentsEscapesNullsAndErrors() {
        val single = """[[["我不知道武士。","Samuraiは分かりません。",null,null,10]],null,"ja",null,null,null,null,[]]"""
        val parsedSingle = GoogleTranslateResponseParser.parse(single)
        assertEquals("我不知道武士。", parsedSingle.translatedText)
        assertEquals("ja", parsedSingle.detectedSourceLanguage)

        val multi = """[[["第一句，","first",null,null,3],[null,"skip",null,null,3],["\"引用\"\n第二句\u0021","second",null,null,3]],null,"zh-TW"]"""
        val parsedMulti = GoogleTranslateResponseParser.parse(multi)
        assertEquals("第一句，\"引用\"\n第二句!", parsedMulti.translatedText)
        assertEquals("zh-TW", parsedMulti.detectedSourceLanguage)

        val missingLang = """[[["Hello","こんにちは"]]]"""
        val parsedNoLang = GoogleTranslateResponseParser.parse(missingLang)
        assertEquals("Hello", parsedNoLang.translatedText)
        assertEquals(null, parsedNoLang.detectedSourceLanguage)

        val badInputs = listOf(
            "",
            "{}",
            """["not-an-array"]""",
            """[[["unterminated"""
        )
        for (bad in badInputs) {
            var threw = false
            try {
                GoogleTranslateResponseParser.parse(bad)
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue("Expected IllegalArgumentException for input: $bad", threw)
        }
    }

    @Test
    fun scriptLanguageResolver_andStickyTracker_fixItalianUnderEnglishLock() {
        val itSrc = "Non hanno una casa."
        val itEcho = "Non hanno una casa 。"

        // Punctuation/space-normalized skeleton catches '.' -> ' 。'
        assertEquals(
            ScriptLanguageResolver.letterDigitSkeleton(itSrc),
            ScriptLanguageResolver.letterDigitSkeleton(itEcho)
        )
        assertTrue(ScriptLanguageResolver.looksUntranslated(itSrc, itEcho, "en", "zh-TW"))
        assertTrue(ScriptLanguageResolver.looksUntranslated(itSrc, itSrc, "it", "zh-TW"))
        assertFalse(ScriptLanguageResolver.looksUntranslated(itSrc, "他們沒有家。", "it", "zh-TW"))
        assertTrue(ScriptLanguageResolver.looksUntranslated("Grazie!", "Grazie！", "en", "zh-TW"))

        // Partial Latin echo with zero target CJK script for zh-TW is caught
        assertTrue(ScriptLanguageResolver.looksUntranslated(itSrc, "Non hanno una home", "en", "zh-TW"))

        // Pure numeric strings with punctuation change must NOT trigger false positive
        assertFalse(ScriptLanguageResolver.looksUntranslated("2026.", "2026。", "en", "zh-TW"))

        // StickyLanguageTracker locked on EN switches cleanly to IT after two IT detections
        val tracker = StickyLanguageTracker()
        assertEquals(
            CohereLanguage.EN,
            tracker.observe(CohereLanguage.AUTO, "en", confidence = 0.95f, textLength = 20)
        )
        assertEquals(CohereLanguage.EN, tracker.effectiveLanguage(CohereLanguage.AUTO))

        assertEquals(
            CohereLanguage.EN,
            tracker.observe(CohereLanguage.AUTO, "it", confidence = 0.95f, textLength = itSrc.length)
        )
        assertEquals(
            CohereLanguage.IT,
            tracker.observe(CohereLanguage.AUTO, "it", confidence = 0.95f, textLength = "Buon Natale a tutti.".length)
        )
        assertEquals(CohereLanguage.IT, tracker.effectiveLanguage(CohereLanguage.AUTO))
    }

    @Test
    fun autoVad_adaptsNoiseFloorAndSpeechPace() {
        val frame = FloatArray(SileroVadEngine.FRAME_SAMPLES)
        fun fillFrame(rmsTarget: Float) {
            for (i in frame.indices) frame[i] = if (i % 2 == 0) rmsTarget else -rmsTarget
        }

        // 1. Quiet environment keeps low threshold
        var currentProb = 0.03f
        val quietSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { currentProb }
        )
        fillFrame(0.002f)
        repeat(160) { quietSeg.processSamples(frame) }
        val quietTel = quietSeg.autoVadTelemetry()
        assertTrue(quietTel.enabled)
        assertEquals(AutoVadNoiseLevel.QUIET, quietTel.noiseLevel)
        assertTrue("Quiet threshold should stay low (< 0.47): ${quietTel.effectiveStartThreshold}", quietTel.effectiveStartThreshold < 0.47f)

        // 2. BGM / noisy stream raises threshold and rejects weak false starts
        currentProb = 0.22f
        val noisySeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { currentProb }
        )
        fillFrame(0.03f)
        repeat(160) { noisySeg.processSamples(frame) }
        val noisyTel = noisySeg.autoVadTelemetry()
        assertEquals(AutoVadNoiseLevel.BGM_NOISY, noisyTel.noiseLevel)
        assertTrue("Noisy threshold should exceed quiet by > 0.10", noisyTel.effectiveStartThreshold > quietTel.effectiveStartThreshold + 0.10f)
        // Brief BGM spike at prob=0.45 (< effectiveStart) must not trigger speech
        currentProb = 0.45f
        val spikeEvents = noisySeg.processSamples(frame) + noisySeg.processSamples(frame)
        assertFalse(noisySeg.isSpeaking)
        assertTrue(spikeEvents.isEmpty())

        // 3. Continuous speech without syllabic modulation or short inter-pause stays NORMAL (no hard-split death spiral)
        currentProb = 0.92f
        val fastSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { currentProb }
        )
        fillFrame(0.05f)
        var hardSplits = 0
        repeat(280) {
            fastSeg.processSamples(frame).forEach { ev ->
                if (ev is SegmenterEvent.FinalSegment && ev.reason == "hard_split") hardSplits++
            }
        }
        assertTrue("Expected at least 1 hard split in 9s continuous speech, got $hardSplits", hardSplits >= 1)
        val autoContTel = fastSeg.autoVadTelemetry()
        assertEquals(AutoVadPace.NORMAL, autoContTel.speechPace)
        assertEquals(320, autoContTel.effectiveHangoverMs)
        assertEquals(4_600, autoContTel.effectiveHardSplitMs)

        // Explicit FAST profile tightens hangover to 230ms and hard split to 3600ms
        val explicitFastSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, autoVadProfile = AutoVadProfile.FAST, enableInterim = false),
            speechProbProvider = { currentProb }
        )
        val fastTel = explicitFastSeg.autoVadTelemetry()
        assertEquals(AutoVadPace.FAST, fastTel.speechPace)
        assertEquals(230, fastTel.effectiveHangoverMs)
        assertEquals(3_600, fastTel.effectiveHardSplitMs)

        // 4. Slow deliberate utterances with long pauses relax timings
        var slowProb = 0.02f
        val slowSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { slowProb }
        )
        fillFrame(0.02f)
        repeat(6) {
            // ~1.3s inter-utterance silence
            slowProb = 0.02f
            repeat(42) { slowSeg.processSamples(frame) }
            // ~0.77s speech
            slowProb = 0.90f
            repeat(24) { slowSeg.processSamples(frame) }
            // pause to flush utterance (~0.5s)
            slowProb = 0.02f
            repeat(18) { slowSeg.processSamples(frame) }
        }
        val slowTel = slowSeg.autoVadTelemetry()
        assertEquals(AutoVadPace.DELIBERATE, slowTel.speechPace)
        assertTrue("Deliberate hangover should relax (> 350ms), got ${slowTel.effectiveHangoverMs}", slowTel.effectiveHangoverMs > 350)
        assertTrue("Deliberate hard split should relax (> 4000ms), got ${slowTel.effectiveHardSplitMs}", slowTel.effectiveHardSplitMs > 4_000)
    }

    @Test
    fun autoVadV2_antiBgmDriftFalseAlarmNudgeAndDynamicCooldown() {
        val frame = FloatArray(SileroVadEngine.FRAME_SAMPLES) { i -> if (i % 2 == 0) 0.06f else -0.06f }

        // 1. False-alarm BGM burst rejected by active-speech filter nudges ambientProbEma up by +0.04f
        var falseProb = 0.05f
        val falseAlarmSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, preRollMs = 64, minSpeechStartFrames = 2, enableInterim = false),
            speechProbProvider = { falseProb }
        )
        val initialAmbient = falseAlarmSeg.autoVadTelemetry().ambientProbEma
        // 2 trigger frames (2 active) -> 6 low frames -> 1 blip (3 active, resets trailing silence) -> hangover
        // Produces endExclusive=11 (>= minSpeechFrames=8) with activeFrames=3 (< minActiveFrames=4) -> rejected!
        falseProb = 0.90f
        repeat(2) { falseAlarmSeg.processSamples(frame) }
        assertTrue(falseAlarmSeg.isSpeaking)
        falseProb = 0.02f
        val rejectedEvents = mutableListOf<SegmenterEvent>()
        repeat(6) { rejectedEvents.addAll(falseAlarmSeg.processSamples(frame)) }
        falseProb = 0.35f
        rejectedEvents.addAll(falseAlarmSeg.processSamples(frame))
        falseProb = 0.02f
        repeat(10) { rejectedEvents.addAll(falseAlarmSeg.processSamples(frame)) }
        assertFalse(falseAlarmSeg.isSpeaking)
        assertTrue("Rejected burst should emit no FinalSegment", rejectedEvents.none { it is SegmenterEvent.FinalSegment })
        val postFalseAmbient = falseAlarmSeg.autoVadTelemetry().ambientProbEma
        assertTrue("Expected false-alarm nudge to raise ambient floor ($initialAmbient -> $postFalseAmbient)", postFalseAmbient > initialAmbient + 0.03f)

        // 2. In-speech trailing low-prob frames gently drift ambientProbEma upward without hanging
        var driftProb = 0.02f
        val driftSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, minSpeechStartFrames = 2, enableInterim = false),
            speechProbProvider = { driftProb }
        )
        repeat(40) { driftSeg.processSamples(frame) }
        val beforeDrift = driftSeg.autoVadTelemetry().ambientProbEma
        driftProb = 0.90f
        repeat(6) { driftSeg.processSamples(frame) }
        driftProb = 0.22f // >= 0 && < effectiveStart * 0.85 while trailingSilenceFrames >= 2
        repeat(5) { driftSeg.processSamples(frame) }
        val afterDrift = driftSeg.autoVadTelemetry().ambientProbEma
        assertTrue("Expected in-speech anti-BGM drift to raise ambientProbEma ($beforeDrift -> $afterDrift)", afterDrift > beforeDrift)

        // 3. dynamicInterimCooldownMs = -1 suppresses all interim snapshots
        var p = 0.92f
        val suppressSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = true, interimIntervalMs = 300, minInterimMs = 300),
            speechProbProvider = { p }
        )
        suppressSeg.dynamicInterimCooldownMs = -1
        val suppressedInterims = mutableListOf<SegmenterEvent.InterimSnapshot>()
        repeat(70) {
            suppressSeg.processSamples(frame).forEach { ev ->
                if (ev is SegmenterEvent.InterimSnapshot) suppressedInterims.add(ev)
            }
        }
        assertTrue("dynamicInterimCooldownMs=-1 must suppress interims, got ${suppressedInterims.size}", suppressedInterims.isEmpty())

        // 4. dynamicInterimCooldownMs = 1_800 throttles interim cadence vs default 950ms
        val throttleSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = true, interimIntervalMs = 650, minInterimMs = 500, softSplitMs = 5_000, hardSplitMs = 6_000),
            speechProbProvider = { p }
        )
        throttleSeg.dynamicInterimCooldownMs = 1_800
        val throttledInterims = mutableListOf<SegmenterEvent.InterimSnapshot>()
        repeat(100) {
            throttleSeg.processSamples(frame).forEach { ev ->
                if (ev is SegmenterEvent.InterimSnapshot) throttledInterims.add(ev)
            }
        }
        assertTrue("Expected throttled interims (<= 2 in 3.2s), got ${throttledInterims.size}", throttledInterims.size <= 2)
        assertTrue("Expected at least 1 interim in 3.2s with 1800ms cooldown", throttledInterims.isNotEmpty())
    }

    @Test
    fun autoVadV3_fourYouTubeAcousticRegimesAndPreAsrGate() {
        val sr = 16_000
        val n = SileroVadEngine.FRAME_SAMPLES
        val rng = Random(2026)

        fun speechFormantFrame(frameIdx: Int, rmsScale: Float, modAmp: Float = 0.7f): FloatArray {
            val env = 0.55f + modAmp * 0.45f * sin(2.0 * PI * 5.0 * frameIdx * n / sr).toFloat()
            return FloatArray(n) { i ->
                val t = (frameIdx * n + i).toDouble() / sr
                val wave = 0.50 * sin(2.0 * PI * 520.0 * t) +
                    0.35 * sin(2.0 * PI * 1180.0 * t) +
                    0.15 * sin(2.0 * PI * 2150.0 * t)
                (wave * rmsScale * env).toFloat()
            }
        }

        fun applauseNoiseFrame(rmsScale: Float): FloatArray {
            return FloatArray(n) { (rng.nextFloat() * 2f - 1f) * rmsScale }
        }

        fun churchBellFrame(frameIdx: Int, rmsScale: Float): FloatArray {
            return FloatArray(n) { i ->
                val t = (frameIdx * n + i).toDouble() / sr
                (sin(2.0 * PI * 520.0 * t) * rmsScale).toFloat()
            }
        }

        fun bgmMusicFrame(frameIdx: Int, rmsScale: Float): FloatArray {
            return FloatArray(n) { i ->
                val t = (frameIdx * n + i).toDouble() / sr
                val wave = 0.50 * sin(2.0 * PI * 120.0 * t) +
                    0.30 * sin(2.0 * PI * 240.0 * t) +
                    0.20 * sin(2.0 * PI * 4500.0 * t)
                (wave * rmsScale).toFloat()
            }
        }

        // 1. CNN studio clean fast speech -> accepted promptly
        var p = 0.02f
        val cnnSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { p }
        )
        repeat(40) { cnnSeg.processSamples(FloatArray(n) { (rng.nextFloat() * 2f - 1f) * 0.0008f }) }
        val cnnEvents = mutableListOf<SegmenterEvent>()
        p = 0.90f
        for (idx in 0 until 26) cnnEvents.addAll(cnnSeg.processSamples(speechFormantFrame(idx, 0.08f)))
        p = 0.02f
        repeat(15) { cnnEvents.addAll(cnnSeg.processSamples(FloatArray(n))) }
        val cnnFinals = cnnEvents.filterIsInstance<SegmenterEvent.FinalSegment>()
        assertTrue("CNN clean speech must emit segment", cnnFinals.isNotEmpty())
        assertTrue("CNN speech SNR should be high", cnnFinals.first().snrDb > 12f)
        assertEquals(AutoVadRegime.STUDIO_CLEAN, cnnSeg.autoVadTelemetry().regime)

        // 2. TeNY Japanese Vlog: BGM-only steady harmonic bed with Silero=0.56 -> suppressed
        p = 0.22f
        val bgmSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { p }
        )
        for (idx in 0 until 120) bgmSeg.processSamples(bgmMusicFrame(idx, 0.035f))
        val bgmEvents = mutableListOf<SegmenterEvent>()
        p = 0.56f
        for (idx in 120 until 170) bgmEvents.addAll(bgmSeg.processSamples(bgmMusicFrame(idx, 0.036f)))
        p = 0.20f
        for (idx in 170 until 200) bgmEvents.addAll(bgmSeg.processSamples(bgmMusicFrame(idx, 0.035f)))
        assertTrue("BGM-only montage must produce zero false segments", bgmEvents.filterIsInstance<SegmenterEvent.FinalSegment>().isEmpty())

        // Speech overlaid (+8 dB SNR with 5 Hz syllabic modulation) over BGM -> accepted
        p = 0.90f
        val overlayEvents = mutableListOf<SegmenterEvent>()
        for (idx in 0 until 32) {
            val bgm = bgmMusicFrame(idx, 0.035f)
            val sp = speechFormantFrame(idx, 0.14f)
            val mix = FloatArray(n) { bgm[it] + sp[it] }
            overlayEvents.addAll(bgmSeg.processSamples(mix))
        }
        p = 0.20f
        for (idx in 32 until 60) overlayEvents.addAll(bgmSeg.processSamples(bgmMusicFrame(idx, 0.035f)))
        assertTrue("Speech over BGM must still be captured", overlayEvents.filterIsInstance<SegmenterEvent.FinalSegment>().isNotEmpty())

        // 3. Vatican outdoor applause (broadband noise, Silero=0.60) & church bell (narrowband 520Hz, Silero=0.62) -> rejected
        p = 0.05f
        val vaticanSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { p }
        )
        repeat(30) { vaticanSeg.processSamples(applauseNoiseFrame(0.015f)) }
        val applauseEvents = mutableListOf<SegmenterEvent>()
        p = 0.60f
        repeat(45) { applauseEvents.addAll(vaticanSeg.processSamples(applauseNoiseFrame(0.09f))) }
        p = 0.04f
        repeat(25) { applauseEvents.addAll(vaticanSeg.processSamples(applauseNoiseFrame(0.01f))) }
        assertTrue("Broadband applause must produce zero false segments", applauseEvents.filterIsInstance<SegmenterEvent.FinalSegment>().isEmpty())

        vaticanSeg.reset()
        p = 0.05f
        repeat(20) { vaticanSeg.processSamples(applauseNoiseFrame(0.004f)) }
        val bellEvents = mutableListOf<SegmenterEvent>()
        p = 0.62f
        for (idx in 0 until 45) bellEvents.addAll(vaticanSeg.processSamples(churchBellFrame(idx, 0.08f)))
        p = 0.04f
        repeat(25) { bellEvents.addAll(vaticanSeg.processSamples(FloatArray(n))) }
        assertTrue("Pure tonal church bell must produce zero false segments", bellEvents.filterIsInstance<SegmenterEvent.FinalSegment>().isEmpty())

        // 4. AP Press Conference quiet off-mic reporter (RMS ~0.010, +6 dB SNR, Silero=0.40) -> boosted & captured; 1-frame click rejected
        val analyzer = AcousticSpeechAnalyzer(sr, n)
        repeat(15) {
            val quiet = applauseNoiseFrame(0.004f)
            val m = analyzer.analyzeFrame(quiet, n, EnergyVadDetector.computeRms(quiet, n))
            analyzer.updateAmbientStats(m, 0.03f, isSpeechActive = false)
        }
        val reporterFrame = speechFormantFrame(2, 0.016f, modAmp = 0.1f)
        val repMetrics = analyzer.analyzeFrame(reporterFrame, n, EnergyVadDetector.computeRms(reporterFrame, n))
        val boosted = analyzer.fuseSpeechProbability(0.40f, repMetrics, autoVadEnabled = true)
        assertTrue("Quiet clear off-mic reporter speech should be boosted above 0.40, got $boosted", boosted > 0.45f)

        val apSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { p }
        )
        p = 0.03f
        repeat(25) { apSeg.processSamples(FloatArray(n) { 0.002f * sin(2.0 * PI * 80.0 * it / sr).toFloat() }) }
        p = 0.90f
        val shutterEvents = apSeg.processSamples(applauseNoiseFrame(0.25f)).toMutableList() // single-frame shutter click
        p = 0.03f
        repeat(15) { shutterEvents.addAll(apSeg.processSamples(FloatArray(n))) }
        assertTrue("Single-frame shutter click must be rejected", shutterEvents.filterIsInstance<SegmenterEvent.FinalSegment>().isEmpty())
    }

    @Test
    fun hallucinationFilter_blocksGhostSentencesNoiseTagsAndCrossScriptArtifacts() {
        // Tier-1 unconditional watermarks & subtitle credits
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("Subtitles by Amara.org community"))
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("字幕由XX字幕組製作"))
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("MBC 뉴스"))

        // Non-speech bracket / music tags
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("[Music]"))
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("(拍手)"))
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("♪ ♫ ♪"))

        // Severe repetition loops
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("ああああああ"))
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("uh uh uh uh uh"))

        // Tier-2 YouTube outro ghosts: blocked on noisy/low-confidence segments, kept on clean studio speech
        assertEquals(
            "",
            TranscriptSanitizer.filterLiveTranscript(
                "ご視聴ありがとうございました。",
                avgLogProb = -0.65f,
                snrDb = 4.0f
            )
        )
        assertEquals(
            "",
            TranscriptSanitizer.filterLiveTranscript(
                "Thank you for watching!",
                avgLogProb = -0.2f,
                snrDb = 5.0f
            )
        )
        assertEquals(
            "Thank you for watching!",
            TranscriptSanitizer.filterLiveTranscript(
                "Thank you for watching!",
                avgLogProb = -0.10f,
                noSpeechProb = 0.02f,
                speechConfidence = 0.95f,
                snrDb = 20.0f
            )
        )

        // Vatican applause cross-script ghost ("الله" on Italian speech)
        assertEquals(
            "",
            TranscriptSanitizer.filterLiveTranscript(
                "الله",
                avgLogProb = -0.70f,
                snrDb = 5.0f,
                expectedSource = CohereLanguage.IT
            )
        )
        // Genuine Arabic input when expectedSource is AR stays untouched
        assertEquals(
            "الله أكبر",
            TranscriptSanitizer.filterLiveTranscript(
                "الله أكبر",
                avgLogProb = -0.20f,
                snrDb = 18.0f,
                expectedSource = CohereLanguage.AR
            )
        )

        // Confidence rejection helper
        assertTrue(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 4, avgLogProb = -0.2f, noSpeechProb = 0.65f))
        assertTrue(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 2, avgLogProb = -1.15f, noSpeechProb = 0.18f))
        assertFalse(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 8, avgLogProb = -0.35f, noSpeechProb = 0.05f))

        // Spurious inter-CJK space collapsing before OpenCC conversion
        assertEquals("这个软件的视频", TraditionalChineseConverter.collapseCjkInternalSpaces("这 个 软 件 的 视 频"))
        assertEquals("Hello 世界", TraditionalChineseConverter.collapseCjkInternalSpaces("Hello 世界"))
        val stChars = javaClass.classLoader!!.getResourceAsStream("opencc/STCharacters.txt")!!
        val stPhrases = javaClass.classLoader!!.getResourceAsStream("opencc/STPhrases.txt")!!
        val twVariants = javaClass.classLoader!!.getResourceAsStream("opencc/TWVariants.txt")
        val twPhrases = javaClass.classLoader!!.getResourceAsStream("opencc/TWPhrases.txt")
        val converter = TraditionalChineseConverter.fromOpenCcStreams(stChars, stPhrases, twVariants, twPhrases)
        assertEquals("這個軟體的影片", converter.convert("这 个 软 件 的 视 频"))
        assertEquals("Hello 世界", converter.convert("Hello 世界"))
    }

    @Test
    fun autoVadV3_heldOutValidationFourYouTubeVideos() {
        val sr = 16_000
        val n = SileroVadEngine.FRAME_SAMPLES
        val rng = Random(20261229)

        fun nextGauss(): Double {
            val u1 = max(1e-7, rng.nextDouble())
            val u2 = rng.nextDouble()
            return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
        }

        // 1. SKQK9MyCNrA (Bloomberg Surveillance): bumper jingle rejected, fast post-bumper recovery, VoIP guest accepted
        var p = 0.22f
        val bloombergSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { p }
        )
        val bumperFrame: (Int) -> FloatArray = { idx ->
            FloatArray(n) { i ->
                val t = (idx * n + i).toDouble() / sr
                (0.09 * (0.55 * sin(2.0 * PI * 120.0 * t) + 0.30 * sin(2.0 * PI * 240.0 * t) + 0.15 * sin(2.0 * PI * 1046.0 * t))).toFloat()
            }
        }
        repeat(140) { idx -> bloombergSeg.processSamples(bumperFrame(idx)) }
        val preRecoveryAmbient = bloombergSeg.autoVadTelemetry().ambientProbEma
        assertTrue("Expected elevated ambient after bumper ($preRecoveryAmbient)", preRecoveryAmbient >= 0.18f)

        p = 0.02f
        repeat(25) { bloombergSeg.processSamples(FloatArray(n) { (nextGauss() * 0.001).toFloat() }) }
        val postRecoveryAmbient = bloombergSeg.autoVadTelemetry().ambientProbEma
        assertTrue("Expected fast post-bumper recovery < 0.10, got $postRecoveryAmbient", postRecoveryAmbient < 0.10f)

        val voipEvents = mutableListOf<SegmenterEvent>()
        p = 0.88f
        for (idx in 0 until 26) {
            val env = 0.55f + 0.45f * sin(2.0 * PI * 4.5 * idx * n / sr).toFloat()
            val f = FloatArray(n) { i ->
                val t = (idx * n + i).toDouble() / sr
                ((0.5 * sin(2.0 * PI * 480.0 * t) + 0.35 * sin(2.0 * PI * 1350.0 * t) + 0.15 * sin(2.0 * PI * 2400.0 * t)) * 0.035 * env + nextGauss() * 0.002).toFloat()
            }
            voipEvents.addAll(bloombergSeg.processSamples(f))
        }
        p = 0.02f
        repeat(15) { voipEvents.addAll(bloombergSeg.processSamples(FloatArray(n))) }
        assertTrue("Bloomberg VoIP guest must emit segment", voipEvents.any { it is SegmenterEvent.FinalSegment })

        // 2. egdp_sPdYww (Seiyuu radio): bass BGM bed rejected, female speech+BGM accepted, genuine そうそうそうそう kept
        p = 0.20f
        val radioSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { p }
        )
        fun radioBgmFrame(idx: Int): FloatArray = FloatArray(n) { i ->
            val t = (idx * n + i).toDouble() / sr
            (0.035 * (0.55 * sin(2.0 * PI * 110.0 * t) + 0.25 * sin(2.0 * PI * 220.0 * t) + 0.12 * sin(2.0 * PI * 440.0 * t) + 0.08 * nextGauss())).toFloat()
        }
        repeat(35) { idx -> radioSeg.processSamples(radioBgmFrame(idx)) }
        p = 0.56f
        val bgmOnlyEvents = mutableListOf<SegmenterEvent>()
        repeat(40) { idx -> bgmOnlyEvents.addAll(radioSeg.processSamples(radioBgmFrame(idx + 35))) }
        p = 0.04f
        repeat(20) { idx -> bgmOnlyEvents.addAll(radioSeg.processSamples(radioBgmFrame(idx + 75))) }
        assertTrue("Radio bass BGM bed must be rejected", bgmOnlyEvents.none { it is SegmenterEvent.FinalSegment })

        p = 0.90f
        val femaleEvents = mutableListOf<SegmenterEvent>()
        for (idx in 0 until 26) {
            val bgm = radioBgmFrame(idx + 100)
            val env = 0.5f + 0.5f * sin(2.0 * PI * 5.5 * idx * n / sr).toFloat()
            val f = FloatArray(n) { i ->
                val t = (idx * n + i).toDouble() / sr
                bgm[i] + (0.07 * env * (0.45 * sin(2.0 * PI * 700.0 * t) + 0.35 * sin(2.0 * PI * 1950.0 * t) + 0.20 * sin(2.0 * PI * 3100.0 * t))).toFloat()
            }
            femaleEvents.addAll(radioSeg.processSamples(f))
        }
        p = 0.04f
        repeat(18) { idx -> femaleEvents.addAll(radioSeg.processSamples(radioBgmFrame(idx + 126))) }
        assertTrue("Seiyuu female speech over BGM must be accepted", femaleEvents.any { it is SegmenterEvent.FinalSegment })

        assertEquals(
            "そうそうそうそう",
            TranscriptSanitizer.filterLiveTranscript("そうそうそうそう", avgLogProb = -0.15f, snrDb = 16.0f)
        )
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("あはは", avgLogProb = -0.60f, snrDb = 5.0f))
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("[笑]"))
        assertEquals("", TranscriptSanitizer.filterLiveTranscript("ふふふふふ"))

        // 3. gycgGXSG5Dg (Miyazaki interview): soft gravelly speech rescued, DELIBERATE hangover >= 400ms, sudden +34dB rock trailer rejected
        val analyzer = AcousticSpeechAnalyzer(sampleRate = sr, frameSamples = n)
        repeat(30) {
            val q = FloatArray(n) { (nextGauss() * 0.002).toFloat() }
            val m = analyzer.analyzeFrame(q, n, EnergyVadDetector.computeRms(q, n))
            analyzer.updateAmbientStats(m, rawSileroProb = 0.02f, isSpeechActive = false)
        }
        var rescuedCount = 0
        for (idx in 0 until 20) {
            val env = 0.55f + 0.45f * sin(2.0 * PI * 3.0 * idx * n / sr).toFloat()
            val frame = FloatArray(n) { i ->
                val t = (idx * n + i).toDouble() / sr
                (0.022 * env * (0.35 * sin(2.0 * PI * 115.0 * t) + 0.30 * sin(2.0 * PI * 480.0 * t) + 0.20 * sin(2.0 * PI * 1150.0 * t) + 0.15 * nextGauss() * 0.7) + nextGauss() * 0.0012).toFloat()
            }
            val m = analyzer.analyzeFrame(frame, n, EnergyVadDetector.computeRms(frame, n))
            val fused = analyzer.fuseSpeechProbability(sileroProb = 0.36f, metrics = m, autoVadEnabled = true)
            if (fused > 0.36f) rescuedCount++
        }
        assertTrue("Expected soft gravelly Miyazaki speech to be rescued by Rule 4, got $rescuedCount frames", rescuedCount >= 5)

        var delibProb = 0.02f
        val delibSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { delibProb }
        )
        repeat(6) {
            delibProb = 0.02f
            repeat(42) { delibSeg.processSamples(FloatArray(n) { (nextGauss() * 0.0015).toFloat() }) }
            delibProb = 0.90f
            for (idx in 0 until 24) {
                val f = FloatArray(n) { i ->
                    val t = (idx * n + i).toDouble() / sr
                    (0.04 * (0.5 * sin(2.0 * PI * 480.0 * t) + 0.5 * sin(2.0 * PI * 1200.0 * t))).toFloat()
                }
                delibSeg.processSamples(f)
            }
            delibProb = 0.02f
            repeat(18) { delibSeg.processSamples(FloatArray(n) { (nextGauss() * 0.0015).toFloat() }) }
        }
        val delibTel = delibSeg.autoVadTelemetry()
        assertEquals(AutoVadPace.DELIBERATE, delibTel.speechPace)
        assertTrue("DELIBERATE hangover must be >= 400ms, got ${delibTel.effectiveHangoverMs}", delibTel.effectiveHangoverMs >= 400)

        val trailerSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, enableInterim = false),
            speechProbProvider = { p }
        )
        p = 0.02f
        repeat(35) { trailerSeg.processSamples(FloatArray(n) { (nextGauss() * 0.002).toFloat() }) }
        p = 0.62f
        val trailerEvents = mutableListOf<SegmenterEvent>()
        repeat(45) { idx ->
            val f = FloatArray(n) { i ->
                val t = (idx * n + i).toDouble() / sr
                (0.22 * (0.55 * sin(2.0 * PI * 95.0 * t) + 0.20 * sin(2.0 * PI * 190.0 * t) + 0.15 * sin(2.0 * PI * 4800.0 * t) + 0.10 * nextGauss())).toFloat()
            }
            trailerEvents.addAll(trailerSeg.processSamples(f))
        }
        p = 0.02f
        repeat(20) { trailerEvents.addAll(trailerSeg.processSamples(FloatArray(n) { (nextGauss() * 0.002).toFloat() })) }
        assertTrue("Sudden +34dB rock/bass anime trailer must be rejected", trailerEvents.none { it is SegmenterEvent.FinalSegment })

        // 4. pPG5K1JXPrI (Nakata & Kitano): short raspy reply kept vs noisy blip rejected
        assertFalse(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 2, avgLogProb = -1.12f, noSpeechProb = 0.02f))
        assertTrue(CohereTranscribeEngine.shouldRejectChunk(tokenCount = 2, avgLogProb = -1.08f, noSpeechProb = 0.22f))
    }

    private fun createPcm16Wav(sampleRate: Int, channels: Int, durationSamples: Int): ByteArray {
        val dataSize = durationSamples * channels * 2
        val baos = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * 2)
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        baos.write(header.array())

        val dataBuf = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until durationSamples) {
            val sample = (sin(2.0 * PI * 440.0 * i / sampleRate) * 16_000).toInt().toShort()
            repeat(channels) { dataBuf.putShort(sample) }
        }
        baos.write(dataBuf.array())
        return baos.toByteArray()
    }
}
