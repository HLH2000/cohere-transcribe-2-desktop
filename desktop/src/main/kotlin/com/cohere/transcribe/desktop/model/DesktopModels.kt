package com.cohere.transcribe.desktop.model

import ai.onnxruntime.OrtProvider
import com.cohere.transcribe.core.ModelPaths
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import java.io.File

data class DesktopModelFileSpec(
    val fileName: String,
    val url: String,
    val expectedSizeBytes: Long
)

enum class DesktopExecutionProvider(
    val id: String,
    val displayNameZh: String,
    val descriptionZh: String
) {
    CPU(
        id = "cpu",
        displayNameZh = "CPU 多核心（推薦／最穩定）",
        descriptionZh = "支援 AVX2/NEON，Nano 與 Full 模型皆可直接穩定執行"
    ),
    COREML(
        id = "coreml",
        displayNameZh = "Apple CoreML（ANE / GPU 加速）",
        descriptionZh = "macOS Apple Silicon 專用；若運算子不兼容自動回退 CPU"
    ),
    DIRECTML(
        id = "directml",
        displayNameZh = "DirectML（Windows GPU 通用加速）",
        descriptionZh = "支援 NVIDIA / AMD / Intel 顯卡（需含 DirectML 的 ONNX Runtime）"
    ),
    CUDA(
        id = "cuda",
        displayNameZh = "NVIDIA CUDA（獨顯極速）",
        descriptionZh = "需搭配 onnxruntime_gpu 建置與 CUDA 驅動"
    );

    fun isAvailableOnCurrentHost(): Boolean {
        val providers = DesktopPlatform.availableOrtProviders
        return when (this) {
            CPU -> true
            COREML -> DesktopPlatform.currentOs == DesktopOs.MACOS && providers.contains(OrtProvider.CORE_ML)
            DIRECTML -> DesktopPlatform.currentOs == DesktopOs.WINDOWS &&
                providers.any { it.name.equals("DIRECTML", ignoreCase = true) || it.name.equals("DML", ignoreCase = true) }
            CUDA -> providers.contains(OrtProvider.CUDA)
        }
    }

    companion object {
        fun fromId(id: String): DesktopExecutionProvider {
            return entries.firstOrNull { it.id == id } ?: CPU
        }

        fun listForHost(): List<DesktopExecutionProvider> {
            return entries.filter { ep ->
                when (ep) {
                    CPU -> true
                    COREML -> DesktopPlatform.currentOs == DesktopOs.MACOS
                    DIRECTML -> DesktopPlatform.currentOs == DesktopOs.WINDOWS && ep.isAvailableOnCurrentHost()
                    CUDA -> ep.isAvailableOnCurrentHost()
                }
            }
        }
    }
}

