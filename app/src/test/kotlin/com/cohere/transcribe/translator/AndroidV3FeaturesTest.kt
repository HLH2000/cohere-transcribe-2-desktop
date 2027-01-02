package com.cohere.transcribe.translator

import com.cohere.transcribe.translator.data.HistoryItem
import com.cohere.transcribe.translator.model.InputMode
import com.cohere.transcribe.translator.translate.BergamotLanguageRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidV3FeaturesTest {

    @Test
    fun curatedBergamotPairsCoverCoreDirections() {
        val pairs = BergamotLanguageRouter.CURATED_PAIRS
        assertEquals(28, pairs.size)
        val keys = pairs.map { it.key }.toSet()
        assertTrue("en->zh-Hant" in keys)
        assertTrue("zh-Hant->en" in keys)
        assertTrue("ja->en" in keys)
        assertTrue("en->ja" in keys)
        assertTrue("ko->en" in keys)
        assertTrue("en->ko" in keys)
    }

    @Test
    fun historyCategoryFilterRemovesOnlyTargetMode() {
        val items = listOf(
            HistoryItem(
                sourceLangCode = "en",
                targetLangCode = "zh-TW",
                transcriptText = "sys",
                translatedText = "系統",
                audioDurationSec = 1.0,
                inferenceTimeMs = 10L,
                rtf = 0.1,
                backendLabel = "MarianMT",
                inputModeId = InputMode.SYSTEM_AUDIO.id
            ),
            HistoryItem(
                sourceLangCode = "en",
                targetLangCode = "zh-TW",
                transcriptText = "mic",
                translatedText = "麥克風",
                audioDurationSec = 1.0,
                inferenceTimeMs = 10L,
                rtf = 0.1,
                backendLabel = "MarianMT",
                inputModeId = InputMode.MICROPHONE.id
            )
        )
        val afterClearMic = items.filterNot { it.inputModeId == InputMode.MICROPHONE.id }
        assertEquals(1, afterClearMic.size)
        assertEquals(InputMode.SYSTEM_AUDIO.id, afterClearMic.first().inputModeId)
    }

    @Test
    fun v31AutoVadAdaptsNoiseFloorAndPace() {
        var fakeProb = 0.25f
        val seg = com.cohere.transcribe.core.LiveSpeechSegmenter(
            config = com.cohere.transcribe.core.VadConfig(autoVadEnabled = true),
            speechProbProvider = { fakeProb }
        )
        val noisyFrame = FloatArray(512) { 0.04f }
        repeat(80) { seg.processSamples(noisyFrame) }
        val noisyTel = seg.autoVadTelemetry()
        assertTrue(noisyTel.enabled)
        assertTrue(noisyTel.effectiveStartThreshold > 0.45f)
        assertEquals(com.cohere.transcribe.core.AutoVadNoiseLevel.BGM_NOISY, noisyTel.noiseLevel)

        // Continuous speech without syllabic modulation or short inter-pause must NOT trigger FAST death spiral
        fakeProb = 0.9f
        val speechFrame = FloatArray(512) { 0.12f }
        repeat(280) { seg.processSamples(speechFrame) }
        val normalTel = seg.autoVadTelemetry()
        assertEquals(com.cohere.transcribe.core.AutoVadPace.NORMAL, normalTel.speechPace)
        assertEquals(320, normalTel.effectiveHangoverMs)

        // Explicit FAST profile tightens hangover to 230ms
        val fastSeg = com.cohere.transcribe.core.LiveSpeechSegmenter(
            config = com.cohere.transcribe.core.VadConfig(
                autoVadEnabled = true,
                autoVadProfile = com.cohere.transcribe.core.AutoVadProfile.FAST
            ),
            speechProbProvider = { fakeProb }
        )
        val fastTel = fastSeg.autoVadTelemetry()
        assertEquals(com.cohere.transcribe.core.AutoVadPace.FAST, fastTel.speechPace)
        assertEquals(230, fastTel.effectiveHangoverMs)

        // Verify dynamicInterimCooldownMs = -1 suppresses interims while keeping final splits
        var p = 0.92f
        val suppressSeg = com.cohere.transcribe.core.LiveSpeechSegmenter(
            config = com.cohere.transcribe.core.VadConfig(autoVadEnabled = true, enableInterim = true, interimIntervalMs = 300, minInterimMs = 300),
            speechProbProvider = { p }
        )
        suppressSeg.dynamicInterimCooldownMs = -1
        val emitted = mutableListOf<com.cohere.transcribe.core.SegmenterEvent>()
        repeat(60) { emitted.addAll(suppressSeg.processSamples(speechFrame)) }
        p = 0.02f
        repeat(20) { emitted.addAll(suppressSeg.processSamples(speechFrame)) }
        assertTrue(emitted.none { it is com.cohere.transcribe.core.SegmenterEvent.InterimSnapshot })
        assertTrue(emitted.any { it is com.cohere.transcribe.core.SegmenterEvent.FinalSegment })
    }

    @Test
    fun v35DefaultAsrModeGlossaryAndQwenPromptHint() {
        assertEquals(
            com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL,
            com.cohere.transcribe.core.AsrExecutionMode.fromId("unknown")
        )
        val entries = com.cohere.transcribe.core.GlossaryBiasing.parse("クライエント => クライアント -> 客戶端")
        assertEquals(1, entries.size)
        val aligned = com.cohere.transcribe.core.GlossaryBiasing.applyAsrAlignment("クライエントに接続", entries)
        assertEquals("クライアントに接続", aligned)
        val enforced = com.cohere.transcribe.core.GlossaryBiasing.applyPostTranslationGlossary(
            sourceText = aligned,
            translatedText = "連線至 クライアント",
            entries = entries
        )
        assertEquals("連線至 客戶端", enforced)

        val matched = com.cohere.transcribe.core.GlossaryBiasing.matchTranslationTerms(aligned, entries)
        val hint = com.cohere.transcribe.core.GlossaryBiasing.buildLlmTerminologyHint(matched)
        val prompt = com.cohere.transcribe.translator.translate.QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = aligned,
            sourceHint = com.cohere.transcribe.core.CohereLanguage.JA,
            targetLanguage = com.cohere.transcribe.translator.translate.TargetLanguage.ZH_TW,
            glossaryHint = hint
        )
        assertTrue(prompt.contains("クライアント -> 客戶端"))
    }

    @Test
    fun v38ChantLatinAndTargetLanguage() {
        assertEquals("la", com.cohere.transcribe.translator.translate.TargetLanguage.LA.code)
        val seg = com.cohere.transcribe.core.LiveSpeechSegmenter(
            config = com.cohere.transcribe.core.VadConfig(
                autoVadEnabled = false,
                autoVadProfile = com.cohere.transcribe.core.AutoVadProfile.CHANT
            ),
            speechProbProvider = { 0.1f }
        )
        val tel = seg.autoVadTelemetry()
        assertTrue(tel.enabled)
        assertEquals(850, tel.effectiveHangoverMs)
        assertEquals(0.42f, tel.effectiveStartThreshold, 1e-4f)

        val aligned = com.cohere.transcribe.core.LiturgicalChantAligner.align("Kyrie eleison", chantMode = true)
        assertTrue(aligned != null && aligned.zhTw == "上主，求祢垂憐")

        val latinPrompt = com.cohere.transcribe.translator.translate.QwenPromptHelper.buildNonThinkingTranslationPrompt(
            text = "Hello world",
            sourceHint = com.cohere.transcribe.core.CohereLanguage.EN,
            targetLanguage = com.cohere.transcribe.translator.translate.TargetLanguage.LA
        )
        assertTrue(latinPrompt.contains("Latin"))

        val preset = com.cohere.transcribe.core.GlossaryBiasing.parse(
            com.cohere.transcribe.core.GlossaryBiasing.PRESET_LITURGICAL_CHANT
        )
        assertTrue(preset.isNotEmpty())
    }
}
