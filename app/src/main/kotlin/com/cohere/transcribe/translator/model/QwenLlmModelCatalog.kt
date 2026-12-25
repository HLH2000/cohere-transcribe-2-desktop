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
    QWEN_3_5_0_8B_Q4_K_M(
        id = "qwen3_5_0_8b_q4km",
        displayNameZh = "Qwen3.5 0.8B (Q4_K_M 輕量精準)",
        shortBadgeZh = "Qwen3.5 0.8B",
        subtitleZh = "語意準確、支援 15 語 • 508 MB • 較吃 CPU／電量（建議 6GB+ RAM；日常極速請用 MarianMT）",
        fileName = "Qwen3.5-0.8B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
        expectedSizeBytes = 532_517_120L,
        recommendedMinRamGb = 6.0,
        isBuiltInDownload = true,
        promptFamily = LlmPromptFamily.QWEN_NON_THINKING
    ),
    QWEN_3_5_2B_Q4_K_M(
        id = "qwen3_5_2b_q4km",
        displayNameZh = "Qwen3.5 2B (Q4_K_M 高精準旗艦)",
        shortBadgeZh = "Qwen3.5 2B",
        subtitleZh = "翻譯最自然準確，但非常吃運算資源與記憶體 • 1.19 GB（建議 8–12GB RAM 與旗艦 SoC）",
        fileName = "Qwen3.5-2B-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf",
        expectedSizeBytes = 1_280_835_840L,
        recommendedMinRamGb = 8.0,
        isBuiltInDownload = true,
        promptFamily = LlmPromptFamily.QWEN_NON_THINKING
    ),
    CUSTOM_GGUF(
        id = "custom_qwen_gguf",
        displayNameZh = "自訂本地 GGUF 模型檔案",
        shortBadgeZh = "自訂 GGUF",
        subtitleZh = "匯入自行準備的 .gguf 模型（自動偵測 Qwen / ChatML 範本；LLM 普遍較吃運算資源）",
        fileName = "custom.gguf",
        downloadUrl = "",
        expectedSizeBytes = 0L,
        recommendedMinRamGb = 6.0,
        isBuiltInDownload = false,
        promptFamily = LlmPromptFamily.QWEN_NON_THINKING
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
