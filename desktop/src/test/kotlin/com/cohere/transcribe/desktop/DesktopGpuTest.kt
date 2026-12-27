package com.cohere.transcribe.desktop

import com.cohere.transcribe.core.ResolvedUiLanguage
import com.cohere.transcribe.desktop.data.DesktopPreferences
import com.cohere.transcribe.desktop.gpu.DesktopGpuPluginDownloadManager
import com.cohere.transcribe.desktop.gpu.DesktopGpuPluginPack
import com.cohere.transcribe.desktop.gpu.DesktopGpuRuntimeManager
import com.cohere.transcribe.desktop.gpu.GpuVendor
import com.cohere.transcribe.desktop.model.DesktopExecutionProvider
import com.cohere.transcribe.desktop.model.DesktopModelVariant
import com.cohere.transcribe.desktop.model.description
import com.cohere.transcribe.desktop.model.displayName
import com.cohere.transcribe.desktop.model.subtitle
import com.cohere.transcribe.desktop.platform.DesktopOs
import com.cohere.transcribe.desktop.platform.DesktopPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DesktopGpuTest {

    @Test
    fun parseDxgiGpuJsonAndRankAdapters() {
        val sampleJson = """
            {
              "gpus": [
                {"index": 0, "name": "Microsoft Basic Render Driver", "vendor": "Microsoft", "vendorId": 5140, "deviceId": 140, "dedicatedVramMb": 0, "sharedMemoryMb": 8192, "isSoftware": true},
                {"index": 1, "name": "Intel(R) UHD Graphics 770", "vendor": "Intel", "vendorId": 32902, "deviceId": 42880, "dedicatedVramMb": 128, "sharedMemoryMb": 16000, "isSoftware": false},
                {"index": 2, "name": "NVIDIA GeForce RTX 4070", "vendor": "NVIDIA", "vendorId": 4318, "deviceId": 10118, "dedicatedVramMb": 8192, "sharedMemoryMb": 16000, "isSoftware": false},
                {"index": 3, "name": "AMD Radeon RX 7800 XT", "vendor": "AMD", "vendorId": 4098, "deviceId": 29822, "dedicatedVramMb": 16384, "sharedMemoryMb": 16000, "isSoftware": false}
              ]
            }
        """.trimIndent()

        val parsed = DesktopGpuRuntimeManager.parseDxgiGpuJson(sampleJson)
        assertEquals(4, parsed.size)

        // Ranking: AMD 16GB discrete > NVIDIA 8GB discrete > Intel iGPU > Microsoft WARP software
        assertEquals(GpuVendor.AMD, parsed[0].vendor)
        assertTrue(parsed[0].isDiscreteCandidate)
        assertEquals(GpuVendor.NVIDIA, parsed[1].vendor)
        assertTrue(parsed[1].isDiscreteCandidate)
        assertEquals(GpuVendor.INTEL, parsed[2].vendor)
        assertFalse(parsed[2].isDiscreteCandidate)
        assertFalse(parsed[2].isSoftware)
        assertEquals(GpuVendor.MICROSOFT, parsed[3].vendor)
        assertTrue(parsed[3].isSoftware)

        assertTrue(DesktopGpuRuntimeManager.parseDxgiGpuJson("").isEmpty())
        assertTrue(DesktopGpuRuntimeManager.parseDxgiGpuJson("{\"gpus\":[]}").isEmpty())
    }

    @Test
    fun executionProviderAndNanoFp32LocalizationCompleteness() {
        val tmpFile = Files.createTempFile("desktop_gpu_prefs_", ".json").toFile()
        tmpFile.delete()
        try {
            val prefs = DesktopPreferences(tmpFile)
            assertEquals(DesktopExecutionProvider.CPU, prefs.executionProvider)
            assertEquals("auto", prefs.preferredGpuAdapterKey)
            assertEquals(0, prefs.preferredCudaMajor)

            prefs.executionProvider = DesktopExecutionProvider.GPU_AUTO
            prefs.preferredGpuAdapterKey = "amd:4098:29822:3"
            prefs.preferredCudaMajor = 13

            val reloaded = DesktopPreferences(tmpFile)
            assertEquals(DesktopExecutionProvider.GPU_AUTO, reloaded.executionProvider)
            assertEquals("amd:4098:29822:3", reloaded.preferredGpuAdapterKey)
            assertEquals(13, reloaded.preferredCudaMajor)

            prefs.preferredCudaMajor = 99
            assertEquals(0, prefs.preferredCudaMajor)
        } finally {
            tmpFile.delete()
        }

        // Preserve *Zh properties and verify all 5 UI languages have non-blank labels
        for (ep in DesktopExecutionProvider.entries) {
            assertTrue("displayNameZh blank for $ep", ep.displayNameZh.isNotBlank())
            assertTrue("descriptionZh blank for $ep", ep.descriptionZh.isNotBlank())
            for (lang in ResolvedUiLanguage.entries) {
                assertTrue("displayName blank for $ep / $lang", ep.displayName(lang).isNotBlank())
                assertTrue("description blank for $ep / $lang", ep.description(lang).isNotBlank())
            }
        }

        val fp32 = DesktopModelVariant.COHERE_2_NANO_FP32
        assertTrue(fp32.displayNameZh.isNotBlank())
        assertTrue(fp32.subtitleZh.isNotBlank())
        assertEquals(3, fp32.files.size)
        for (lang in ResolvedUiLanguage.entries) {
            assertTrue(fp32.displayName(lang).isNotBlank())
            assertTrue(fp32.subtitle(lang).isNotBlank())
        }
    }

    @Test
    fun zipExtractionRejectsPathTraversalAndExtractsRelativeTree() {
        val tmpRoot = Files.createTempDirectory("gpu_zip_test_").toFile()
        try {
            val zipFile = File(tmpRoot, "test.nupkg")
            val destDir = File(tmpRoot, "extracted")
            ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                fun addEntry(name: String, content: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                addEntry("runtimes/win-x64/native/onnxruntime_providers_webgpu.dll", "webgpu")
                addEntry("runtimes/win-x64/native/D3D12/D3D12Core.dll", "d3d12core")
                addEntry("runtimes/win-arm64/native/skip.dll", "arm64")
                addEntry("runtimes/win-x64/native/../../evil.dll", "traversal")
            }

            val count = DesktopGpuPluginDownloadManager.extractArchiveSafely(
                zipFile = zipFile,
                destDir = destDir,
                stripPrefix = "runtimes/win-x64/native/"
            )
            assertEquals(2, count)
            assertTrue(File(destDir, "onnxruntime_providers_webgpu.dll").isFile)
            assertTrue(File(destDir, "D3D12/D3D12Core.dll").isFile)
            assertFalse(File(destDir, "skip.dll").exists())
            assertFalse(File(tmpRoot, "evil.dll").exists())
        } finally {
            tmpRoot.deleteRecursively()
        }
    }

    @Test
    fun windowsLiveDxgiAndWebGpuPluginRegistrationSmokeTest() {
        if (DesktopPlatform.currentOs != DesktopOs.WINDOWS) {
            return
        }
        val gpus = DesktopGpuRuntimeManager.detectHostGpus(forceRefresh = true)
        assertTrue("Expected DXGI --list-gpus to report at least 1 adapter on Windows", gpus.isNotEmpty())
        println("[DesktopGpuTest] Detected Windows GPUs: ${gpus.map { it.displayLabel() }}")

        val bundled = DesktopGpuRuntimeManager.isPluginBundled(DesktopGpuPluginPack.WEBGPU)
        assertTrue("Expected WebGPU Plugin EP 0.6.0 to be staged in desktop/appResources/windows-x64/ort-ep/webgpu", bundled)

        val regResult = DesktopGpuRuntimeManager.ensurePluginRegistered(DesktopGpuPluginPack.WEBGPU)
        assertTrue(
            "Expected WebGPU Plugin EP 0.6.0 to register cleanly against ORT 1.32.0: ${regResult.exceptionOrNull()?.message}",
            regResult.isSuccess
        )
        val devices = regResult.getOrThrow()
        println("[DesktopGpuTest] WebGPU ORT devices (${devices.size}): ${devices.map { "${it.epName} / ${it.device?.type} / ${it.device?.vendor} (${it.device?.vendorId})" }}")
    }
}
