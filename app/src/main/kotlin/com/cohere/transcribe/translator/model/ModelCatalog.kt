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

enum class SenseVoiceModelPack(
    val id: String,
    val totalApproxBytes: Long,
    val files: List<ModelFileSpec>
) {
    SENSEVOICE_SMALL_INT8(
        id = "sensevoice-small-int8",
        totalApproxBytes = 239_572_000L,
        files = listOf(
            ModelFileSpec(
                fileName = "model.int8.onnx",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/model.int8.onnx",
                expectedSizeBytes = 239_256_000L
            ),
            ModelFileSpec(
                fileName = "tokens.txt",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/tokens.txt",
                expectedSizeBytes = 316_000L
            )
        )
    );

    fun directory(context: Context): File = File(context.filesDir, "models/$id").apply { mkdirs() }

    fun isDownloaded(context: Context): Boolean {
        val dir = File(context.filesDir, "models/$id")
        return com.cohere.transcribe.core.SenseVoiceModelPaths.resolveFromDirectory(dir) != null &&
            files.all { spec ->
                val f = File(dir, spec.fileName)
                f.isFile && f.length() >= (spec.expectedSizeBytes * 95L / 100L)
            }
    }

    fun resolvePaths(context: Context): com.cohere.transcribe.core.SenseVoiceModelPaths? =
        com.cohere.transcribe.core.SenseVoiceModelPaths.resolveFromDirectory(File(context.filesDir, "models/$id"))
}

fun ExecutionProviderMode.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    ExecutionProviderMode.CPU -> com.cohere.transcribe.core.pickText(
        lang,
        "CPU ARMv9 NEON/i8mm（推薦）",
        "CPU ARMv9 NEON/i8mm (Recommended)",
        "CPU ARMv9 NEON/i8mm（推奨）",
        "CPU ARMv9 NEON/i8mm (권장)",
        "CPU ARMv9 NEON/i8mm（推荐）"
    )
    ExecutionProviderMode.XNNPACK -> com.cohere.transcribe.core.pickText(
        lang,
        "XNNPACK 加速",
        "XNNPACK Accelerated",
        "XNNPACK 高速化",
        "XNNPACK 가속",
        "XNNPACK 加速"
    )
    ExecutionProviderMode.NNAPI -> com.cohere.transcribe.core.pickText(
        lang,
        "NNAPI（MediaTek APU）",
        "NNAPI (MediaTek APU)",
        "NNAPI（MediaTek APU）",
        "NNAPI (MediaTek APU)",
        "NNAPI（MediaTek APU）"
    )
}

fun ExecutionProviderMode.description(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    ExecutionProviderMode.CPU -> com.cohere.transcribe.core.pickText(
        lang,
        "最穩定、精準且低延遲",
        "Most stable, accurate, and lowest latency",
        "最も安定・高精度で低遅延",
        "가장 안정적이고 정확하며 저지연",
        "最稳定、精准且低延迟"
    )
    ExecutionProviderMode.XNNPACK -> com.cohere.transcribe.core.pickText(
        lang,
        "ARM SIMD 最佳化核心，不支援運算子自動回退 CPU",
        "ARM SIMD kernels; unsupported ops fall back to CPU",
        "ARM SIMD 最適化カーネル（非対応演算はCPUへ自動切替）",
        "ARM SIMD 최적화 커널(미지원 연산은 CPU로 전환)",
        "ARM SIMD 优化内核，不支持算子自动回退 CPU"
    )
    ExecutionProviderMode.NNAPI -> com.cohere.transcribe.core.pickText(
        lang,
        "嘗試呼叫 APU/GPU；若不兼容將自動回退 CPU",
        "Uses APU/GPU when supported; falls back to CPU",
        "APU/GPU を利用（非対応時はCPUへ自動切替）",
        "APU/GPU 호출 시도(미호환 시 CPU로 자동 전환)",
        "尝试调用 APU/GPU；若不兼容将自动回退 CPU"
    )
}

fun CohereModelVariant.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    CohereModelVariant.COHERE_2_NANO_INT8 -> "Cohere Transcribe 2.0 Nano (450M INT8)"
    CohereModelVariant.COHERE_2_FULL_INT8 -> "Cohere Transcribe 2.0 Full (2.1B INT8)"
    CohereModelVariant.CUSTOM_LOCAL -> com.cohere.transcribe.core.pickText(
        lang,
        "自訂本地模型資料夾",
        "Custom Local Model Folder",
        "カスタムローカルモデルフォルダ",
        "사용자 지정 로컬 모델 폴더",
        "自定义本地模型文件夹"
    )
}

fun CohereModelVariant.subtitle(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    CohereModelVariant.COHERE_2_NANO_INT8 -> com.cohere.transcribe.core.pickText(
        lang,
        "推薦大多數裝置 • 14 語自動偵測 • 速度最快",
        "Recommended • 14-language auto detect • Fastest",
        "おすすめ • 14言語自動検出 • 最速",
        "대부분의 기기 권장 • 14개 언어 자동 감지 • 최고 속도",
        "推荐大多数设备 • 14 语自动检测 • 速度最快"
    )
    CohereModelVariant.COHERE_2_FULL_INT8 -> com.cohere.transcribe.core.pickText(
        lang,
        "最高辨識精準度 • 建議 12GB+ RAM",
        "Highest accuracy • 12GB+ RAM recommended",
        "最高精度 • 12GB+ RAM 推奨",
        "최고 인식 정확도 • 12GB+ RAM 권장",
        "最高识别精准度 • 建议 12GB+ RAM"
    )
    CohereModelVariant.CUSTOM_LOCAL -> com.cohere.transcribe.core.pickText(
        lang,
        "透過系統檔案選擇器匯入已下載的 ONNX 模型",
        "Import an existing ONNX model folder via file picker",
        "ファイル選択からダウンロード済み ONNX モデルをインポート",
        "파일 선택기로 다운로드한 ONNX 모델 가져오기",
        "通过系统文件选择器导入已下载的 ONNX 模型"
    )
}
