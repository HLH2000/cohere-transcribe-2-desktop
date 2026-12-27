package com.cohere.transcribe.desktop.platform

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtProvider
import java.io.File
import java.util.Locale

enum class DesktopOs(val displayNameZh: String) {
    WINDOWS("Windows"),
    MACOS("macOS"),
    LINUX("Linux")
}

object DesktopPlatform {
    val currentOs: DesktopOs by lazy {
        val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
        when {
            osName.contains("win") -> DesktopOs.WINDOWS
            osName.contains("mac") || osName.contains("darwin") -> DesktopOs.MACOS
            else -> DesktopOs.LINUX
        }
    }

    val osArch: String by lazy {
        System.getProperty("os.arch").orEmpty().lowercase(Locale.ROOT)
    }

    val cpuCores: Int by lazy {
        Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    }

    val currentPid: Long by lazy {
        runCatching { ProcessHandle.current().pid() }.getOrDefault(-1L)
    }

    val availableOrtProviders: Set<OrtProvider> by lazy {
        runCatching { OrtEnvironment.getAvailableProviders().toSet() }.getOrDefault(setOf(OrtProvider.CPU))
    }

    val appDataDir: File by lazy {
        val home = System.getProperty("user.home").orEmpty()
        val dir = when (currentOs) {
            DesktopOs.WINDOWS -> {
                val localAppData = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                    ?: "$home\\AppData\\Local"
                File(localAppData, "CohereTranscribe2")
            }
            DesktopOs.MACOS -> File(home, "Library/Application Support/CohereTranscribe2")
            DesktopOs.LINUX -> {
                val xdg = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() }
                    ?: "$home/.local/share"
                File(xdg, "CohereTranscribe2")
            }
        }
        dir.apply { mkdirs() }
    }

    fun modelsRootDir(): File = File(appDataDir, "models").apply { mkdirs() }
    fun translationModelsRootDir(): File = File(appDataDir, "translation-models").apply { mkdirs() }
    fun ggufModelsRootDir(): File = File(appDataDir, "gguf-models").apply { mkdirs() }
    fun ct2ModelsRootDir(): File = File(appDataDir, "ct2-models").apply { mkdirs() }
    fun embeddedRuntimeRootDir(): File = File(appDataDir, "runtimes").apply { mkdirs() }
    fun vadDir(): File = File(appDataDir, "vad").apply { mkdirs() }
    fun epPluginsRootDir(): File = File(appDataDir, "ep-plugins").apply { mkdirs() }
    fun epCacheRootDir(): File = File(appDataDir, "ep-cache").apply { mkdirs() }

    /**
     * Locates the embedded zero-Ollama `llama-server` binary (Vulkan on Windows, Metal on macOS).
     */
    fun locateLlamaServerBinary(): File? {
        val binName = if (currentOs == DesktopOs.WINDOWS) "llama-server.exe" else "llama-server"
        return locateBundledSubBinary("llama", binName)
    }

    /**
     * Locates the embedded native C++ `cohere-ct2-worker` binary for CTranslate2 (M2M100 / OPUS-MT-tc-big).
     */
    fun locateCt2WorkerBinary(): File? {
        val binName = if (currentOs == DesktopOs.WINDOWS) "cohere-ct2-worker.exe" else "cohere-ct2-worker"
        return locateBundledSubBinary("ct2", binName)
    }

    private fun locateBundledSubBinary(subDir: String, binaryName: String): File? {
        val appResDir = System.getProperty("compose.application.resources.dir")
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)

        val jarDir = runCatching {
            val uri = DesktopPlatform::class.java.protectionDomain?.codeSource?.location?.toURI()
            if (uri != null) File(uri).let { if (it.isFile) it.parentFile else it } else null
        }.getOrNull()

        val cwd = File(System.getProperty("user.dir").orEmpty())
        val osArchFolder = when (currentOs) {
            DesktopOs.WINDOWS -> "windows-x64"
            DesktopOs.MACOS -> "macos-arm64"
            DesktopOs.LINUX -> "linux-x64"
        }

        val candidates = listOfNotNull(
            appResDir?.let { File(it, "$subDir/$binaryName") },
            jarDir?.let { File(it, "$subDir/$binaryName") },
            jarDir?.let { File(it, "resources/$subDir/$binaryName") },
            jarDir?.parentFile?.let { File(it, "$subDir/$binaryName") },
            jarDir?.parentFile?.let { File(it, "resources/$subDir/$binaryName") },
            jarDir?.parentFile?.let { File(it, "Resources/$subDir/$binaryName") },
            File(cwd, "$subDir/$binaryName"),
            File(cwd, "desktop/appResources/$osArchFolder/$subDir/$binaryName"),
            File(cwd, "appResources/$osArchFolder/$subDir/$binaryName"),
            File(embeddedRuntimeRootDir(), "$subDir/$binaryName")
        )
        return candidates.firstOrNull { f ->
            if (!f.isFile || f.length() <= 0L) return@firstOrNull false
            if (currentOs != DesktopOs.WINDOWS && !f.canExecute()) {
                runCatching { f.setExecutable(true) }
            }
            currentOs == DesktopOs.WINDOWS || f.canExecute()
        }
    }

    /**
     * Locates a bundled ONNX Runtime Plugin EP directory (`ort-ep/<subDir>`) staged in app resources.
     */
    fun locateBundledOrtEpDir(subDir: String): File? {
        if (subDir.isBlank()) return null
        val appResDir = System.getProperty("compose.application.resources.dir")
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)

        val jarDir = runCatching {
            val uri = DesktopPlatform::class.java.protectionDomain?.codeSource?.location?.toURI()
            if (uri != null) File(uri).let { if (it.isFile) it.parentFile else it } else null
        }.getOrNull()

        val cwd = File(System.getProperty("user.dir").orEmpty())
        val candidates = listOfNotNull(
            appResDir?.let { File(it, "ort-ep/$subDir") },
            jarDir?.let { File(it, "ort-ep/$subDir") },
            jarDir?.let { File(it, "resources/ort-ep/$subDir") },
            jarDir?.parentFile?.let { File(it, "ort-ep/$subDir") },
            jarDir?.parentFile?.let { File(it, "resources/ort-ep/$subDir") },
            jarDir?.parentFile?.let { File(it, "Resources/ort-ep/$subDir") },
            File(cwd, "ort-ep/$subDir"),
            File(cwd, "desktop/appResources/windows-x64/ort-ep/$subDir"),
            File(cwd, "appResources/windows-x64/ort-ep/$subDir")
        )
        return candidates.firstOrNull { dir ->
            dir.isDirectory && dir.listFiles()?.any { it.isFile && it.name.endsWith(".dll", ignoreCase = true) } == true
        }
    }

    /**
     * Locates the platform native audio helper binary (`cohere-win-audio.exe` or `cohere-mac-audio`).
     * Checks `COHERE_HELPER_PATH` env var, next to running JAR, working dir, and repo dev locations.
     */
    fun locateNativeAudioHelper(): File? {
        val helperName = when (currentOs) {
            DesktopOs.WINDOWS -> "cohere-win-audio.exe"
            DesktopOs.MACOS -> "cohere-mac-audio"
            DesktopOs.LINUX -> return null
        }

        val envOverride = System.getenv("COHERE_HELPER_PATH")?.takeIf { it.isNotBlank() }
        if (envOverride != null) {
            val f = File(envOverride)
            if (f.isFile) {
                if (currentOs != DesktopOs.WINDOWS && !f.canExecute()) {
                    runCatching { f.setExecutable(true) }
                }
                if (currentOs == DesktopOs.WINDOWS || f.canExecute()) {
                    return f
                }
            }
        }

        val appResDir = System.getProperty("compose.application.resources.dir")
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)

        val jarDir = runCatching {
            val uri = DesktopPlatform::class.java.protectionDomain?.codeSource?.location?.toURI()
            if (uri != null) File(uri).let { if (it.isFile) it.parentFile else it } else null
        }.getOrNull()

        val cwd = File(System.getProperty("user.dir").orEmpty())
        val subPath = when (currentOs) {
            DesktopOs.WINDOWS -> "native/windows/$helperName"
            DesktopOs.MACOS -> "native/macos/CohereMacAudio/.build/release/$helperName"
            DesktopOs.LINUX -> ""
        }
        val appResourcesSubPath = when (currentOs) {
            DesktopOs.WINDOWS -> "appResources/windows-x64/$helperName"
            DesktopOs.MACOS -> "appResources/macos-arm64/$helperName"
            DesktopOs.LINUX -> ""
        }

        val candidates = listOfNotNull(
            appResDir?.let { File(it, helperName) },
            appResDir?.let { File(it, "native/$helperName") },
            jarDir?.let { File(it, "native/$helperName") },
            jarDir?.let { File(it, "resources/$helperName") },
            jarDir?.let { File(it, helperName) },
            jarDir?.parentFile?.let { File(it, "resources/$helperName") },
            jarDir?.let { File(it.parentFile, "native/$helperName") },
            jarDir?.let { File(it.parentFile, "Resources/native/$helperName") },
            File(cwd, "native/$helperName"),
            File(cwd, helperName),
            appResourcesSubPath.takeIf { it.isNotEmpty() }?.let { File(cwd, "desktop/$it") },
            appResourcesSubPath.takeIf { it.isNotEmpty() }?.let { File(cwd, it) },
            File(cwd, "desktop/$subPath"),
            File(cwd, subPath)
        )
        return candidates.firstOrNull { f ->
            if (!f.isFile) return@firstOrNull false
            if (currentOs != DesktopOs.WINDOWS && !f.canExecute()) {
                runCatching { f.setExecutable(true) }
            }
            currentOs == DesktopOs.WINDOWS || f.canExecute()
        }
    }

    fun isCommandAvailable(cmd: String): Boolean {
        val pathEnv = System.getenv("PATH").orEmpty()
        val exts = if (currentOs == DesktopOs.WINDOWS) listOf(".exe", ".bat", ".cmd", "") else listOf("")
        return pathEnv.split(File.pathSeparatorChar).any { dir ->
            if (dir.isBlank()) return@any false
            exts.any { ext ->
                val f = File(dir, cmd + ext)
                f.isFile && (currentOs == DesktopOs.WINDOWS || f.canExecute())
            }
        }
    }

    fun silenceWarningText(): String = when (currentOs) {
        DesktopOs.WINDOWS -> "無系統內錄訊號（請確認預設播放裝置或 DRM 限制）• 點此切麥克風"
        DesktopOs.MACOS -> "無系統音訊（請至「系統設定 → 隱私權 → 螢幕與系統音訊錄製」授權）• 點此切麥克風"
        DesktopOs.LINUX -> "Linux 目前僅支援麥克風與影音檔轉錄 • 點此切麥克風"
    }

    fun silenceWarningText(strings: com.cohere.transcribe.core.AppStrings): String = when (currentOs) {
        DesktopOs.WINDOWS -> strings.drmSilenceWarningWin
        DesktopOs.MACOS -> strings.drmSilenceWarningMac
        DesktopOs.LINUX -> strings.drmSilenceWarningWin
    }
}
