package com.cohere.transcribe.desktop.gpu

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtEpDevice
import ai.onnxruntime.OrtHardwareDevice
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class GpuVendor(val id: String, val label: String) {
    AMD("amd", "AMD"),
    NVIDIA("nvidia", "NVIDIA"),
    INTEL("intel", "Intel"),
    APPLE("apple", "Apple"),
    MICROSOFT("microsoft", "Microsoft"),
    OTHER("other", "Other");

    companion object {
        fun fromVendorId(vendorId: Int, name: String = ""): GpuVendor {
            return when (vendorId) {
                0x1002, 0x1022 -> AMD
                0x10DE -> NVIDIA
                0x8086 -> INTEL
                0x1414 -> MICROSOFT
                else -> {
                    val lower = name.lowercase(Locale.ROOT)
                    when {
                        lower.contains("nvidia") || lower.contains("geforce") || lower.contains("rtx") || lower.contains("gtx") || lower.contains("quadro") -> NVIDIA
                        lower.contains("amd") || lower.contains("radeon") || lower.contains("rx ") -> AMD
                        lower.contains("intel") || lower.contains("iris") || lower.contains("arc ") || lower.contains("uhd graphics") -> INTEL
                        lower.contains("apple") -> APPLE
                        lower.contains("microsoft basic") || lower.contains("warp") -> MICROSOFT
                        else -> OTHER
                    }
                }
            }
        }
    }
}

data class DetectedGpuAdapter(
    val index: Int,
    val name: String,
    val vendor: GpuVendor,
    val vendorId: Int,
    val deviceId: Int,
    val dedicatedVramMb: Long,
    val sharedMemoryMb: Long,
    val isSoftware: Boolean
) {
    val adapterKey: String
        get() = "${vendor.id}:$vendorId:$deviceId:$index"

    val isDiscreteCandidate: Boolean
        get() = !isSoftware && dedicatedVramMb >= 1024L

    fun shortName(maxLen: Int = 34): String {
        val cleaned = name.trim().ifBlank { "${vendor.label} GPU #$index" }
        return if (cleaned.length <= maxLen) cleaned else cleaned.take(maxLen - 1) + "…"
    }

    fun displayLabel(): String {
        val vramLabel = when {
            isSoftware -> "Software"
            dedicatedVramMb >= 1024L -> String.format(Locale.US, "%.1f GB VRAM", dedicatedVramMb / 1024.0)
            dedicatedVramMb > 0L -> "$dedicatedVramMb MB VRAM"
            else -> "iGPU"
        }
        return "$name ($vramLabel)"
    }
}

enum class DesktopGpuPluginPack(
    val id: String,
    val epName: String,
    val registrationName: String,
    val entryDllName: String,
    val downloadUrl: String,
    val archiveStripPrefix: String,
    val approxDownloadBytes: Long,
    val requiredFiles: List<String>
) {
    WEBGPU(
        id = "webgpu",
        epName = "WebGpuExecutionProvider",
        registrationName = "WebGpuExecutionProvider",
        entryDllName = "onnxruntime_providers_webgpu.dll",
        downloadUrl = "https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime.ep.webgpu/0.6.0/microsoft.ml.onnxruntime.ep.webgpu.0.6.0.nupkg",
        archiveStripPrefix = "runtimes/win-x64/native/",
        approxDownloadBytes = 55_630_000L,
        requiredFiles = listOf(
            "onnxruntime_providers_webgpu.dll",
            "dxcompiler.dll",
            "D3D12/D3D12Core.dll"
        )
    ),
    OPENVINO(
        id = "openvino",
        epName = "OpenVINOExecutionProvider",
        registrationName = "OpenVINOExecutionProvider",
        entryDllName = "onnxruntime_providers_openvino_plugin.dll",
        downloadUrl = "https://api.nuget.org/v3-flatcontainer/intel.ml.onnxruntime.ep.openvino/1.9.0/intel.ml.onnxruntime.ep.openvino.1.9.0.nupkg",
        archiveStripPrefix = "runtimes/win-x64/native/",
        approxDownloadBytes = 129_500_000L,
        requiredFiles = listOf(
            "onnxruntime_providers_openvino_plugin.dll",
            "openvino.dll",
            "openvino_intel_gpu_plugin.dll",
            "openvino_runtime.manifest"
        )
    ),
    CUDA_12(
        id = "cuda12",
        epName = "CUDAExecutionProvider",
        registrationName = "CUDAExecutionProvider",
        entryDllName = "onnxruntime_providers_cuda.dll",
        downloadUrl = "https://github.com/microsoft/onnxruntime/releases/download/plugin-ep-cuda/v0.4.0/cuda_ep_cuda12_0.4.0_win-x64.zip",
        archiveStripPrefix = "",
        approxDownloadBytes = 306_169_700L,
        requiredFiles = listOf("onnxruntime_providers_cuda.dll")
    ),
    CUDA_13(
        id = "cuda13",
        epName = "CUDAExecutionProvider",
        registrationName = "CUDAExecutionProvider",
        entryDllName = "onnxruntime_providers_cuda.dll",
        downloadUrl = "https://github.com/microsoft/onnxruntime/releases/download/plugin-ep-cuda/v0.4.0/cuda_ep_cuda13_0.4.0_win-x64.zip",
        archiveStripPrefix = "",
        approxDownloadBytes = 153_590_304L,
        requiredFiles = listOf("onnxruntime_providers_cuda.dll")
    );

    fun userPluginDir(rootDir: File = DesktopPlatform.epPluginsRootDir()): File = File(rootDir, id)

    fun hasAllRequiredFiles(dir: File): Boolean {
        if (!dir.isDirectory) return false
        return requiredFiles.all { rel ->
            val f = File(dir, rel)
            f.isFile && f.length() > 0L
        }
    }
}

