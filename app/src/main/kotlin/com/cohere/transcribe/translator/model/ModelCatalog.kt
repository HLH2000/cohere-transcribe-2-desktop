package com.cohere.transcribe.translator.model

import android.content.Context
import com.cohere.transcribe.core.ModelPaths
import java.io.File

data class ModelFileSpec(
    val fileName: String,
    val url: String,
    val expectedSizeBytes: Long
)

enum class ExecutionProviderMode(
    val id: String,
    val displayNameZh: String,
    val descriptionZh: String
) {
    CPU(
        id = "cpu",
        displayNameZh = "CPU ARMv9 NEON/i8mm（推薦）",
        descriptionZh = "天璣 9200 1×X3+3×A715 最穩定、精準且低延遲"
    ),
    XNNPACK(
        id = "xnnpack",
        displayNameZh = "XNNPACK 加速",
        descriptionZh = "ARM SIMD 最佳化核心，不支援運算子自動回退 CPU"
    ),
    NNAPI(
        id = "nnapi",
        displayNameZh = "NNAPI（MediaTek APU）",
        descriptionZh = "嘗試呼叫天璣 APU/GPU；若模型運算子不兼容將自動回退 CPU"
    );

    companion object {
        fun fromId(id: String): ExecutionProviderMode {
            return entries.firstOrNull { it.id == id } ?: CPU
        }
    }
}

enum class CohereModelVariant(
    val id: String,
    val displayNameZh: String,
    val subtitleZh: String,
    val totalApproxBytes: Long,
    val recommendedMinRamGb: Double,
    val isBuiltInDownload: Boolean,
    val files: List<ModelFileSpec>
) {
    COHERE_2_NANO_INT8(
        id = "cohere_2_nano_int8",
        displayNameZh = "Cohere Transcribe 2.0 Nano (450M INT8)",
        subtitleZh = "推薦所有天璣 9200 裝置 • 14 語自動偵測 • 速度最快",
        totalApproxBytes = 954_702_000L,
        recommendedMinRamGb = 6.0,
        isBuiltInDownload = true,
        files = listOf(
            ModelFileSpec(
                fileName = "cohere-encoder.int8.onnx",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/cohere-encoder.int8.onnx",
                expectedSizeBytes = 754_558_826L
            ),
            ModelFileSpec(
                fileName = "cohere-decoder.int8.onnx",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/cohere-decoder.int8.onnx",
                expectedSizeBytes = 199_935_724L
            ),
            ModelFileSpec(
                fileName = "tokens.txt",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/tokens.txt",
                expectedSizeBytes = 207_432L
            )
        )
    ),
    COHERE_2_FULL_INT8(
        id = "cohere_2_full_int8",
        displayNameZh = "Cohere Transcribe 2.0 Full (2.1B INT8)",
        subtitleZh = "最高辨識精準度 • 建議 12GB / 16GB RAM 天璣 9200",
        totalApproxBytes = 2_911_793_697L,
        recommendedMinRamGb = 10.5,
        isBuiltInDownload = true,
        files = listOf(
            ModelFileSpec(
                fileName = "encoder.int8.onnx",
                url = "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/encoder.int8.onnx",
                expectedSizeBytes = 3_785_103L
            ),
            ModelFileSpec(
                fileName = "encoder.int8.weights",
                url = "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/encoder.int8.weights",
                expectedSizeBytes = 2_705_631_232L
            ),
            ModelFileSpec(
                fileName = "decoder.int8.onnx",
                url = "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/decoder.int8.onnx",
                expectedSizeBytes = 202_169_930L
            ),
            ModelFileSpec(
                fileName = "tokens.txt",
                url = "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/tokens.txt",
                expectedSizeBytes = 207_432L
            )
        )
    ),
    CUSTOM_LOCAL(
        id = "custom_local",
        displayNameZh = "自訂本地模型資料夾",
        subtitleZh = "透過系統檔案選擇器匯入已下載的 ONNX 模型",
        totalApproxBytes = 0L,
        recommendedMinRamGb = 4.0,
        isBuiltInDownload = false,
        files = emptyList()
    );

    fun directory(context: Context): File {
        val root = File(context.filesDir, "models/$id")
        if (!root.exists()) root.mkdirs()
        return root
    }

    fun isDownloaded(context: Context): Boolean {
        val dir = File(context.filesDir, "models/$id")
        if (!dir.isDirectory) return false
        if (!isBuiltInDownload) {
            return ModelPaths.resolveFromDirectory(dir) != null
        }
        return files.all { spec ->
            val f = File(dir, spec.fileName)
            f.isFile && f.length() >= (spec.expectedSizeBytes * 99L / 100L)
        } && ModelPaths.resolveFromDirectory(dir) != null
    }

    fun downloadedBytes(context: Context): Long {
        val dir = File(context.filesDir, "models/$id")
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    fun resolvePaths(context: Context): ModelPaths? {
        val dir = File(context.filesDir, "models/$id")
        return ModelPaths.resolveFromDirectory(dir)
    }

    companion object {
        fun fromId(id: String): CohereModelVariant {
            return entries.firstOrNull { it.id == id } ?: COHERE_2_NANO_INT8
        }
    }
}