enum class DesktopModelVariant(
    val id: String,
    val displayNameZh: String,
    val subtitleZh: String,
    val totalApproxBytes: Long,
    val isBuiltInDownload: Boolean,
    val files: List<DesktopModelFileSpec>
) {
    COHERE_2_NANO_INT8(
        id = "cohere_2_nano_int8",
        displayNameZh = "Cohere Transcribe 2.0 Nano (450M INT8)",
        subtitleZh = "極速低延遲 • 14 語自動偵測 • 適合即時字幕與一般筆電",
        totalApproxBytes = 954_702_000L,
        isBuiltInDownload = true,
        files = listOf(
            DesktopModelFileSpec(
                fileName = "cohere-encoder.int8.onnx",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/cohere-encoder.int8.onnx",
                expectedSizeBytes = 754_558_826L
            ),
            DesktopModelFileSpec(
                fileName = "cohere-decoder.int8.onnx",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/cohere-decoder.int8.onnx",
                expectedSizeBytes = 199_935_724L
            ),
            DesktopModelFileSpec(
                fileName = "tokens.txt",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano-int8/resolve/main/tokens.txt",
                expectedSizeBytes = 207_432L
            )
        )
    ),
    COHERE_2_FULL_INT8(
        id = "cohere_2_full_int8",
        displayNameZh = "Cohere Transcribe 2.0 Full (2.1B INT8)",
        subtitleZh = "最高辨識精準度 • 桌面記憶體充裕推薦（約 2.9 GB）",
        totalApproxBytes = 2_911_793_697L,
        isBuiltInDownload = true,
        files = listOf(
            DesktopModelFileSpec(
                fileName = "encoder.int8.onnx",
                url = "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/encoder.int8.onnx",
                expectedSizeBytes = 3_785_103L
            ),
            DesktopModelFileSpec(
                fileName = "encoder.int8.weights",
                url = "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/encoder.int8.weights",
                expectedSizeBytes = 2_705_631_232L
            ),
            DesktopModelFileSpec(
                fileName = "decoder.int8.onnx",
                url = "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/decoder.int8.onnx",
                expectedSizeBytes = 202_169_930L
            ),
            DesktopModelFileSpec(
                fileName = "tokens.txt",
                url = "https://huggingface.co/hpal007/cohere-transcribe-2.0-onnx-int8/resolve/main/tokens.txt",
                expectedSizeBytes = 207_432L
            )
        )
    ),
    CUSTOM_LOCAL(
        id = "custom_local",
        displayNameZh = "自訂本地模型資料夾",
        subtitleZh = "匯入已下載的 Cohere Transcribe 2.0 ONNX 模型目錄",
        totalApproxBytes = 0L,
        isBuiltInDownload = false,
        files = emptyList()
    );

    fun directory(rootDir: File = DesktopPlatform.modelsRootDir()): File {
        return File(rootDir, id).apply { mkdirs() }
    }

    fun isDownloaded(rootDir: File = DesktopPlatform.modelsRootDir(), customDirOverride: String = ""): Boolean {
        val dir = resolveDir(rootDir, customDirOverride) ?: return false
        if (!dir.isDirectory) return false
        if (!isBuiltInDownload) {
            return ModelPaths.resolveFromDirectory(dir) != null
        }
        return files.all { spec ->
            val f = File(dir, spec.fileName)
            f.isFile && f.length() >= (spec.expectedSizeBytes * 99L / 100L)
        } && ModelPaths.resolveFromDirectory(dir) != null
    }

    fun downloadedBytes(rootDir: File = DesktopPlatform.modelsRootDir(), customDirOverride: String = ""): Long {
        val dir = resolveDir(rootDir, customDirOverride) ?: return 0L
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    fun resolvePaths(rootDir: File = DesktopPlatform.modelsRootDir(), customDirOverride: String = ""): ModelPaths? {
        val dir = resolveDir(rootDir, customDirOverride) ?: return null
        return ModelPaths.resolveFromDirectory(dir)
    }

    private fun resolveDir(rootDir: File, customDirOverride: String): File? {
        return if (!isBuiltInDownload && customDirOverride.isNotBlank()) {
            File(customDirOverride)
        } else {
            File(rootDir, id)
        }
    }

    companion object {
        fun fromId(id: String): DesktopModelVariant {
            return entries.firstOrNull { it.id == id } ?: COHERE_2_NANO_INT8
        }
    }
}

fun DesktopExecutionProvider.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopExecutionProvider.CPU -> com.cohere.transcribe.core.pickText(lang, "CPU 多核心（推薦／最穩定）", "CPU Multi-core (Recommended)", "CPU マルチコア（推奨・安定）", "CPU 멀티코어 (권장/안정)", "CPU 多核心（推荐／最稳定）")
    DesktopExecutionProvider.COREML -> com.cohere.transcribe.core.pickText(lang, "Apple CoreML（ANE / GPU 加速）", "Apple CoreML (ANE / GPU)", "Apple CoreML（ANE / GPU 加速）", "Apple CoreML (ANE / GPU 가속)", "Apple CoreML（ANE / GPU 加速）")
    DesktopExecutionProvider.DIRECTML -> com.cohere.transcribe.core.pickText(lang, "DirectML（Windows GPU 通用加速）", "DirectML (Windows GPU)", "DirectML（Windows GPU 加速）", "DirectML (Windows GPU 가속)", "DirectML（Windows GPU 通用加速）")
    DesktopExecutionProvider.CUDA -> com.cohere.transcribe.core.pickText(lang, "NVIDIA CUDA（獨顯極速）", "NVIDIA CUDA (Discrete GPU)", "NVIDIA CUDA（GPU 高速化）", "NVIDIA CUDA (외장 GPU)", "NVIDIA CUDA（独显极速）")
}

