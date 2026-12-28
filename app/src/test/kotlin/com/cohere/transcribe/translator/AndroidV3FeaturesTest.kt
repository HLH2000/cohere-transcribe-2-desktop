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
}
