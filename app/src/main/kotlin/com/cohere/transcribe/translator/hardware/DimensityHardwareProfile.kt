package com.cohere.transcribe.translator.hardware

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File

/**
 * Hardware telemetry and tuning profile tailored for MediaTek Dimensity 9200 (MT6985, ARMv9 arm64-v8a).
 */
data class DimensityHardwareProfile(
    val deviceModel: String,
    val socModel: String,
    val hardwareName: String,
    val supportedAbis: List<String>,
    val cpuCores: Int,
    val maxCpuFreqGhz: Float,
    val totalRamGb: Double,
    val availableRamGb: Double,
    val androidVersion: String,
    val sdkInt: Int,
    val isDimensity9200Class: Boolean,
    val isArm64: Boolean,
    val recommendedThreads: Int,
    val supportsFull2BModel: Boolean,
    val recommendationZh: String
) {
    companion object {
        fun inspect(context: Context): DimensityHardwareProfile {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memInfo)

            val totalRamGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
            val availRamGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)

            val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.orEmpty().ifBlank { Build.HARDWARE.orEmpty() }
            } else {
                Build.HARDWARE.orEmpty()
            }
            val hardware = Build.HARDWARE.orEmpty()
            val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
            val isArm64 = abis.contains("arm64-v8a")
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val maxFreqGhz = readMaxCpuFreqGhz(cores)

            val socUpper = "$soc $hardware".uppercase()
            val isDimensity9200 = socUpper.contains("MT6985") ||
                socUpper.contains("DIMENSITY 9200") ||
                socUpper.contains("DIMENSITY 9300") ||
                socUpper.contains("MT6989") ||
                socUpper.contains("MT6991")

            // Dimensity 9200 has 1x Cortex-X3 + 3x Cortex-A715 performance cores + 4x A510 efficiency cores.
            // Using 4 intra-op threads keeps work on the 4 prime/performance cores and minimizes thread sync overhead.
            val recommendedThreads = when {
                isDimensity9200 -> 4
                cores >= 8 -> 4
                cores >= 6 -> 4
                else -> (cores / 2).coerceAtLeast(1)
            }

            // Full 2.1B INT8 needs ~2.91 GB disk and ~3.4–4.2 GB runtime RAM headroom.
            val supportsFull2B = totalRamGb >= 10.5
            val recommendation = when {
                isDimensity9200 && supportsFull2B ->
                    "偵測到天璣 9200 / 旗艦級 ARMv9 平台，建議 4 執行緒（1×X3 + 3×A715 大核），可使用 Nano（極速省電）或完整版 2B（最高精準度）。"
                isDimensity9200 ->
                    "偵測到天璣 9200 平台，建議使用 4 執行緒搭配 Nano 450M INT8 模型以獲得最佳速度與記憶體表現。"
                supportsFull2B ->
                    "裝置記憶體充足（%.1f GB），建議 4 執行緒；支援 Nano 450M 與完整版 2B INT8 模型。".format(totalRamGb)
                else ->
                    "裝置記憶體為 %.1f GB，建議優先使用 Cohere Transcribe 2.0 Nano INT8 模型。".format(totalRamGb)
            }

            return DimensityHardwareProfile(
                deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
                socModel = soc.ifBlank { "未知 SoC" },
                hardwareName = hardware.ifBlank { "未知硬體" },
                supportedAbis = abis,
                cpuCores = cores,
                maxCpuFreqGhz = maxFreqGhz,
                totalRamGb = totalRamGb,
                availableRamGb = availRamGb,
                androidVersion = Build.VERSION.RELEASE ?: "",
                sdkInt = Build.VERSION.SDK_INT,
                isDimensity9200Class = isDimensity9200,
                isArm64 = isArm64,
                recommendedThreads = recommendedThreads,
                supportsFull2BModel = supportsFull2B,
                recommendationZh = recommendation
            )
        }

        private fun readMaxCpuFreqGhz(cores: Int): Float {
            var maxKhz = 0L
            for (i in 0 until cores) {
                val file = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
                val freq = runCatching {
                    if (file.canRead()) file.readText().trim().toLong() else 0L
                }.getOrDefault(0L)
                if (freq > maxKhz) maxKhz = freq
            }
            return if (maxKhz > 0L) maxKhz / 1_000_000f else 0f
        }
    }
}