fun DesktopExecutionProvider.description(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopExecutionProvider.CPU -> com.cohere.transcribe.core.pickText(lang, "支援 AVX2/NEON，Nano 與 Full 模型皆可直接穩定執行", "AVX2/NEON CPU execution for Nano and Full models", "AVX2/NEON 対応、Nano / Full 両モデルで安定動作", "AVX2/NEON 지원, Nano/Full 모델 안정 실행", "支持 AVX2/NEON，Nano 与 Full 模型皆可直接稳定运行")
    DesktopExecutionProvider.COREML -> com.cohere.transcribe.core.pickText(lang, "macOS Apple Silicon 專用；若運算子不兼容自動回退 CPU", "macOS Apple Silicon only; falls back to CPU if needed", "macOS Apple Silicon 専用（非対応演算子は CPU へ）", "macOS Apple Silicon 전용 (미지원 시 CPU 전환)", "macOS Apple Silicon 专用；若算子不兼容自动回退 CPU")
    DesktopExecutionProvider.DIRECTML -> com.cohere.transcribe.core.pickText(lang, "支援 NVIDIA / AMD / Intel 顯卡（需含 DirectML 的 ONNX Runtime）", "Supports NVIDIA / AMD / Intel GPUs with DirectML ORT", "NVIDIA / AMD / Intel GPU 対応（DirectML ORT 必須）", "NVIDIA / AMD / Intel GPU 지원 (DirectML ORT 필요)", "支持 NVIDIA / AMD / Intel 显卡（需含 DirectML 的 ONNX Runtime）")
    DesktopExecutionProvider.CUDA -> com.cohere.transcribe.core.pickText(lang, "需搭配 onnxruntime_gpu 建置與 CUDA 驅動", "Requires onnxruntime_gpu build and CUDA drivers", "onnxruntime_gpu ビルドと CUDA ドライバが必要", "onnxruntime_gpu 빌드 및 CUDA 드라이버 필요", "需搭配 onnxruntime_gpu 构建与 CUDA 驱动")
}

fun DesktopModelVariant.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopModelVariant.COHERE_2_NANO_INT8 -> "Cohere Transcribe 2.0 Nano (450M INT8)"
    DesktopModelVariant.COHERE_2_FULL_INT8 -> "Cohere Transcribe 2.0 Full (2.1B INT8)"
    DesktopModelVariant.CUSTOM_LOCAL -> com.cohere.transcribe.core.pickText(lang, "自訂本地模型資料夾", "Custom Local Model Folder", "カスタムローカルモデルフォルダ", "사용자 지정 로컬 모델 폴더", "自定义本地模型文件夹")
}

fun DesktopModelVariant.subtitle(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopModelVariant.COHERE_2_NANO_INT8 -> com.cohere.transcribe.core.pickText(lang, "極速低延遲 • 14 語自動偵測 • 適合即時字幕與一般筆電", "Ultra-fast • 14 languages auto-detect • Best for live captions", "高速・低遅延 • 14言語自動検出 • ライブ字幕に最適", "초고속 저지연 • 14개 언어 자동 감지 • 실시간 자막 권장", "极速低延迟 • 14 语自动检测 • 适合实时字幕与一般笔记本")
    DesktopModelVariant.COHERE_2_FULL_INT8 -> com.cohere.transcribe.core.pickText(lang, "最高辨識精準度 • 桌面記憶體充裕推薦（約 2.9 GB）", "Highest accuracy • Recommended for 16GB+ RAM (~2.9 GB)", "最高精度 • 大容量メモリ環境向け（約 2.9 GB）", "최고 정확도 • 16GB+ RAM 데스크톱 권장 (약 2.9 GB)", "最高识别准确度 • 桌面内存充裕推荐（约 2.9 GB）")
    DesktopModelVariant.CUSTOM_LOCAL -> com.cohere.transcribe.core.pickText(lang, "匯入已下載的 Cohere Transcribe 2.0 ONNX 模型目錄", "Import an existing Cohere Transcribe 2.0 ONNX folder", "ダウンロード済み ONNX モデルフォルダをインポート", "다운로드한 Cohere 2.0 ONNX 모델 폴더 가져오기", "导入已下载的 Cohere Transcribe 2.0 ONNX 模型目录")
}
