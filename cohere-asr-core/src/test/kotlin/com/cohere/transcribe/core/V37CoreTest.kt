package com.cohere.transcribe.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class V37CoreTest {

    @Test
    fun plosiveDipImmunityRejects64msDipAfterSoftSplitMs() {
        var step = 0
        val seg = LiveSpeechSegmenter(
            config = VadConfig(
                autoVadEnabled = true,
                autoVadProfile = AutoVadProfile.NORMAL,
                enableInterim = false
            )
        ) {
            step++
            // 2-frame (64ms) plosive dip at frames 82..83 after softSplitMs (75 frames = 2400ms)
            if (step in 82..83) 0.12f else 0.90f
        }
        val frame = FloatArray(512) { i -> (0.08 * sin(2.0 * PI * 420.0 * i / 16_000.0)).toFloat() }
        val events = ArrayList<SegmenterEvent>()
        repeat(95) { events.addAll(seg.processSamples(frame)) }
        assertTrue(
            "64ms plosive dip must NOT cause premature soft_split, got $events",
            events.none { it is SegmenterEvent.FinalSegment && it.reason == "soft_split" }
        )
    }

    @Test
    fun autoVadV4NoDeathSpiralAndProfileTimings() {
        val frame = FloatArray(512) { 0.08f }
        val autoSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, autoVadProfile = AutoVadProfile.AUTO, enableInterim = false),
            speechProbProvider = { 0.92f }
        )
        repeat(320) { autoSeg.processSamples(frame) }
        val autoTel = autoSeg.autoVadTelemetry()
        assertEquals(AutoVadPace.NORMAL, autoTel.speechPace)
        assertEquals(320, autoTel.effectiveHangoverMs)
        assertEquals(2_400, autoTel.effectiveSoftSplitMs)
        assertEquals(4_600, autoTel.effectiveHardSplitMs)

        val delibSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, autoVadProfile = AutoVadProfile.DELIBERATE, enableInterim = false),
            speechProbProvider = { 0.9f }
        )
        val delibTel = delibSeg.autoVadTelemetry()
        assertEquals(AutoVadPace.DELIBERATE, delibTel.speechPace)
        assertEquals(460, delibTel.effectiveHangoverMs)
        assertEquals(3_200, delibTel.effectiveSoftSplitMs)
        assertEquals(5_800, delibTel.effectiveHardSplitMs)

        val fastSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, autoVadProfile = AutoVadProfile.FAST, enableInterim = false),
            speechProbProvider = { 0.9f }
        )
        val fastTel = fastSeg.autoVadTelemetry()
        assertEquals(AutoVadPace.FAST, fastTel.speechPace)
        assertEquals(230, fastTel.effectiveHangoverMs)
        assertEquals(2_000, fastTel.effectiveSoftSplitMs)
        assertEquals(3_600, fastTel.effectiveHardSplitMs)
    }

    @Test
    fun semanticEndpointEvaluatorAndSegmenterGuards() {
        assertEquals(SemanticBoundaryState.DANGLING_CONTINUATION, SemanticEndpointEvaluator.classify("we are going to the"))
        assertEquals(SemanticBoundaryState.DANGLING_CONTINUATION, SemanticEndpointEvaluator.classify("這是一個非常重要的"))
        assertEquals(SemanticBoundaryState.DANGLING_CONTINUATION, SemanticEndpointEvaluator.classify("今日は東京の"))
        assertEquals(SemanticBoundaryState.DANGLING_CONTINUATION, SemanticEndpointEvaluator.classify("오늘 회의에서"))
        assertEquals(SemanticBoundaryState.COMPLETE_CLAUSE, SemanticEndpointEvaluator.classify("Welcome to the live stream."))
        assertEquals(SemanticBoundaryState.COMPLETE_CLAUSE, SemanticEndpointEvaluator.classify("今天非常感謝大家。"))
        assertEquals(SemanticBoundaryState.NEUTRAL, SemanticEndpointEvaluator.classify("I met Dr."))

        val frame = FloatArray(512) { 0.08f }

        // Complete clause commits faster (hangover ~224ms = 7 frames vs 320ms = 10 frames)
        var probComplete = 0.92f
        val completeSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, autoVadProfile = AutoVadProfile.NORMAL, enableInterim = false),
            speechProbProvider = { probComplete }
        )
        repeat(24) { completeSeg.processSamples(frame) }
        completeSeg.updateSemanticHint("Thank you for watching.")
        probComplete = 0.05f
        val earlyEvents = ArrayList<SegmenterEvent>()
        repeat(8) { earlyEvents.addAll(completeSeg.processSamples(frame)) }
        assertTrue(
            "Complete clause should commit within 8 silent frames (256ms)",
            earlyEvents.any { it is SegmenterEvent.FinalSegment && it.reason == "pause" }
        )

        // Dangling continuation defers pause beyond normal 10 frames (320ms)
        var probDangling = 0.92f
        val danglingSeg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, autoVadProfile = AutoVadProfile.NORMAL, enableInterim = false),
            speechProbProvider = { probDangling }
        )
        repeat(24) { danglingSeg.processSamples(frame) }
        danglingSeg.updateSemanticHint("we decided to go to")
        probDangling = 0.05f
        val deferredEvents = ArrayList<SegmenterEvent>()
        repeat(12) { deferredEvents.addAll(danglingSeg.processSamples(frame)) }
        assertTrue(
            "Dangling continuation must defer pause beyond 12 silent frames (384ms)",
            deferredEvents.none { it is SegmenterEvent.FinalSegment }
        )
    }

    @Test
    fun hardSplitOverlapCarryoverAndBoundaryStitcher() {
        val frame = FloatArray(512) { 0.08f }
        val seg = LiveSpeechSegmenter(
            config = VadConfig(autoVadEnabled = true, autoVadProfile = AutoVadProfile.NORMAL, enableInterim = false),
            speechProbProvider = { 0.92f }
        )
        val finals = ArrayList<SegmenterEvent.FinalSegment>()
        repeat(170) {
            seg.processSamples(frame).forEach { ev ->
                if (ev is SegmenterEvent.FinalSegment) finals.add(ev)
            }
        }
        val hardSplit = finals.firstOrNull { it.reason == "hard_split" }
        assertTrue("Expected hard_split final segment", hardSplit != null)
        assertTrue("Hard-split must carry ~288ms overlap flag", hardSplit!!.hasOverlapCarryover)

        assertEquals(
            "going to the market",
            BoundaryOverlapStitcher.deduplicateLeadingOverlap("Hello everyone we are", "we are going to the market")
        )
        assertEquals(
            "持續優化字幕速度",
            BoundaryOverlapStitcher.deduplicateLeadingOverlap("我們今天要來", "今天要來持續優化字幕速度")
        )
        assertEquals(
            "completely new sentence",
            BoundaryOverlapStitcher.deduplicateLeadingOverlap("First sentence here", "completely new sentence")
        )
    }

    @Test
    fun dualModelDefaultLowChurnAndTxtBomExport() {
        assertEquals(AsrExecutionMode.DUAL_MODEL, AsrExecutionMode.entries.first())
        assertEquals(AsrExecutionMode.DUAL_MODEL, AsrExecutionMode.fromId(null))
        val punctOnly = DualModelReconciler.reconcile(
            draftText = "Hello world",
            draftIsSpeech = true,
            cohereText = "Hello, world.",
            cohereAvgLogProb = -0.2f,
            cohereNoSpeechProb = 0.05f
        )
        assertFalse(punctOnly.shouldUpdateDisplay)
        assertFalse(punctOnly.shouldRetranslate)

        assertEquals("transcript.txt", SubtitleExporter.ensureExtension("transcript", SubtitleExportFormat.TXT))
        assertEquals("transcript.TXT", SubtitleExporter.ensureExtension("transcript.TXT", SubtitleExportFormat.TXT))
        assertEquals("captions.srt", SubtitleExporter.ensureExtension("captions", SubtitleExportFormat.SRT))

        val txtBytes = SubtitleExporter.encodeForFile("你好世界\n", SubtitleExportFormat.TXT)
        assertEquals(0xEF.toByte(), txtBytes[0])
        assertEquals(0xBB.toByte(), txtBytes[1])
        assertEquals(0xBF.toByte(), txtBytes[2])

        val txtTsBytes = SubtitleExporter.encodeForFile("[00:00.0] 你好\n", SubtitleExportFormat.TXT_TIMESTAMPS)
        assertEquals(0xEF.toByte(), txtTsBytes[0])
        assertEquals(0xBB.toByte(), txtTsBytes[1])
        assertEquals(0xBF.toByte(), txtTsBytes[2])

        val srtBytes = SubtitleExporter.encodeForFile("1\n00:00:00,000 --> 00:00:01,000\nHi\n", SubtitleExportFormat.SRT)
        assertFalse("SRT should not include UTF-8 BOM", srtBytes[0] == 0xEF.toByte() && srtBytes[1] == 0xBB.toByte())
    }
}