data class SystemCudaRuntimeInfo(
    val hasCuda12: Boolean = false,
    val hasCuda13: Boolean = false,
    val hasCudnn9: Boolean = false,
    val detectedBinDirs: List<File> = emptyList()
) {
    val hasAnyCuda: Boolean get() = hasCuda12 || hasCuda13
}

/**
 * Process-wide registry and hardware discovery manager for ONNX Runtime 1.32.0 Plugin EPs on Windows x64.
 * Supports universal WebGPU (AMD / NVIDIA / Intel), Intel OpenVINO (GPU / NPU), and NVIDIA CUDA 12/13.
 */
object DesktopGpuRuntimeManager {
    private val registryLock = Any()
    private val registeredPackByName = mutableMapOf<String, DesktopGpuPluginPack>()
    private val registeredPathByName = mutableMapOf<String, String>()
    private val preloadedDllPaths = mutableSetOf<String>()

    @Volatile
    private var cachedGpus: List<DetectedGpuAdapter>? = null

    fun parseDxgiGpuJson(json: String): List<DetectedGpuAdapter> {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching {
            val root = JSONObject(trimmed)
            val arr = root.optJSONArray("gpus") ?: return emptyList()
            val out = ArrayList<DetectedGpuAdapter>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                val vendorId = obj.optInt("vendorId", 0)
                val deviceId = obj.optInt("deviceId", 0)
                val vendor = GpuVendor.fromVendorId(vendorId, name)
                val dedicatedMb = obj.optLong("dedicatedVramMb", 0L).coerceAtLeast(0L)
                val sharedMb = obj.optLong("sharedMemoryMb", 0L).coerceAtLeast(0L)
                val flagSoftware = obj.optBoolean("isSoftware", false)
                val isSoftware = flagSoftware ||
                    vendor == GpuVendor.MICROSOFT ||
                    name.contains("Microsoft Basic Render Driver", ignoreCase = true) ||
                    name.contains("WARP", ignoreCase = true)
                out.add(
                    DetectedGpuAdapter(
                        index = obj.optInt("index", i),
                        name = name.ifBlank { "${vendor.label} GPU #$i" },
                        vendor = vendor,
                        vendorId = vendorId,
                        deviceId = deviceId,
                        dedicatedVramMb = dedicatedMb,
                        sharedMemoryMb = sharedMb,
                        isSoftware = isSoftware
                    )
                )
            }
            sortAndRankAdapters(out)
        }.getOrDefault(emptyList())
    }

    fun sortAndRankAdapters(adapters: List<DetectedGpuAdapter>): List<DetectedGpuAdapter> {
        return adapters.sortedWith(
            compareBy<DetectedGpuAdapter>(
                { if (it.isSoftware) 1 else 0 },
                { if (it.isDiscreteCandidate) 0 else 1 },
                { -it.dedicatedVramMb },
                { -it.sharedMemoryMb },
                { it.index }
            )
        )
    }

    fun detectHostGpus(forceRefresh: Boolean = false): List<DetectedGpuAdapter> {
        if (DesktopPlatform.currentOs != DesktopOs.WINDOWS) return emptyList()
        if (!forceRefresh) {
            cachedGpus?.let { return it }
        }
        val detected = runCatching {
            val helper = DesktopPlatform.locateNativeAudioHelper() ?: return@runCatching emptyList()
            val proc = ProcessBuilder(helper.absolutePath, "--list-gpus")
                .redirectErrorStream(false)
                .start()
            val outBytes = proc.inputStream.use { it.readBytes() }
            val finished = proc.waitFor(5, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@runCatching emptyList()
            }
            val stdout = outBytes.toString(Charsets.UTF_8)
            parseDxgiGpuJson(stdout)
        }.getOrDefault(emptyList())
        cachedGpus = detected
        return detected
    }

    fun refreshHostGpus(): List<DetectedGpuAdapter> = detectHostGpus(forceRefresh = true)

    fun detectSystemCudaRuntime(): SystemCudaRuntimeInfo {
        if (DesktopPlatform.currentOs != DesktopOs.WINDOWS) return SystemCudaRuntimeInfo()
        val candidateDirs = LinkedHashSet<File>()

        for ((k, v) in System.getenv()) {
            if (k.startsWith("CUDA_PATH", ignoreCase = true) && v.isNotBlank()) {
                val base = File(v)
                candidateDirs.add(File(base, "bin"))
                candidateDirs.add(File(base, "bin\\x64"))
            }
        }
        val pathEnv = System.getenv("PATH").orEmpty()
        for (entry in pathEnv.split(File.pathSeparatorChar)) {
            if (entry.isNotBlank() && (entry.contains("cuda", ignoreCase = true) || entry.contains("cudnn", ignoreCase = true))) {
                candidateDirs.add(File(entry))
            }
        }
        val cudaRoot = File("C:\\Program Files\\NVIDIA GPU Computing Toolkit\\CUDA")
        cudaRoot.listFiles()?.filter { it.isDirectory }?.forEach { verDir ->
            candidateDirs.add(File(verDir, "bin"))
            candidateDirs.add(File(verDir, "bin\\x64"))
        }
        val cudnnRoot = File("C:\\Program Files\\NVIDIA\\CUDNN")
        cudnnRoot.listFiles()?.filter { it.isDirectory }?.forEach { verDir ->
            val binDir = File(verDir, "bin")
            candidateDirs.add(binDir)
            binDir.listFiles()?.filter { it.isDirectory }?.forEach { sub ->
                candidateDirs.add(sub)
                candidateDirs.add(File(sub, "x64"))
            }
        }

        val existingDirs = candidateDirs.filter { it.isDirectory }
        var hasCuda12 = false
        var hasCuda13 = false
        var hasCudnn9 = false
        val matchedDirs = ArrayList<File>()
        for (dir in existingDirs) {
            val files = dir.list()?.map { it.lowercase(Locale.ROOT) }?.toSet() ?: continue
            val d12 = "cudart64_12.dll" in files || "cublas64_12.dll" in files
            val d13 = "cudart64_13.dll" in files || "cublas64_13.dll" in files
            val dCudnn9 = "cudnn64_9.dll" in files
            if (d12 || d13 || dCudnn9) {
                matchedDirs.add(dir)
            }
            if (d12) hasCuda12 = true
            if (d13) hasCuda13 = true
            if (dCudnn9) hasCudnn9 = true
        }
        return SystemCudaRuntimeInfo(
            hasCuda12 = hasCuda12,
            hasCuda13 = hasCuda13,
            hasCudnn9 = hasCudnn9,
            detectedBinDirs = matchedDirs
        )
    }

    fun isPluginBundled(pack: DesktopGpuPluginPack): Boolean {
        val dir = DesktopPlatform.locateBundledOrtEpDir(pack.id) ?: return false
        return pack.hasAllRequiredFiles(dir)
    }

    fun isPluginInstalled(pack: DesktopGpuPluginPack): Boolean {
        return resolvePluginDir(pack) != null
    }

    fun resolvePluginDir(pack: DesktopGpuPluginPack): File? {
        DesktopPlatform.locateBundledOrtEpDir(pack.id)?.let { bundled ->
            if (pack.hasAllRequiredFiles(bundled)) return bundled
        }
        val userDir = pack.userPluginDir()
        if (pack.hasAllRequiredFiles(userDir)) return userDir
        return null
    }

    fun ensurePluginRegistered(pack: DesktopGpuPluginPack): Result<List<OrtEpDevice>> {
        if (DesktopPlatform.currentOs != DesktopOs.WINDOWS) {
            return Result.failure(UnsupportedOperationException("Windows plugin EP is only supported on Windows x64"))
        }
        val pluginDir = resolvePluginDir(pack)
            ?: return Result.failure(IllegalStateException("Plugin pack '${pack.id}' is not installed"))
        val entryDll = File(pluginDir, pack.entryDllName)
        if (!entryDll.isFile) {
            return Result.failure(IllegalStateException("Missing plugin DLL: ${entryDll.absolutePath}"))
        }

        return synchronized(registryLock) {
            runCatching {
                val env = OrtEnvironment.getEnvironment()
                val existingPath = registeredPathByName[pack.registrationName]
                val existingPack = registeredPackByName[pack.registrationName]

                if (existingPath != null && existingPath == entryDll.absolutePath && existingPack == pack) {
                    return@runCatching env.getEpDevices().filter {
                        it.epName.equals(pack.epName, ignoreCase = true)
                    }
                }

                // CUDA 12 and CUDA 13 share the same registration name ("CUDAExecutionProvider").
                if (existingPath != null) {
                    runCatching { env.unregisterExecutionProviderLibrary(pack.registrationName) }
                    registeredPathByName.remove(pack.registrationName)
                    registeredPackByName.remove(pack.registrationName)
                }

                preloadCompanionLibraries(pack, pluginDir)

                try {
                    env.registerExecutionProviderLibrary(pack.registrationName, entryDll.absolutePath)
                } catch (e: Throwable) {
                    val msg = e.message.orEmpty()
                    if (!msg.contains("already registered", ignoreCase = true)) {
                        throw e
                    }
                }
                registeredPathByName[pack.registrationName] = entryDll.absolutePath
                registeredPackByName[pack.registrationName] = pack

                env.getEpDevices().filter {
                    it.epName.equals(pack.epName, ignoreCase = true)
                }
            }
        }
    }

    fun unregisterPluginIfLoaded(pack: DesktopGpuPluginPack) {
        synchronized(registryLock) {
            val registeredPack = registeredPackByName[pack.registrationName]
            if (registeredPack == pack) {
                runCatching {
                    OrtEnvironment.getEnvironment().unregisterExecutionProviderLibrary(pack.registrationName)
                }
                registeredPackByName.remove(pack.registrationName)
                registeredPathByName.remove(pack.registrationName)
            }
        }
    }

    private fun preloadCompanionLibraries(pack: DesktopGpuPluginPack, pluginDir: File) {
        when (pack) {
            DesktopGpuPluginPack.WEBGPU -> {
                val dxCompiler = File(pluginDir, "dxcompiler.dll")
                if (dxCompiler.isFile) {
                    loadLibraryOnce(dxCompiler)
                }
                val d3d12Core = File(pluginDir, "D3D12/D3D12Core.dll")
                if (!d3d12Core.isFile) {
                    System.err.println("[CohereGPU] Warning: Missing D3D12/D3D12Core.dll next to ${pluginDir.absolutePath}")
                }
            }
            DesktopGpuPluginPack.OPENVINO -> {
                // OpenVINO uses openvino_runtime.manifest SxS assembly located beside the plugin DLL.
            }
            DesktopGpuPluginPack.CUDA_12, DesktopGpuPluginPack.CUDA_13 -> {
                val cudaInfo = detectSystemCudaRuntime()
                val major = if (pack == DesktopGpuPluginPack.CUDA_13) "13" else "12"
                val preferredNames = listOf(
                    "cudart64_$major.dll",
                    "cublasLt64_$major.dll",
                    "cublas64_$major.dll",
                    "cufft64_11.dll",
                    "cufft64_12.dll",
                    "cudnn64_9.dll"
                )
                for (dllName in preferredNames) {
                    for (dir in cudaInfo.detectedBinDirs) {
                        val candidate = File(dir, dllName)
                        if (candidate.isFile) {
                            loadLibraryOnce(candidate)
                            break
                        }
                    }
                }
            }
        }
    }

    private fun loadLibraryOnce(file: File) {
        val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        if (canonical in preloadedDllPaths) return
        val ok = runCatching { System.load(canonical) }.isSuccess
        if (ok) {
            preloadedDllPaths.add(canonical)
        }
    }

    fun selectBestEpDevice(
        epDevices: List<OrtEpDevice>,
        pack: DesktopGpuPluginPack,
        preferredAdapterKey: String,
        detectedGpus: List<DetectedGpuAdapter>,
        allowSoftwareFallback: Boolean = false
    ): OrtEpDevice? {
        if (epDevices.isEmpty()) return null

        val nonCpuDevices = epDevices.filter { ep ->
            ep.device?.type != OrtHardwareDevice.OrtHardwareDeviceType.CPU
        }
        val gpuOnly = nonCpuDevices.filter { ep ->
            ep.device?.type == OrtHardwareDevice.OrtHardwareDeviceType.GPU
        }
        val npuOnly = nonCpuDevices.filter { ep ->
            ep.device?.type == OrtHardwareDevice.OrtHardwareDeviceType.NPU
        }

        val candidates = when {
            pack == DesktopGpuPluginPack.OPENVINO && gpuOnly.isNotEmpty() -> gpuOnly
            pack == DesktopGpuPluginPack.OPENVINO && npuOnly.isNotEmpty() -> npuOnly
            gpuOnly.isNotEmpty() -> gpuOnly
            else -> nonCpuDevices
        }
        if (candidates.isEmpty()) return null

        val hardwareCandidates = candidates.filter { !isSoftwareEpDevice(it) }
        val pool = when {
            hardwareCandidates.isNotEmpty() -> hardwareCandidates
            allowSoftwareFallback -> candidates
            else -> return null
        }

        // 1. User-selected adapter match
        if (preferredAdapterKey.isNotBlank() && preferredAdapterKey != "auto") {
            val preferred = detectedGpus.firstOrNull { it.adapterKey == preferredAdapterKey }
            if (preferred != null) {
                matchEpDevice(pool, preferred)?.let { return it }
            }
        }

        // 2. Match top-ranked physical GPU from DXGI enumeration
        for (adapter in sortAndRankAdapters(detectedGpus)) {
            if (adapter.isSoftware && !allowSoftwareFallback) continue
            matchEpDevice(pool, adapter)?.let { return it }
        }

        // 3. Fallback to first hardware candidate reported by ORT
        return pool.firstOrNull()
    }

    private fun isSoftwareEpDevice(ep: OrtEpDevice): Boolean {
        val hw = ep.device ?: return false
        if (hw.vendorId == 0x1414) return true
        val metaBlob = buildString {
            append(hw.vendor.orEmpty())
            append(' ')
            hw.metadata?.values?.forEach { append(it).append(' ') }
            ep.epMetadata?.values?.forEach { append(it).append(' ') }
        }
        return metaBlob.contains("Microsoft Basic Render Driver", ignoreCase = true) ||
            metaBlob.contains("WARP", ignoreCase = true)
    }

    private fun matchEpDevice(pool: List<OrtEpDevice>, adapter: DetectedGpuAdapter): OrtEpDevice? {
        if (adapter.vendorId != 0 && adapter.deviceId != 0) {
            pool.firstOrNull { ep ->
                val hw = ep.device
                hw != null && hw.vendorId == adapter.vendorId && hw.deviceId == adapter.deviceId
            }?.let { return it }
        }
        if (adapter.vendorId != 0) {
            pool.firstOrNull { ep ->
                ep.device?.vendorId == adapter.vendorId
            }?.let { return it }
        }
        return pool.firstOrNull { ep ->
            val v = ep.device?.vendor.orEmpty()
            v.contains(adapter.vendor.label, ignoreCase = true)
        }
    }

    fun resolveAdapterLabelForEpDevice(
        epDevice: OrtEpDevice,
        detectedGpus: List<DetectedGpuAdapter>
    ): String {
        val hw = epDevice.device
        if (hw != null) {
            val matched = detectedGpus.firstOrNull {
                it.vendorId == hw.vendorId && it.deviceId == hw.deviceId && hw.vendorId != 0
            } ?: detectedGpus.firstOrNull {
                it.vendorId == hw.vendorId && hw.vendorId != 0
            }
            if (matched != null) return matched.shortName()
            val metaDesc = hw.metadata?.get("description")
                ?: hw.metadata?.get("name")
                ?: hw.vendor?.takeIf { it.isNotBlank() }
            if (!metaDesc.isNullOrBlank()) {
                return if (metaDesc.length <= 34) metaDesc else metaDesc.take(33) + "…"
            }
        }
        return epDevice.epVendor?.takeIf { it.isNotBlank() } ?: "GPU"
    }

    fun buildProviderOptions(
        pack: DesktopGpuPluginPack,
        enableCudnn: Boolean = true
    ): Map<String, String> {
        return when (pack) {
            DesktopGpuPluginPack.WEBGPU -> mapOf(
                "storageBufferCacheMode" to "bucket",
                "powerPreference" to "high-performance",
                "validationMode" to "disabled",
                "preserveDevice" to "1"
            )
            DesktopGpuPluginPack.OPENVINO -> mapOf(
                "cache_dir" to File(DesktopPlatform.epCacheRootDir(), "openvino").apply { mkdirs() }.absolutePath
            )
            DesktopGpuPluginPack.CUDA_12, DesktopGpuPluginPack.CUDA_13 -> {
                if (enableCudnn) emptyMap() else mapOf("enable_cudnn" to "0")
            }
        }
    }
}
