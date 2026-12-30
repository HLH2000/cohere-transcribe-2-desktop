package com.cohere.transcribe.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File

class V35CoreTest {
    private val expDir = File(
        "/home/antigravity/.gemini/jetski/brain/v1/default/jetski_remote_agents_3p_devbox/9ac5204f-13a1-472c-a3fa-ce35a0d29ecd/scratch/v34_exp"
    )

    @Test
    fun asrExecutionModeDefaultsToDualPreviewCohereFinal() {
        assertEquals(AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL, AsrExecutionMode.fromId(null))
        assertEquals(AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL, AsrExecutionMode.fromId("unknown"))
        assertEquals(AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL, AsrExecutionMode.fromId("dual_preview_cohere_final"))
        assertEquals(AsrExecutionMode.DUAL_MODEL, AsrExecutionMode.fromId("dual_model"))
        assertEquals(AsrExecutionMode.FAST_STREAMING, AsrExecutionMode.fromId("fast_streaming"))
        assertEquals(AsrExecutionMode.COHERE_ONLY, AsrExecutionMode.fromId("cohere_only"))
    }

    @Test
    fun localAgreementStabilizerEnforcesMonotonicStablePrefix() {
        val st = LocalAgreementStabilizer()
        val s1 = st.observe("Hello world this is")
        assertEquals("", s1.stablePrefix)
        val s2 = st.observe("Hello world this should work")
        assertEquals("Hello world this", s2.stablePrefix)
        assertTrue(s2.displayText.startsWith("Hello world this"))

        // Jitter / shorter revision must never backtrack committed prefix
        val s3 = st.observe("Hello wor")
        assertEquals("Hello world this", s3.stablePrefix)
        assertTrue("displayText must preserve monotonic prefix, got: ${s3.displayText}", s3.displayText.startsWith("Hello world this"))
        assertEquals("", s3.tentativeSuffix)

        // Revised word inside prefix must still keep stablePrefix at front
        val s4 = st.observe("Hi everyone this should work better now")
        assertEquals("Hello world this", s4.stablePrefix)
        assertTrue("displayText must preserve monotonic prefix, got: ${s4.displayText}", s4.displayText.startsWith("Hello world this"))
    }

    @Test
    fun dualModelReconcilerProtectsChineseAgainstCohereBgmLoopsAndAllowsJaPrecision() {
        // BGM Chinese segment where Cohere outputs Latin "te te" loop
        val protectedZh = DualModelReconciler.reconcile(
            draftText = "今天我们继续测试实时字幕翻译",
            draftIsSpeech = true,
            cohereText = "te te te text te te",
            cohereAvgLogProb = -0.55f,
            cohereNoSpeechProb = 0.05f,
            draftAvgLogProb = -0.18f,
            draftDetectedLang = "zh",
            configuredSource = CohereLanguage.AUTO
        )
        assertEquals("今天我们继续测试实时字幕翻译", protectedZh.finalText)
        assertFalse(protectedZh.shouldUpdateDisplay)
        assertFalse(protectedZh.shouldRetranslate)
        assertEquals("SenseVoice 中文優先", protectedZh.sourceBadge)

        // Length explosion protection on ZH
        val explodedZh = DualModelReconciler.reconcile(
            draftText = "早上九点开饭",
            draftIsSpeech = true,
            cohereText = "早上九点开饭然后然后然后然后然后然后然后然后然后然后然后然后然后然后",
            cohereAvgLogProb = -0.35f,
            cohereNoSpeechProb = 0.02f,
            draftAvgLogProb = -0.20f,
            draftDetectedLang = "zh",
            configuredSource = CohereLanguage.ZH
        )
        assertEquals("早上九点开饭", explodedZh.finalText)
        assertFalse(explodedZh.shouldUpdateDisplay)

        // Japanese segment still prefers Cohere precision (2.00% vs 9.89%)
        val jaOutcome = DualModelReconciler.reconcile(
            draftText = "クライエントとGoogle Meetで接続",
            draftIsSpeech = true,
            cohereText = "クライアントとGoogle Meetで接続",
            cohereAvgLogProb = -0.18f,
            cohereNoSpeechProb = 0.01f,
            draftAvgLogProb = -0.25f,
            draftDetectedLang = "ja",
            configuredSource = CohereLanguage.AUTO
        )
        assertEquals("クライアントとGoogle Meetで接続", jaOutcome.finalText)
        assertTrue(jaOutcome.shouldUpdateDisplay)
        assertTrue(jaOutcome.shouldRetranslate)
        assertEquals("Cohere 精修", jaOutcome.sourceBadge)

        // shouldPreferSenseVoiceFinal decision check
        val strongZh = SenseVoiceResult("今天天气不错", "zh", "", "<|Speech|>", true, 2.0, 5, 100, 0.05, avgLogProb = -0.15f)
        val weakZh = strongZh.copy(avgLogProb = -0.95f)
        val jaRes = strongZh.copy(text = "おはようございます", detectedLanguageCode = "ja")
        assertTrue(DualModelReconciler.shouldPreferSenseVoiceFinal(strongZh, CohereLanguage.AUTO, CohereLanguage.AUTO))
        assertFalse(DualModelReconciler.shouldPreferSenseVoiceFinal(weakZh, CohereLanguage.AUTO, CohereLanguage.AUTO))
        assertFalse(DualModelReconciler.shouldPreferSenseVoiceFinal(jaRes, CohereLanguage.AUTO, CohereLanguage.AUTO))
    }

