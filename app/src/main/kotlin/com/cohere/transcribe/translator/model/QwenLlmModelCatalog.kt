package com.cohere.transcribe.translator.model

import android.content.Context
import java.io.File
import java.io.FileInputStream

enum class LlmPromptFamily {
    QWEN_NON_THINKING,
    CHATML_PLAIN,
    GEMMA_TURN
}

enum class QwenLlmModelVariant(
    val id: String,
    val displayNameZh: String,
    val shortBadgeZh: String,
    val subtitleZh: String,
    val fileName: String,
    val downloadUrl: String,
    val expectedSizeBytes: Long,
    val recommendedMinRamGb: Double,
    val isBuiltInDownload: Boolean,
    val promptFamily: LlmPromptFamily = LlmPromptFamily.QWEN_NON_THINKING
) {
    LFM_2_5_350M_Q4_K_M(
        id = "lfm2_5_350m_q4km",
        displayNameZh = "LFM2.5 350M (Q4_K_M 超輕量)",
        shortBadgeZh = "LFM2.5 350M",
        subtitleZh = "混合卷積/注意力極速架構 • 僅 219 MB • 支援中/英/日/韓/歐/阿（4GB+ RAM）",
        fileName = "LFM2.5-350M-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/LiquidAI/LFM2.5-350M-GGUF/resolve/main/LFM2.5-350M-Q4_K_M.gguf",
        expectedSizeBytes = 229_312_224L,
        recommendedMinRamGb = 4.0,
        isBuiltInDownload = true,
        promptFamily = LlmPromptFamily.CHATML_PLAIN
    ),
    GEMMA_3_270M_IT_Q4_K_M(
        id = "gemma3_270m_it_qat_q4km",
        displayNameZh = "Gemma 3 270M IT (QAT Q4_K_M)",
        shortBadgeZh = "Gemma 3 270M",
        subtitleZh = "Google 最小指令微調模型 • 僅 241 MB • 極速省電；270M 原生翻譯較實驗性，適合短句或自訂微調（4GB+ RAM）",
        fileName = "gemma-3-270m-it-qat-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/gemma-3-270m-it-qat-GGUF/resolve/main/gemma-3-270m-it-qat-Q4_K_M.gguf",
        expectedSizeBytes = 253_115_488L,
        recommendedMinRamGb = 4.0,
        isBuiltInDownload = true,
        promptFamily = LlmPromptFamily.GEMMA_TURN
    ),
    QWEN_3_0_6B_Q4_K_M(
        id = "qwen3_0_6b_q4km",
        displayNameZh = "Qwen3 0.6B (Q4_K_M 輕量推薦)",
        shortBadgeZh = "Qwen3 0.6B",
        subtitleZh = "經典純注意力架構 • 378 MB • 中文穩定且比 Qwen3.5 省記憶體（4GB+ RAM）",
        fileName = "Qwen3-0.6B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf",
        expectedSizeBytes = 396_705_472L,
        recommendedMinRamGb = 4.0,
        isBuiltInDownload = true,
        promptFamily = LlmPromptFamily.QWEN_NON_THINKING
    ),
    QWEN_3_5_0_8B_Q4_K_M(
        id = "qwen3_5_0_8b_q4km",
        displayNameZh = "Qwen3.5 0.8B (Q4_K_M 極速推薦)",
        shortBadgeZh = "Qwen3.5 0.8B",
        subtitleZh = "極速低延遲 • 15 語離線 LLM 翻譯 • 適合即時字幕與所有 6GB+ 手機",
        fileName = "Qwen3.5-0.8B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
        expectedSizeBytes = 532_517_120L,
        recommendedMinRamGb = 6.0,
        isBuiltInDownload = true,
        promptFamily = LlmPromptFamily.QWEN_NON_THINKING
    ),
    QWEN_3_5_2B_Q4_K_M(
        id = "qwen3_5_2b_q4km",
        displayNameZh = "Qwen3.5 2B (Q4_K_M 均衡推薦)",
        shortBadgeZh = "Qwen3.5 2B",
        subtitleZh = "語意更自然 • 速度與品質最佳平衡 • 建議 8GB+ RAM（天璣 9200 推薦）",
        fileName = "Qwen3.5-2B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf",
        expectedSizeBytes = 1_280_835_840L,
        recommendedMinRamGb = 8.0,
        isBuiltInDownload = true,
        promptFamily = LlmPromptFamily.QWEN_NON_THINKING
    ),
    QWEN_3_5_4B_Q4_K_M(
        id = "qwen3_5_4b_q4km",
        displayNameZh = "Qwen3.5 4B (Q4_K_M 高品質)",
        shortBadgeZh = "Qwen3.5 4B",
        subtitleZh = "最高翻譯品質 • 建議 12–16GB RAM（請搭配 Cohere Nano 避免記憶體吃緊）",
        fileName = "Qwen3.5-4B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/main/Qwen3.5-4B-Q4_K_M.gguf",
        expectedSizeBytes = 2_740_937_888L,
        recommendedMinRamGb = 12.0,
        isBuiltInDownload = true,
        promptFamily = LlmPromptFamily.QWEN_NON_THINKING
    ),
    CUSTOM_GGUF(
        id = "custom_qwen_gguf",
        displayNameZh = "自訂本地 GGUF 模型檔案",
        shortBadgeZh = "自訂 GGUF",
        subtitleZh = "透過檔案選擇器匯入已下載的 .gguf 模型（自動偵測 Gemma / LFM / Qwen 範本）",
        fileName = "custom.gguf",
        downloadUrl = "",
        expectedSizeBytes = 0L,
        recommendedMinRamGb = 6.0,
        isBuiltInDownload = false,
        promptFamily = LlmPromptFamily.CHATML_PLAIN
    );

    fun directory(context: Context): File {
        val root = File(context.filesDir, "llm_models/$id")
        if (!root.exists()) root.mkdirs()
        return root
    }

    fun resolveModelFile(context: Context): File? {
        val dir = File(context.filesDir, "llm_models/$id")
        if (!dir.isDirectory) return null
        val target = File(dir, fileName)
        return target.takeIf { it.isFile }
    }

    fun isDownloaded(context: Context): Boolean {
        val f = resolveModelFile(context) ?: return false
        return if (!isBuiltInDownload) {
            f.length() >= MIN_CUSTOM_GGUF_BYTES && hasGgufMagic(f)
        } else {
            f.length() >= (expectedSizeBytes * 99L / 100L) && hasGgufMagic(f)
        }
    }

    fun downloadedBytes(context: Context): Long {
        val dir = File(context.filesDir, "llm_models/$id")
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    companion object {
        private const val MIN_CUSTOM_GGUF_BYTES = 10L * 1024L * 1024L
        private val GGUF_MAGIC = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())

        fun fromId(id: String): QwenLlmModelVariant {
            return entries.firstOrNull { it.id == id } ?: QWEN_3_5_0_8B_Q4_K_M
        }

        fun hasGgufMagicBytes(header: ByteArray, length: Int = header.size): Boolean {
            if (length < 4) return false
            return header[0] == GGUF_MAGIC[0] &&
                header[1] == GGUF_MAGIC[1] &&
                header[2] == GGUF_MAGIC[2] &&
                header[3] == GGUF_MAGIC[3]
        }

        fun hasGgufMagic(file: File): Boolean {
            if (!file.isFile || file.length() < 4L) return false
            return runCatching {
                FileInputStream(file).use { input ->
                    val buf = ByteArray(4)
                    val read = input.read(buf)
                    hasGgufMagicBytes(buf, read)
                }
            }.getOrDefault(false)
        }
    }
}
