package com.cohere.transcribe.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class V39HybridLiturgyTest {

    private fun rms(samples: FloatArray, start: Int = 0, end: Int = samples.size): Float {
        if (end <= start) return 0f
        var sum = 0.0
        for (i in start until end) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / (end - start)).toFloat()
    }

    @Test
    fun chantDynamicSubModeSwitchesBetweenSpokenAndSustainedChoir() {
        val seg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = false, autoVadProfile = AutoVadProfile.CHANT),
            speechProbProvider = { 0.85f }
        )

        // Idle telemetry stays strictly at v3.8.0 chant defaults
        val idle = seg.autoVadTelemetry()
        assertFalse(idle.chantSubModeSpoken)
        assertEquals(850, idle.effectiveHangoverMs)
        assertEquals(4_500, idle.effectiveSoftSplitMs)
        assertEquals(8_000, idle.effectiveHardSplitMs)

        // Feed ~1.5 s of speech-like modulated broadband multi-harmonic audio (low tonal peak, high syllabic mod)
        val rng = Random(42)
        val spokenBlock = FloatArray(512)
        var sampleIdx = 0
        repeat(60) {
            val blockEnv = if ((it / 3) % 2 == 0) 1.0 else 0.18
            for (i in 0 until 512) {
                val t = (sampleIdx + i).toDouble() / 16_000.0
                val wave = 0.25 * sin(2.0 * PI * 380.0 * t) +
                    0.22 * sin(2.0 * PI * 640.0 * t) +
                    0.18 * sin(2.0 * PI * 980.0 * t) +
                    0.16 * sin(2.0 * PI * 1450.0 * t) +
                    0.12 * sin(2.0 * PI * 2100.0 * t) +
                    0.07 * (rng.nextDouble() * 2.0 - 1.0)
                spokenBlock[i] = (0.18 * blockEnv * wave).toFloat()
            }
            sampleIdx += 512
            seg.processSamples(spokenBlock)
        }

        val spokenTel = seg.autoVadTelemetry()
        assertTrue("Expected chantSubModeSpoken=true after spoken frames", spokenTel.chantSubModeSpoken)
        assertEquals(440, spokenTel.effectiveHangoverMs)
        assertEquals(2_800, spokenTel.effectiveSoftSplitMs)
        assertEquals(5_200, spokenTel.effectiveHardSplitMs)

        // Feed sustained tonal organ/choir harmonic note -> flips smoothly back to chant long-phrase mode
        val choirBlock = FloatArray(512)
        repeat(80) {
            for (i in 0 until 512) {
                val t = (sampleIdx + i).toDouble() / 16_000.0
                val wave = 0.80 * sin(2.0 * PI * 320.0 * t) + 0.20 * sin(2.0 * PI * 640.0 * t)
                choirBlock[i] = (0.18 * wave).toFloat()
            }
            sampleIdx += 512
            seg.processSamples(choirBlock)
        }

        val choirTel = seg.autoVadTelemetry()
        assertFalse("Expected chantSubModeSpoken=false after sustained tonal choir frames", choirTel.chantSubModeSpoken)
        assertEquals(850, choirTel.effectiveHangoverMs)
        assertEquals(4_500, choirTel.effectiveSoftSplitMs)
        assertEquals(8_000, choirTel.effectiveHardSplitMs)
    }

    @Test
    fun chantModeSuppressesBroadbandApplauseWhilePassingModulatedChoir() {
        val rng = Random(7)
        val applauseAnalyzer = AcousticSpeechAnalyzer(sampleRate = 16_000, frameSamples = 512)
        val applauseFrame = FloatArray(512)
        var fusedApplause = 1f
        repeat(18) {
            for (i in 0 until 512) {
                applauseFrame[i] = ((rng.nextDouble() * 2.0 - 1.0) * 0.25).toFloat()
            }
            val metrics = applauseAnalyzer.analyzeFrame(applauseFrame, 512, rms(applauseFrame))
            fusedApplause = applauseAnalyzer.fuseSpeechProbability(0.85f, metrics, autoVadEnabled = true, chantMode = true)
        }
        assertTrue("Expected broadband applause prob < 0.30 in chantMode, got $fusedApplause", fusedApplause < 0.30f)
        assertFalse(
            AcousticSpeechAnalyzer.validateSpeechSegment(
                validSpecFrames = 12,
                meanFlatness = 0.72f,
                meanTonal = 0.12f,
                maxSnrDb = 10f,
                peakFusedProb = 0.90f,
                meanActiveFusedProb = 0.85f,
                meanSpeechBand = 0.50f,
                chantMode = true
            )
        )

        val choirAnalyzer = AcousticSpeechAnalyzer(sampleRate = 16_000, frameSamples = 512)
        val choirFrame = FloatArray(512)
        var sampleIdx = 0
        var passed = 0
        repeat(24) { step ->
            for (i in 0 until 512) {
                val t = (sampleIdx + i).toDouble() / 16_000.0
                val env = 0.25 + 0.75 * abs(sin(2.0 * PI * 2.5 * t))
                choirFrame[i] = (0.16 * env * (0.6 * sin(2.0 * PI * 320.0 * t) + 0.4 * sin(2.0 * PI * 640.0 * t))).toFloat()
            }
            sampleIdx += 512
            val metrics = choirAnalyzer.analyzeFrame(choirFrame, 512, rms(choirFrame))
            val fused = choirAnalyzer.fuseSpeechProbability(0.85f, metrics, autoVadEnabled = true, chantMode = true)
            if (step >= 10 && fused >= 0.80f) passed++
        }
        assertTrue("Modulated choir must remain unattenuated, passed=$passed", passed >= 10)
    }

    @Test
    fun semanticEndpointEvaluatorHandlesItalianAndLatinDanglingClauses() {
        assertEquals(SemanticBoundaryState.DANGLING_CONTINUATION, SemanticEndpointEvaluator.classify("la grazia del"))
        assertEquals(SemanticBoundaryState.DANGLING_CONTINUATION, SemanticEndpointEvaluator.classify("nel nome della"))
        assertEquals(SemanticBoundaryState.DANGLING_CONTINUATION, SemanticEndpointEvaluator.classify("nell'ora dell'"))
        assertEquals(SemanticBoundaryState.DANGLING_CONTINUATION, SemanticEndpointEvaluator.classify("in caelo et in"))
        assertEquals(SemanticBoundaryState.NEUTRAL, SemanticEndpointEvaluator.classify("Piazza S."))
        assertEquals(SemanticBoundaryState.COMPLETE_CLAUSE, SemanticEndpointEvaluator.classify("Buon anno a tutti."))
    }

    @Test
    fun chantPreprocessorLocalDrcLiftsQuietCongregationAndPreservesSilenceAndHpf() {
        val sr = 16_000
        val loudLen = sr // 1.0 s leader @ ~0.28 RMS
        val quietLen = sr * 2 // 2.0 s distant congregation @ ~0.025 RMS
        val silenceLen = sr // 1.0 s near-silence @ ~0.0005 RMS
        val mixed = FloatArray(loudLen + quietLen + silenceLen)
        for (i in 0 until loudLen) {
            mixed[i] = (0.28 * kotlin.math.sqrt(2.0) * sin(2.0 * PI * 500.0 * i / sr)).toFloat()
        }
        for (i in 0 until quietLen) {
            val idx = loudLen + i
            mixed[idx] = (0.025 * kotlin.math.sqrt(2.0) * sin(2.0 * PI * 500.0 * i / sr)).toFloat()
        }
        for (i in 0 until silenceLen) {
            val idx = loudLen + quietLen + i
            mixed[idx] = (0.0005 * sin(2.0 * PI * 500.0 * i / sr)).toFloat()
        }

        val out = ChantAudioPreprocessor.preprocessForChant(mixed, sr)
        // Check tail of quiet section (after DRC release settles)
        val quietRmsIn = rms(mixed, loudLen + sr, loudLen + quietLen)
        val quietRmsOut = rms(out, loudLen + sr, loudLen + quietLen)
        assertTrue(
            "Expected quiet congregation boosted >= 1.6x (in=$quietRmsIn, out=$quietRmsOut)",
            quietRmsOut >= quietRmsIn * 1.6f
        )

        // Check tail of silence section (never pumped above noise gate)
        val silRmsOut = rms(out, loudLen + quietLen + sr / 2, mixed.size)
        assertTrue("Expected silence unboosted (< 0.0015), got $silRmsOut", silRmsOut < 0.0015f)

        // HPF preserves 50 Hz vs 500 Hz attenuation on combined stationary tones
        val n = sr
        val combined = FloatArray(n) { i ->
            (0.25 * sin(2.0 * PI * 50.0 * i / n) + 0.25 * sin(2.0 * PI * 500.0 * i / n)).toFloat()
        }
        fun toneMag(samples: FloatArray, freqHz: Double): Double {
            var re = 0.0
            var im = 0.0
            val start = samples.size / 4
            for (i in start until samples.size) {
                val angle = 2.0 * PI * freqHz * i / n
                re += samples[i] * kotlin.math.cos(angle)
                im += samples[i] * sin(angle)
            }
            return sqrt(re * re + im * im) / (samples.size - start)
        }
        val proc = ChantAudioPreprocessor.preprocessForChant(combined, sr)
        val ratioBefore = toneMag(combined, 50.0) / toneMag(combined, 500.0)
        val ratioAfter = toneMag(proc, 50.0) / toneMag(proc, 500.0)
        assertTrue("50 Hz HPF must attenuate relative to 500 Hz", ratioAfter < ratioBefore * 0.50)
    }

    @Test
    fun offlineLanguageDetectorDistinguishesItalianRosaryFromLatinAngelus() {
        val itRosary = "Ave, o Maria, piena di grazia, il Signore è con te. Santa Maria, Madre di Dio, prega per noi peccatori, adesso e nell'ora della nostra morte"
        assertEquals("it", OfflineLanguageDetector.detect(itRosary, CohereLanguage.AUTO).baseCode)

        val laAngelus = "Angelus Domini nuntiavit Mariae, et concepit de Spiritu Sancto. Ora pro nobis, sancta Dei Genetrix."
        assertEquals("la", OfflineLanguageDetector.detect(laAngelus, CohereLanguage.AUTO).baseCode)
    }

    @Test
    fun liturgicalChantAlignerV2SupportsAngelusRosaryLoretoAndChristmasWithStrictGuards() {
        val angelusLa = LiturgicalChantAligner.align("Angelus Domini nuntiavit Mariae, et concepit de Spiritu Sancto", chantMode = true)
        assertNotNull(angelusLa)
        assertEquals("la", angelusLa!!.detectedLang)
        assertTrue(angelusLa.zhTw.contains("主的天使向瑪利亞報喜"))

        val blessingLa = LiturgicalChantAligner.align("Benedicat vos omnipotens Deus, Pater, et Filius, et Spiritus Sanctus", chantMode = true)
        assertNotNull(blessingLa)
        assertEquals("la", blessingLa!!.detectedLang)

        val introitLa = LiturgicalChantAligner.align("Puer natus est nobis, et filius datus est nobis", chantMode = true)
        assertNotNull(introitLa)
        assertEquals("la", introitLa!!.detectedLang)

        val rosaryIt = LiturgicalChantAligner.align("Ave, o Maria, piena di grazia, il Signore è con te", chantMode = false)
        assertNotNull(rosaryIt)
        assertEquals("it", rosaryIt!!.detectedLang)
        assertTrue(rosaryIt.zhTw.contains("萬福瑪利亞"))

        val massIt = LiturgicalChantAligner.align("Il Signore sia con voi", chantMode = false)
        assertNotNull(massIt)
        assertEquals("it", massIt!!.detectedLang)
        assertEquals("願主與你們同在", massIt.zhTw)

        val loretoExact = LiturgicalChantAligner.align("Prega per noi", chantMode = false)
        assertNotNull(loretoExact)
        assertEquals("it", loretoExact!!.detectedLang)

        // Short Italian phrase must NOT hijack ordinary prose when chantMode = false
        val proseNegatives = listOf(
            "Buongiorno a tutti, oggi vi ringrazio per la vostra presenza a Roma.",
            "Il nostro programma televisivo trasmette la conferenza in diretta.",
            "Hello everyone, welcome back to our weekly engineering standup meeting.",
            "Si vis pacem, para bellum, inquit scriptor antiquus.",
            "Oggi parliamo di tecnologia e di nuove soluzioni per tutti noi."
        )
        for (neg in proseNegatives) {
            assertNull("False positive (chantMode=false) for: $neg", LiturgicalChantAligner.align(neg, chantMode = false))
            assertNull("False positive (chantMode=true) for: $neg", LiturgicalChantAligner.align(neg, chantMode = true))
        }
    }

    @Test
    fun transcriptSanitizerPreservesLiturgicalRefrainsAndRejectsFillerLoops() {
        val loreto = "Prega per noi prega per noi prega per noi prega per noi prega per noi"
        assertTrue(LiturgicalChantAligner.isLiturgicalRepetitionSafe(loreto))
        assertTrue(TranscriptSanitizer.filterLiveTranscript(loreto, chantMode = false).isNotBlank())

        val kyrie = "Kyrie kyrie kyrie kyrie kyrie"
        assertTrue(TranscriptSanitizer.filterLiveTranscript(kyrie, chantMode = true).isNotBlank())

        val filler = "uh uh uh uh uh"
        assertEquals("", TranscriptSanitizer.filterLiveTranscript(filler, chantMode = false))
    }

    @Test
    fun stickyLanguageTrackerUnlocksOnTwoLowConfidenceResults() {
        val tracker = StickyLanguageTracker()
        tracker.observe(CohereLanguage.AUTO, "it", confidence = 0.94f, textLength = 24)
        assertEquals(CohereLanguage.IT, tracker.lockedLanguage)

        assertFalse(tracker.onLowConfidenceResult(-1.2f))
        assertEquals(CohereLanguage.IT, tracker.lockedLanguage)

        assertTrue(tracker.onLowConfidenceResult(-1.2f))
        assertNull(tracker.lockedLanguage)
        assertEquals(CohereLanguage.AUTO, tracker.effectiveLanguage(CohereLanguage.AUTO))
    }

    @Test
    fun glossaryBiasingWrongTargetCorrectionsWorkPreAndPostOpenCc() {
        val entries = GlossaryBiasing.parse(GlossaryBiasing.PRESET_LITURGICAL_CHANT)
        val popeEntry = entries.firstOrNull { it.canonical == "Papa Leone XIV" }
        assertNotNull(popeEntry)
        assertTrue(popeEntry!!.wrongTargets.contains("教宗獅子十四世"))

        val fakeToTrad: (String) -> String = { s ->
            s.replace("狮子", "獅子").replace("灵", "靈").replace("圣", "聖")
        }

        val popeFixed = GlossaryBiasing.preserveTargetTermsAfterOpenCc(
            sourceText = "Il messaggio di Papa Leone XIV",
            convertedText = fakeToTrad("教宗狮子十四世的訊息"),
            entries = entries,
            toTraditionalFn = fakeToTrad
        )
        assertEquals("教宗良十四世的訊息", popeFixed)

        val spiritFixed = GlossaryBiasing.applyPostTranslationGlossary(
            sourceText = "Nel nome dello Spirito Santo",
            translatedText = "因聖靈之名",
            entries = entries
        )
        assertEquals("因聖神之名", spiritFixed)

        // Unrelated text without matching source term MUST remain unchanged
        val unrelated = GlossaryBiasing.applyPostTranslationGlossary(
            sourceText = "We saw a lion at the zoo",
            translatedText = "我們在動物園看到獅子",
            entries = entries
        )
        assertEquals("我們在動物園看到獅子", unrelated)
    }
}