    @Test
    fun glossaryBiasingParsesAlignsAndBuildsOfficialHyMt3Prompt() {
        val raw = """
            # comment line
            // another comment
            三菱酸线肝|三磷酸线肝 => 三磷酸腺苷 -> ATP
            wifi｜wi-fi ＝> Wi-Fi
            クライアント → 客戶端
            腎小球囊
            宝鐘マリン = 寶鐘瑪琳
        """.trimIndent()
        val entries = GlossaryBiasing.parse(raw)
        assertEquals(5, entries.size)
        val hash1 = GlossaryBiasing.glossaryHash(entries)
        assertTrue(hash1.isNotEmpty())
        assertNotEquals(hash1, GlossaryBiasing.glossaryHash(entries.drop(1)))
        assertEquals("", GlossaryBiasing.glossaryHash(emptyList()))

        // Exact alias + fuzzy CJK katakana + Latin casing
        val aligned = GlossaryBiasing.applyAsrAlignment(
            "今日はクライエントとwifiで三菱酸线肝の話をして腎小熊囊を確認する",
            entries
        )
        assertTrue("Expected クライアント, got: $aligned", aligned.contains("クライアント"))
        assertTrue("Expected Wi-Fi, got: $aligned", aligned.contains("Wi-Fi"))
        assertTrue("Expected 三磷酸腺苷, got: $aligned", aligned.contains("三磷酸腺苷"))
        assertTrue("Expected 腎小球囊, got: $aligned", aligned.contains("腎小球囊"))

        // Matched terms only include terms present in source text
        val matched = GlossaryBiasing.matchTranslationTerms("クライアントと三磷酸腺苷", entries)
        assertEquals(listOf("三磷酸腺苷" to "ATP", "クライアント" to "客戶端"), matched)

        // Official Hy-MT3 Terminology Intervention template (ZH_TW)
        val hyZhTw = GlossaryBiasing.buildHyMt3TerminologyPrompt(
            text = "クライアントと三磷酸腺苷",
            targetLangCode = "zh-TW",
            englishTargetName = "Chinese",
            matchedTerms = matched
        )
        assertTrue(
            hyZhTw.startsWith("参考下面的翻译：\n三磷酸腺苷 翻译成 ATP\nクライアント 翻译成 客戶端\n将以下文本翻译为繁体中文")
        )
        assertTrue(hyZhTw.endsWith("\n\nクライアントと三磷酸腺苷"))

        // Official Hy-MT3 Terminology Intervention template (EN)
        val hyEn = GlossaryBiasing.buildHyMt3TerminologyPrompt(
            text = "クライアント",
            targetLangCode = "en",
            englishTargetName = "English",
            matchedTerms = listOf("クライアント" to "client")
        )
        assertTrue(
            hyEn.startsWith("Reference the following translations:\nクライアント translates to client\n\nTranslate the following text into English.")
        )

        // Unmatched falls back to default Hy-MT3 template
        val hyDefault = GlossaryBiasing.buildHyMt3TerminologyPrompt(
            text = "Hello",
            targetLangCode = "zh-TW",
            englishTargetName = "Chinese",
            matchedTerms = emptyList()
        )
        assertFalse(hyDefault.contains("参考下面的翻译"))
        assertTrue(hyDefault.contains("将以下文本翻译为繁体中文"))

        // LLM hint & post-translation enforcement
        val hint = GlossaryBiasing.buildLlmTerminologyHint(matched)
        assertTrue(hint.contains("三磷酸腺苷 -> ATP"))
        assertTrue(hint.contains("クライアント -> 客戶端"))

        val post = GlossaryBiasing.applyPostTranslationGlossary(
            sourceText = "クライアントと三磷酸腺苷",
            translatedText = "與 クライアント 和 三磷酸腺苷 有關",
            entries = entries
        )
        assertEquals("與 客戶端 和 ATP 有關", post)
    }

    @Test
    fun clauseTranslatorKeySeparatesByGlossaryHash() {
        val ct = IncrementalClauseTranslator()
        val k0 = ct.makeClauseKey("en", "zh-TW", "ct2", "Hello world.", "")
        val k1 = ct.makeClauseKey("en", "zh-TW", "ct2", "Hello world.", "abcd1234")
        assertNotEquals(k0, k1)
        ct.putClause(k0, "哈囉世界。")
        ct.putClause(k1, "你好世界。")
        assertEquals("哈囉世界。", ct.getClause(k0))
        assertEquals("你好世界。", ct.getClause(k1))
    }

    @Test
    fun realSenseVoiceComputesNonDefaultLogProbAndMargin() {
        val paths = SenseVoiceModelPaths.resolveFromDirectory(File(expDir, "sensevoice"))
        Assume.assumeTrue("Local SenseVoice model not present in scratch dir", paths != null && paths.existsAll())

        SenseVoiceEngine(paths!!, numThreads = 4).use { engine ->
            val zh = engine.transcribe(WavBenchmarkReader.readBundledPreset("zh").samples, CohereLanguage.AUTO)
            println("V35 SenseVoice [zh] avgLogProb=${zh.avgLogProb}, avgMargin=${zh.avgMargin}, text=${zh.text}")
            assertTrue("Expected finite avgLogProb in (-3, 0], got ${zh.avgLogProb}", zh.avgLogProb.isFinite() && zh.avgLogProb > -3.0f && zh.avgLogProb <= 0.0f)
            assertTrue("Expected avgMargin > 0, got ${zh.avgMargin}", zh.avgMargin > 0.0f)
            assertNotEquals(-0.25f, zh.avgLogProb, 1e-6f)
        }
    }
}
