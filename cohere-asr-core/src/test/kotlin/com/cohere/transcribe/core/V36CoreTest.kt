package com.cohere.transcribe.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class V36CoreTest {

    @Test
    fun subtitleExporterSupportsAllSevenFormatsAndThreeTrackModes() {
        val segments = listOf(
            TimedTranscriptSegment(
                index = 1,
                startMs = 0L,
                endMs = 2_300L,
                originalText = "Hello world",
                translatedText = "你好世界"
            ),
            TimedTranscriptSegment(
                index = 2,
                startMs = 2_600L,
                endMs = 5_100L,
                originalText = "Testing {ass}\nline",
                translatedText = "測試字幕"
            )
        )

        for (format in SubtitleExportFormat.entries) {
            for (track in SubtitleTrackMode.entries) {
                val out = SubtitleExporter.export(segments, format, track, title = "Demo")
                assertTrue("Empty output for $format / $track", out.isNotBlank())
                when (track) {
                    SubtitleTrackMode.TRANSLATED_ONLY -> {
                        assertTrue("Missing translation for $format", out.contains("你好世界"))
                        assertFalse("Unexpected original text in TRANSLATED_ONLY for $format", out.contains("Hello world"))
                    }
                    SubtitleTrackMode.ORIGINAL_ONLY -> {
                        assertTrue("Missing original for $format", out.contains("Hello world"))
                        assertFalse("Unexpected translation in ORIGINAL_ONLY for $format", out.contains("你好世界"))
                    }
                    SubtitleTrackMode.BILINGUAL -> {
                        assertTrue("Missing original in BILINGUAL for $format", out.contains("Hello world"))
                        assertTrue("Missing translation in BILINGUAL for $format", out.contains("你好世界"))
                    }
                }
            }
        }

        val srt = SubtitleExporter.export(segments, SubtitleExportFormat.SRT, SubtitleTrackMode.BILINGUAL)
        assertTrue(srt.contains("00:00:00,000 --> 00:00:02,300"))
        assertTrue(srt.contains("你好世界\nHello world"))

        val vtt = SubtitleExporter.export(segments, SubtitleExportFormat.VTT, SubtitleTrackMode.BILINGUAL)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:00.000 --> 00:00:02.300"))

        val ass = SubtitleExporter.export(segments, SubtitleExportFormat.ASS, SubtitleTrackMode.BILINGUAL, title = "Demo")
        assertTrue(ass.contains("[Script Info]"))
        assertTrue(ass.contains("Dialogue:"))
        assertTrue(ass.contains("(ass)\\Nline"))

        val txtTs = SubtitleExporter.export(segments, SubtitleExportFormat.TXT_TIMESTAMPS, SubtitleTrackMode.BILINGUAL)
        assertTrue(txtTs.contains("[00:00.0 - 00:02.3]"))

        val lrc = SubtitleExporter.export(segments, SubtitleExportFormat.LRC, SubtitleTrackMode.BILINGUAL)
        assertTrue(lrc.contains("[00:00.00]"))

        val json = SubtitleExporter.export(segments, SubtitleExportFormat.JSON, SubtitleTrackMode.BILINGUAL)
        assertTrue(json.contains("\"segments\""))
    }

    @Test
    fun sliceAudioByVadHandlesMultiBurstAndMaxSegmentCap() {
        val sr = 16_000
        val multiBurst = FloatArray(sr * 6)
        for (i in (sr / 2) until (sr * 2)) {
            multiBurst[i] = (0.25 * sin(2.0 * PI * 220.0 * i / sr)).toFloat()
        }
        for (i in (sr * 3) until (sr * 5)) {
            multiBurst[i] = (0.25 * sin(2.0 * PI * 260.0 * i / sr)).toFloat()
        }
        var frameIdx = 0
        val slices = SubtitleExporter.sliceAudioByVad(
            samples = multiBurst,
            sampleRate = sr,
            speechProbProvider = {
                val t = frameIdx * 0.032f
                frameIdx++
                if ((t >= 0.5f && t < 2.0f) || (t >= 3.0f && t < 5.0f)) 0.90f else 0.05f
            },
            maxSegmentMs = 4_000L,
            minSegmentMs = 500L,
            pauseHangoverMs = 320L
        )
        assertTrue("Expected at least 2 slices, got ${slices.size}", slices.size >= 2)
        for (i in slices.indices) {
            assertTrue(slices[i].startMs < slices[i].endMs)
            assertTrue(slices[i].endMs - slices[i].startMs <= 4_200L)
            if (i > 0) {
                assertTrue(slices[i].startMs >= slices[i - 1].endMs)
            }
        }

        // Long continuous speech must split within maxSegmentMs
        val continuous = FloatArray(sr * 12) { i ->
            (0.30 * sin(2.0 * PI * 200.0 * i / sr)).toFloat()
        }
        val capped = SubtitleExporter.sliceAudioByVad(
            samples = continuous,
            sampleRate = sr,
            speechProbProvider = { 0.92f },
            maxSegmentMs = 3_500L,
            minSegmentMs = 600L,
            pauseHangoverMs = 350L
        )
        assertTrue("Expected continuous audio to split into >= 3 slices, got ${capped.size}", capped.size >= 3)
        for (s in capped) {
            assertTrue("Slice exceeded cap: ${s.endMs - s.startMs}ms", s.endMs - s.startMs <= 3_700L)
        }
    }

    @Test
    fun appThemeModeFromIdAndCycle() {
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.fromId("light"))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromId("SYSTEM"))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromId("invalid"))
        assertEquals(AppThemeMode.LIGHT, AppThemeMode.DARK.next())
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.LIGHT.next())
        assertEquals(AppThemeMode.DARK, AppThemeMode.SYSTEM.next())
    }

    @Test
    fun autoVadV36SilenceStabilityFastLaneInterimAndBroadcastSplit() {
        val sr = 16_000
        // 1. Zero false alarms on pure silence
        val silentSeg = LiveSpeechSegmenter(
            config = VadConfig(enableInterim = true, enableStrictVadFilter = false, autoVadEnabled = true)
        ) { 0.02f }
        silentSeg.dynamicInterimCooldownMs = 400
        val silenceFrame = FloatArray(512)
        val silentEvents = ArrayList<SegmenterEvent>()
        repeat(45) { silentEvents.addAll(silentSeg.processSamples(silenceFrame)) }
        assertTrue("Expected zero events on silence", silentEvents.isEmpty())

        // 2. Low-level white noise should not trigger false segments
        var seed = 42L
        val noiseSeg = LiveSpeechSegmenter(
            config = VadConfig(enableInterim = true, enableStrictVadFilter = true, autoVadEnabled = true)
        ) { 0.12f }
        val noiseEvents = ArrayList<SegmenterEvent>()
        repeat(50) {
            val frame = FloatArray(512) {
                seed = seed * 6364136223846793005L + 1442695040888963407L
                val v = ((seed ushr 33).toInt() / Int.MAX_VALUE.toFloat())
                v * 0.03f
            }
            noiseEvents.addAll(noiseSeg.processSamples(frame))
        }
        assertTrue("Expected zero events on low-level noise", noiseEvents.isEmpty())

        // 3. Fast-lane 400ms interim + broadcast-loudness micro-dip soft-split / normalized RMS valley hard-split
        // Use a multi-harmonic formant-like waveform (not a single-bin sine chime rejected by tonalPeakRatio guard).
        var step = 0
        val loudSeg = LiveSpeechSegmenter(
            config = VadConfig(
                startThreshold = 0.44f,
                endThreshold = 0.28f,
                minSpeechStartFrames = 2,
                hangoverSilenceMs = 280,
                minSpeechMs = 260,
                softSplitMs = 2_000,
                hardSplitMs = 3_600,
                preRollMs = 160,
                interimIntervalMs = 800,
                minInterimMs = 400,
                enableInterim = true,
                enableStrictVadFilter = false,
                autoVadEnabled = true
            )
        ) {
            step++
            if (step in 70..73) 0.22f else 0.85f
        }
        loudSeg.dynamicInterimCooldownMs = 400
        val loudEvents = ArrayList<SegmenterEvent>()
        for (f in 1..150) {
            val amp = if (f in 70..73) 0.08f else 0.22f
            val env = (0.6 + 0.4 * sin(2.0 * PI * 4.5 * f * 0.032))
            val frame = FloatArray(512) { i ->
                val t = (f * 512 + i).toDouble() / sr
                val wave = 0.35 * sin(2.0 * PI * 180.0 * t) +
                    0.30 * sin(2.0 * PI * 420.0 * t) +
                    0.22 * sin(2.0 * PI * 760.0 * t) +
                    0.18 * sin(2.0 * PI * 1250.0 * t) +
                    0.14 * sin(2.0 * PI * 1850.0 * t) +
                    0.10 * sin(2.0 * PI * 2400.0 * t)
                (amp * env * wave).toFloat()
            }
            loudEvents.addAll(loudSeg.processSamples(frame))
        }
        assertTrue(
            "Expected fast-lane interim snapshot",
            loudEvents.any { it is SegmenterEvent.InterimSnapshot }
        )
        assertTrue(
            "Expected final segment split on broadcast-loudness micro-dip/hard-split",
            loudEvents.any { it is SegmenterEvent.FinalSegment }
        )

        // 4. Speaker-cut onset guard (abrupt 1-frame spike should not falsely open speech)
        var spikeStep = 0
        val spikeSeg = LiveSpeechSegmenter(
            config = VadConfig(minSpeechStartFrames = 2, enableInterim = false, enableStrictVadFilter = false, autoVadEnabled = true)
        ) {
            spikeStep++
            if (spikeStep == 10) 0.95f else 0.05f
        }
        val spikeEvents = ArrayList<SegmenterEvent>()
        repeat(30) { idx ->
            val amp = if (idx == 9) 0.40f else 0.01f
            val frame = FloatArray(512) { i -> (amp * sin(2.0 * PI * 300.0 * i / sr)).toFloat() }
            spikeEvents.addAll(spikeSeg.processSamples(frame))
        }
        assertTrue("Single-frame speaker-cut spike must not emit final segment", spikeEvents.isEmpty())
    }
}
