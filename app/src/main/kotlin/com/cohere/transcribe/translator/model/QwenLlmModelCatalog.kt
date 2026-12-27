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

fun QwenLlmModelVariant.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M -> com.cohere.transcribe.core.pickText(
        lang,
        "Qwen3.5 0.8B (Q4_K_M 輕量精準)",
        "Qwen3.5 0.8B (Q4_K_M Compact)",
        "Qwen3.5 0.8B (Q4_K_M 軽量・高精度)",
        "Qwen3.5 0.8B (Q4_K_M 경량 고정밀)",
        "Qwen3.5 0.8B (Q4_K_M 轻量精准)"
    )
    QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M -> com.cohere.transcribe.core.pickText(
        lang,
        "Qwen3.5 2B (Q4_K_M 高精準旗艦)",
        "Qwen3.5 2B (Q4_K_M Flagship Accuracy)",
        "Qwen3.5 2B (Q4_K_M 最高精度)",
        "Qwen3.5 2B (Q4_K_M 고정밀 플래그십)",
        "Qwen3.5 2B (Q4_K_M 高精准旗舰)"
    )
    QwenLlmModelVariant.CUSTOM_GGUF -> com.cohere.transcribe.core.pickText(
        lang,
        "自訂本地 GGUF 模型檔案",
        "Custom Local GGUF File",
        "カスタムローカル GGUF",
        "사용자 지정 로컬 GGUF 파일",
        "自定义本地 GGUF 模型文件"
    )
}

fun QwenLlmModelVariant.shortBadge(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M -> "Qwen3.5 0.8B"
    QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M -> "Qwen3.5 2B"
    QwenLlmModelVariant.CUSTOM_GGUF -> com.cohere.transcribe.core.pickText(lang, "自訂 GGUF", "Custom GGUF", "カスタム GGUF", "커스텀 GGUF", "自定义 GGUF")
}

fun QwenLlmModelVariant.subtitle(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    QwenLlmModelVariant.QWEN_3_5_0_8B_Q4_K_M -> com.cohere.transcribe.core.pickText(
        lang,
        "語意準確、支援 15 語 • 508 MB • 較吃 CPU／電量（日常極速請用 MarianMT）",
        "High accuracy, 15 languages • 508 MB • Heavy CPU/battery (use MarianMT for daily speed)",
        "高精度・15言語対応 • 508 MB • CPU/電池消費大（日常は MarianMT 推奨）",
        "정확한 의미 번역, 15개 언어 • 508 MB • CPU/배터리 소모 큼",
        "语义准确、支持 15 语 • 508 MB • 较吃 CPU／电量（日常极速请用 MarianMT）"
    )
    QwenLlmModelVariant.QWEN_3_5_2B_Q4_K_M -> com.cohere.transcribe.core.pickText(
        lang,
        "翻譯最自然準確，但非常吃運算資源與記憶體 • 1.19 GB（建議 8–12GB RAM）",
        "Most natural accuracy, very compute & RAM intensive • 1.19 GB (8–12GB RAM)",
        "最も自然で高精度・高負荷 • 1.19 GB（8–12GB RAM 推奨）",
        "가장 자연스러운 정확도, 매우 높은 연산/메모리 사용 • 1.19 GB",
        "翻译最自然准确，但非常吃算力与内存 • 1.19 GB（建议 8–12GB RAM）"
    )
    QwenLlmModelVariant.CUSTOM_GGUF -> com.cohere.transcribe.core.pickText(
        lang,
        "匯入自行準備的 .gguf 模型（自動偵測 Qwen / ChatML 範本）",
        "Import your own .gguf model (auto-detects Qwen / ChatML template)",
        "独自の .gguf モデルをインポート（Qwen / ChatML 自動判定）",
        "직접 준비한 .gguf 모델 가져오기 (Qwen / ChatML 자동 감지)",
        "导入自行准备的 .gguf 模型（自动检测 Qwen / ChatML 模板）"
    )
}
