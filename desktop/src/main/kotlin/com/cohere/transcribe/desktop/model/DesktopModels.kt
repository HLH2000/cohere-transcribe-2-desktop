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
    GPU_AUTO(
        id = "gpu_auto",
        displayNameZh = "自動 GPU 加速（AMD / NVIDIA / Intel）",
        descriptionZh = "Windows 依硬體自動選擇 CUDA / OpenVINO / WebGPU；macOS 使用 CoreML"
    ),
    WEBGPU(
        id = "webgpu",
        displayNameZh = "WebGPU 通用顯卡加速（AMD / NVIDIA / Intel）",
        descriptionZh = "Windows 內建免裝 CUDA/SDK（DirectX 12）；搭配 FP32 模型效能最佳"
    ),
    OPENVINO_GPU(
        id = "openvino_gpu",
        displayNameZh = "Intel OpenVINO™ GPU / NPU",
        descriptionZh = "Intel Arc / Iris Xe / UHD 專用（一鍵下載插件，支援 INT8 與 FP32）"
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
        displayNameZh = "NVIDIA CUDA 12/13（獨顯極速）",
        descriptionZh = "支援 RTX / GTX 顯卡（需下載 CUDA 插件 EP 並安裝系統 CUDA / cuDNN 9）"
    );

    fun isAvailableOnCurrentHost(): Boolean {
        val providers = DesktopPlatform.availableOrtProviders
        return when (this) {
            CPU -> true
            GPU_AUTO -> when (DesktopPlatform.currentOs) {
                DesktopOs.WINDOWS -> true
                DesktopOs.MACOS -> providers.contains(OrtProvider.CORE_ML)
                DesktopOs.LINUX -> providers.contains(OrtProvider.CUDA)
            }
            WEBGPU -> DesktopPlatform.currentOs == DesktopOs.WINDOWS
            OPENVINO_GPU -> DesktopPlatform.currentOs == DesktopOs.WINDOWS
            COREML -> DesktopPlatform.currentOs == DesktopOs.MACOS && providers.contains(OrtProvider.CORE_ML)
            DIRECTML -> DesktopPlatform.currentOs == DesktopOs.WINDOWS &&
                providers.any { it.name.equals("DIRECTML", ignoreCase = true) || it.name.equals("DML", ignoreCase = true) }
            CUDA -> DesktopPlatform.currentOs == DesktopOs.WINDOWS || providers.contains(OrtProvider.CUDA)
        }
    }

    companion object {
        fun fromId(id: String): DesktopExecutionProvider {
            return entries.firstOrNull { it.id == id } ?: CPU
        }

        fun listForHost(): List<DesktopExecutionProvider> {
            return when (DesktopPlatform.currentOs) {
                DesktopOs.WINDOWS -> buildList {
                    add(CPU)
                    add(GPU_AUTO)
                    add(WEBGPU)
                    add(OPENVINO_GPU)
                    add(CUDA)
                    if (DIRECTML.isAvailableOnCurrentHost()) add(DIRECTML)
                }
                DesktopOs.MACOS -> listOf(CPU, GPU_AUTO, COREML)
                DesktopOs.LINUX -> buildList {
                    add(CPU)
                    if (CUDA.isAvailableOnCurrentHost()) add(CUDA)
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
    COHERE_2_NANO_FP32(
        id = "cohere_2_nano_fp32",
        displayNameZh = "Cohere Transcribe 2.0 Nano (450M FP32 • GPU 加速推薦)",
        subtitleZh = "專為 AMD / NVIDIA / Intel 顯卡最佳化 • 約 1.84 GB • WebGPU / CUDA 完整 GPU 運算無 INT8 回退",
        totalApproxBytes = 1_838_401_483L,
        isBuiltInDownload = true,
        files = listOf(
            DesktopModelFileSpec(
                fileName = "cohere-encoder.onnx",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano/resolve/main/cohere-encoder.onnx",
                expectedSizeBytes = 1_468_803_211L
            ),
            DesktopModelFileSpec(
                fileName = "cohere-decoder.onnx",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano/resolve/main/cohere-decoder.onnx",
                expectedSizeBytes = 369_390_840L
            ),
            DesktopModelFileSpec(
                fileName = "tokens.txt",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-cohere-transcribe-2.0-nano/resolve/main/tokens.txt",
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
    DesktopExecutionProvider.GPU_AUTO -> com.cohere.transcribe.core.pickText(lang, "自動 GPU 加速（AMD / NVIDIA / Intel）", "Auto GPU (AMD / NVIDIA / Intel)", "自動 GPU 加速（AMD / NVIDIA / Intel）", "자동 GPU 가속 (AMD / NVIDIA / Intel)", "自动 GPU 加速（AMD / NVIDIA / Intel）")
    DesktopExecutionProvider.WEBGPU -> com.cohere.transcribe.core.pickText(lang, "WebGPU 通用顯卡（AMD / NVIDIA / Intel）", "WebGPU Universal GPU (AMD / NVIDIA / Intel)", "WebGPU 汎用 GPU（AMD / NVIDIA / Intel）", "WebGPU 범용 GPU (AMD / NVIDIA / Intel)", "WebGPU 通用显卡（AMD / NVIDIA / Intel）")
    DesktopExecutionProvider.OPENVINO_GPU -> com.cohere.transcribe.core.pickText(lang, "Intel OpenVINO™ GPU / NPU", "Intel OpenVINO™ GPU / NPU", "Intel OpenVINO™ GPU / NPU", "Intel OpenVINO™ GPU / NPU", "Intel OpenVINO™ GPU / NPU")
    DesktopExecutionProvider.COREML -> com.cohere.transcribe.core.pickText(lang, "Apple CoreML（ANE / GPU 加速）", "Apple CoreML (ANE / GPU)", "Apple CoreML（ANE / GPU 加速）", "Apple CoreML (ANE / GPU 가속)", "Apple CoreML（ANE / GPU 加速）")
    DesktopExecutionProvider.DIRECTML -> com.cohere.transcribe.core.pickText(lang, "DirectML（Windows GPU 通用加速）", "DirectML (Windows GPU)", "DirectML（Windows GPU 加速）", "DirectML (Windows GPU 가속)", "DirectML（Windows GPU 通用加速）")
    DesktopExecutionProvider.CUDA -> com.cohere.transcribe.core.pickText(lang, "NVIDIA CUDA 12/13（獨顯極速）", "NVIDIA CUDA 12/13 (Discrete GPU)", "NVIDIA CUDA 12/13（専用 GPU）", "NVIDIA CUDA 12/13 (외장 GPU)", "NVIDIA CUDA 12/13（独显极速）")
}

fun DesktopExecutionProvider.description(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopExecutionProvider.CPU -> com.cohere.transcribe.core.pickText(lang, "支援 AVX2/NEON，Nano 與 Full 模型皆可直接穩定執行", "AVX2/NEON CPU execution for Nano and Full models", "AVX2/NEON 対応、Nano / Full 両モデルで安定動作", "AVX2/NEON 지원, Nano/Full 모델 안정 실행", "支持 AVX2/NEON，Nano 与 Full 模型皆可直接稳定运行")
    DesktopExecutionProvider.GPU_AUTO -> com.cohere.transcribe.core.pickText(lang, "依顯卡與已安裝插件自動選擇 CUDA / OpenVINO / WebGPU，失敗自動回退 CPU", "Auto-picks CUDA / OpenVINO / WebGPU based on GPU and installed plugins; falls back to CPU", "GPU と導入済みプラグインから CUDA / OpenVINO / WebGPU を自動選択（失敗時は CPU へ）", "GPU 및 설치된 플러그인에 따라 CUDA / OpenVINO / WebGPU 자동 선택 (실패 시 CPU 전환)", "依显卡与已安装插件自动选择 CUDA / OpenVINO / WebGPU，失败自动回退 CPU")
    DesktopExecutionProvider.WEBGPU -> com.cohere.transcribe.core.pickText(lang, "Windows 內建免裝驅動 SDK（DirectX 12），支援 AMD / NVIDIA / Intel；搭配 FP32 模型效能最佳", "Built-in zero-setup DX12 backend for AMD / NVIDIA / Intel; best with FP32 model", "Windows 内蔵 SDK 不要（DirectX 12）、AMD / NVIDIA / Intel 対応（FP32 モデル推奨）", "Windows 내장 무설치 DX12 백엔드 (AMD / NVIDIA / Intel); FP32 모델 권장", "Windows 内置免装 SDK（DirectX 12），支持 AMD / NVIDIA / Intel；搭配 FP32 模型性能最佳")
    DesktopExecutionProvider.OPENVINO_GPU -> com.cohere.transcribe.core.pickText(lang, "Intel Arc / Iris Xe / UHD 與 Core Ultra NPU 專用（一鍵下載插件，支援 INT8 與 FP32）", "Dedicated Intel Arc / Iris Xe / UHD & NPU plugin (1-click download, INT8 & FP32)", "Intel Arc / Iris Xe / UHD・NPU 専用（ワンクリック取得、INT8 / FP32 対応）", "Intel Arc / Iris Xe / UHD 및 NPU 전용 (원클릭 다운로드, INT8 / FP32 지원)", "Intel Arc / Iris Xe / UHD 与 Core Ultra NPU 专用（一键下载插件，支持 INT8 与 FP32）")
    DesktopExecutionProvider.COREML -> com.cohere.transcribe.core.pickText(lang, "macOS Apple Silicon 專用；若運算子不兼容自動回退 CPU", "macOS Apple Silicon only; falls back to CPU if needed", "macOS Apple Silicon 専用（非対応演算子は CPU へ）", "macOS Apple Silicon 전용 (미지원 시 CPU 전환)", "macOS Apple Silicon 专用；若算子不兼容自动回退 CPU")
    DesktopExecutionProvider.DIRECTML -> com.cohere.transcribe.core.pickText(lang, "支援 NVIDIA / AMD / Intel 顯卡（需含 DirectML 的 ONNX Runtime）", "Supports NVIDIA / AMD / Intel GPUs with DirectML ORT", "NVIDIA / AMD / Intel GPU 対応（DirectML ORT 必須）", "NVIDIA / AMD / Intel GPU 지원 (DirectML ORT 필요)", "支持 NVIDIA / AMD / Intel 显卡（需含 DirectML 的 ONNX Runtime）")
    DesktopExecutionProvider.CUDA -> com.cohere.transcribe.core.pickText(lang, "NVIDIA RTX / GTX 專用（需下載 CUDA 12/13 Plugin EP 並具備系統 CUDA / cuDNN 9）", "NVIDIA RTX / GTX discrete GPUs (requires CUDA 12/13 Plugin EP + system CUDA / cuDNN 9)", "NVIDIA RTX / GTX 専用（CUDA 12/13 プラグインと CUDA / cuDNN 9 が必要）", "NVIDIA RTX / GTX 전용 (CUDA 12/13 플러그인 및 CUDA / cuDNN 9 필요)", "NVIDIA RTX / GTX 专用（需下载 CUDA 12/13 Plugin EP 并具备系统 CUDA / cuDNN 9）")
}

fun DesktopModelVariant.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopModelVariant.COHERE_2_NANO_INT8 -> "Cohere Transcribe 2.0 Nano (450M INT8)"
    DesktopModelVariant.COHERE_2_NANO_FP32 -> com.cohere.transcribe.core.pickText(lang, "Cohere Transcribe 2.0 Nano (450M FP32 • GPU 加速推薦)", "Cohere Transcribe 2.0 Nano (450M FP32 • GPU Recommended)", "Cohere Transcribe 2.0 Nano (450M FP32 • GPU 推奨)", "Cohere Transcribe 2.0 Nano (450M FP32 • GPU 권장)", "Cohere Transcribe 2.0 Nano (450M FP32 • GPU 加速推荐)")
    DesktopModelVariant.COHERE_2_FULL_INT8 -> "Cohere Transcribe 2.0 Full (2.1B INT8)"
    DesktopModelVariant.CUSTOM_LOCAL -> com.cohere.transcribe.core.pickText(lang, "自訂本地模型資料夾", "Custom Local Model Folder", "カスタムローカルモデルフォルダ", "사용자 지정 로컬 모델 폴더", "自定义本地模型文件夹")
}

fun DesktopModelVariant.subtitle(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    DesktopModelVariant.COHERE_2_NANO_INT8 -> com.cohere.transcribe.core.pickText(lang, "極速低延遲 • 14 語自動偵測 • 適合即時字幕與一般筆電", "Ultra-fast • 14 languages auto-detect • Best for live captions", "高速・低遅延 • 14言語自動検出 • ライブ字幕に最適", "초고속 저지연 • 14개 언어 자동 감지 • 실시간 자막 권장", "极速低延迟 • 14 语自动检测 • 适合实时字幕与一般笔记本")
    DesktopModelVariant.COHERE_2_NANO_FP32 -> com.cohere.transcribe.core.pickText(lang, "專為 AMD / NVIDIA / Intel 顯卡最佳化 • 約 1.84 GB • WebGPU / CUDA 完整 GPU 運算無 INT8 回退", "Optimized for AMD / NVIDIA / Intel GPUs • ~1.84 GB • Full WebGPU / CUDA offload without INT8 fallback", "AMD / NVIDIA / Intel GPU 最適化 • 約 1.84 GB • INT8 フォールバックなしで高速推論", "AMD / NVIDIA / Intel GPU 최적화 • 약 1.84 GB • INT8 폴백 없이 WebGPU/CUDA 가속", "专为 AMD / NVIDIA / Intel 显卡优化 • 约 1.84 GB • WebGPU / CUDA 完整 GPU 运算无 INT8 回退")
    DesktopModelVariant.COHERE_2_FULL_INT8 -> com.cohere.transcribe.core.pickText(lang, "最高辨識精準度 • 桌面記憶體充裕推薦（約 2.9 GB）", "Highest accuracy • Recommended for 16GB+ RAM (~2.9 GB)", "最高精度 • 大容量メモリ環境向け（約 2.9 GB）", "최고 정확도 • 16GB+ RAM 데스크톱 권장 (약 2.9 GB)", "最高识别准确度 • 桌面内存充裕推荐（约 2.9 GB）")
    DesktopModelVariant.CUSTOM_LOCAL -> com.cohere.transcribe.core.pickText(lang, "匯入已下載的 Cohere Transcribe 2.0 ONNX 模型目錄", "Import an existing Cohere Transcribe 2.0 ONNX folder", "ダウンロード済み ONNX モデルフォルダをインポート", "다운로드한 Cohere 2.0 ONNX 모델 폴더 가져오기", "导入已下载的 Cohere Transcribe 2.0 ONNX 模型目录")
}

/**
 * Curated ultra-fast non-autoregressive SenseVoice-Small INT8 pack (5 langs: zh/en/ja/ko/yue).
 */
enum class SenseVoiceModelPack(
    val id: String,
    val totalApproxBytes: Long,
    val files: List<DesktopModelFileSpec>
) {
    SENSEVOICE_SMALL_INT8(
        id = "sensevoice-small-int8",
        totalApproxBytes = 239_572_000L,
        files = listOf(
            DesktopModelFileSpec(
                fileName = "model.int8.onnx",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/model.int8.onnx",
                expectedSizeBytes = 239_256_000L
            ),
            DesktopModelFileSpec(
                fileName = "tokens.txt",
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/tokens.txt",
                expectedSizeBytes = 316_000L
            )
        )
    );

    fun directory(rootDir: File = DesktopPlatform.modelsRootDir()): File =
        File(rootDir, id).apply { mkdirs() }

    fun isDownloaded(rootDir: File = DesktopPlatform.modelsRootDir()): Boolean {
        val dir = File(rootDir, id)
        return com.cohere.transcribe.core.SenseVoiceModelPaths.resolveFromDirectory(dir) != null &&
            files.all { spec ->
                val f = File(dir, spec.fileName)
                f.isFile && f.length() >= (spec.expectedSizeBytes * 95L / 100L)
            }
    }

    fun resolvePaths(rootDir: File = DesktopPlatform.modelsRootDir()): com.cohere.transcribe.core.SenseVoiceModelPaths? =
        com.cohere.transcribe.core.SenseVoiceModelPaths.resolveFromDirectory(File(rootDir, id))
}

fun com.cohere.transcribe.core.AsrExecutionMode.displayName(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL -> com.cohere.transcribe.core.pickText(lang, "穩準雙模型（推薦預設）", "Stable Dual-Model (Recommended)", "安定デュアルモデル（推奨既定）", "안정 듀얼 모델 (권장 기본)", "稳准双模型（推荐默认）")
    com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL -> com.cohere.transcribe.core.pickText(lang, "極速雙模型（草稿先上＋精修）", "Turbo Dual-Model (Draft + Refine)", "高速デュアル（下書き＋精修）", "고속 듀얼 (초안+정밀보정)", "极速双模型（草稿先上＋精修）")
    com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING -> com.cohere.transcribe.core.pickText(lang, "極速串流 (SenseVoice 228MB)", "Fast Streaming (SenseVoice 228MB)", "超高速ストリーミング (SenseVoice)", "초고속 스트리밍 (SenseVoice)", "极速流式 (SenseVoice 228MB)")
    com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY -> com.cohere.transcribe.core.pickText(lang, "高精度單模 (Cohere 2.0)", "Precision Single (Cohere 2.0)", "高精度単体 (Cohere 2.0)", "고정밀 단일 (Cohere 2.0)", "高精度单模 (Cohere 2.0)")
}

fun com.cohere.transcribe.core.AsrExecutionMode.subtitle(lang: com.cohere.transcribe.core.ResolvedUiLanguage): String = when (this) {
    com.cohere.transcribe.core.AsrExecutionMode.DUAL_PREVIEW_COHERE_FINAL -> com.cohere.transcribe.core.pickText(lang, "SenseVoice 負責即時預覽；終稿依語言自動路由一次出句（中/粵用 SenseVoice、日/英用 Cohere，實測綜合錯誤率 3.20%、零閃爍改字）", "SenseVoice drives live previews; each final utterance commits once via the best engine per language (ZH/YUE: SenseVoice, JA/EN: Cohere — 3.20% combined error, zero rewrite flash)", "SenseVoice がリアルタイム下書きを表示し、確定文は言語別最適エンジンで1回のみ出力（中：SenseVoice、日/英：Cohere）", "SenseVoice가 실시간 초안을 표시하고 확정 문장은 언어별 최적 엔진으로 한 번만 출력 (중: SenseVoice, 일/영: Cohere)", "SenseVoice 负责实时预览；终稿按语言路由一次出句（中/粤用 SenseVoice、日/英用 Cohere，实测综合错误率 3.20%、零闪烁改字）")
    com.cohere.transcribe.core.AsrExecutionMode.DUAL_MODEL -> com.cohere.transcribe.core.pickText(lang, "SenseVoice 秒出穩定草稿與首句，Cohere 背景非阻塞精修同格取代（內建中文抗 BGM 保護）", "SenseVoice delivers instant drafts & commits; Cohere refines in-place asynchronously (with Chinese BGM protection)", "SenseVoice が即時下書きを出し、Cohere が背景で同枠を更新（中国語 BGM 保護付き）", "SenseVoice가 즉시 초안을 표시하고 Cohere가 백그라운드에서 보정 (중국어 BGM 보호 포함)", "SenseVoice 秒出稳定草稿与首句，Cohere 后台非阻塞精修同格替换（内置中文抗 BGM 保护）")
    com.cohere.transcribe.core.AsrExecutionMode.FAST_STREAMING -> com.cohere.transcribe.core.pickText(lang, "僅用 SenseVoice-Small INT8（RTF ~0.06，最低耗電），適合中／英／日／韓／粵即時串流", "SenseVoice-Small INT8 only (RTF ~0.06, lowest CPU/battery) for ZH/EN/JA/KO/YUE", "SenseVoice-Small のみ（RTF 約 0.06、最軽量）日中英韓広東語向け", "SenseVoice-Small 단독 (RTF 약 0.06, 최저 부하) 중/영/일/한/광둥어", "仅用 SenseVoice-Small INT8（RTF ~0.06，最低负载），支持中/英/日/韩/粤")
    com.cohere.transcribe.core.AsrExecutionMode.COHERE_ONLY -> com.cohere.transcribe.core.pickText(lang, "完整 14 語自動偵測與最高日／歐語標點精準度，記憶體佔用最低", "Full 14-language support with best JA/EN/EU punctuation and single-model RAM", "14 言語完全対応・日英欧最高精度・単一モデル省メモリ", "14개 언어 전체 지원 · 일/영/유럽어 최고 정확도 · 단일 모델 메모리 절약", "完整 14 语自动检测与最高日/欧语标点精度，内存占用最低")
}
