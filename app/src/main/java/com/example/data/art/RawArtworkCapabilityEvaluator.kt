package com.example.data.art

import android.app.ActivityManager
import android.content.Context
import android.os.Build

data class RawArtworkCapabilityReport(
    val isSupported: Boolean,
    val reason: String,
    val tierLabel: String,
    val maxRecommendedPx: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val cpuCores: Int,
    val is64Bit: Boolean
)

/**
 * Evaluates whether the host device can safely decode and render high-resolution Raw Cover Art
 * without risking OOMs, UI frame drops, or audio buffer underruns during Hi-Res / FIR DSP playback.
 */
object RawArtworkCapabilityEvaluator {

    private const val MIN_TOTAL_RAM_MB = 3500L
    private const val MIN_AVAIL_RAM_MB = 450L
    private const val MIN_HEAP_MB = 224L
    private const val MIN_CPU_CORES = 4

    fun evaluate(
        context: Context,
        heavyDspActive: Boolean = false
    ): RawArtworkCapabilityReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val hasMemInfo = if (am != null) {
            am.getMemoryInfo(memInfo)
            true
        } else false

        val totalRamMb = if (hasMemInfo) (memInfo.totalMem / (1024L * 1024L)) else 0L
        val availRamMb = if (hasMemInfo) (memInfo.availMem / (1024L * 1024L)) else 0L
        val isLowRamDevice = am?.isLowRamDevice ?: true
        val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

        return evaluate(
            totalRamMb = totalRamMb,
            availRamMb = availRamMb,
            isLowRamDevice = isLowRamDevice,
            cpuCores = cpuCores,
            is64Bit = is64Bit,
            maxHeapMb = maxHeapMb,
            heavyDspActive = heavyDspActive
        )
    }

    fun evaluate(
        totalRamMb: Long,
        availRamMb: Long,
        isLowRamDevice: Boolean,
        cpuCores: Int,
        is64Bit: Boolean,
        maxHeapMb: Long,
        heavyDspActive: Boolean = false
    ): RawArtworkCapabilityReport {
        if (isLowRamDevice) {
            return RawArtworkCapabilityReport(
                isSupported = false,
                reason = "Blocked: Android low-RAM device profile detected. Downsampled art stays forced to protect audio playback.",
                tierLabel = "Blocked (Low-RAM)",
                maxRecommendedPx = 512,
                totalRamMb = totalRamMb,
                availableRamMb = availRamMb,
                cpuCores = cpuCores,
                is64Bit = is64Bit
            )
        }
        if (!is64Bit) {
            return RawArtworkCapabilityReport(
                isSupported = false,
                reason = "Blocked: 32-bit ABI address space limits large bitmap decoding safely.",
                tierLabel = "Blocked (32-bit)",
                maxRecommendedPx = 512,
                totalRamMb = totalRamMb,
                availableRamMb = availRamMb,
                cpuCores = cpuCores,
                is64Bit = false
            )
        }
        if (totalRamMb in 1 until MIN_TOTAL_RAM_MB || maxHeapMb in 1 until MIN_HEAP_MB) {
            return RawArtworkCapabilityReport(
                isSupported = false,
                reason = "Blocked: Requires >= 3.5 GB system RAM and >= 224 MB app heap (detected ${totalRamMb} MB RAM / ${maxHeapMb} MB heap).",
                tierLabel = "Blocked (Insufficient RAM)",
                maxRecommendedPx = 512,
                totalRamMb = totalRamMb,
                availableRamMb = availRamMb,
                cpuCores = cpuCores,
                is64Bit = true
            )
        }
        if (cpuCores < MIN_CPU_CORES) {
            return RawArtworkCapabilityReport(
                isSupported = false,
                reason = "Blocked: Requires >= 4 CPU cores so full-resolution decode cannot stall audio threads (detected $cpuCores).",
                tierLabel = "Blocked (Low CPU)",
                maxRecommendedPx = 512,
                totalRamMb = totalRamMb,
                availableRamMb = availRamMb,
                cpuCores = cpuCores,
                is64Bit = true
            )
        }
        if (availRamMb in 1 until MIN_AVAIL_RAM_MB) {
            return RawArtworkCapabilityReport(
                isSupported = false,
                reason = "Blocked: Free system memory is low (${availRamMb} MB). Keep optimized artwork to preserve uninterrupted playback.",
                tierLabel = "Deferred (Memory Pressure)",
                maxRecommendedPx = 512,
                totalRamMb = totalRamMb,
                availableRamMb = availRamMb,
                cpuCores = cpuCores,
                is64Bit = true
            )
        }

        val recommendedPx = when {
            heavyDspActive -> 1024
            totalRamMb >= 7500L && availRamMb >= 1400L && cpuCores >= 6 -> 2048
            else -> 1440
        }
        val tier = when {
            heavyDspActive -> "Capable (DSP-Balanced ${recommendedPx}px max)"
            recommendedPx >= 2048 -> "Capable (Full-Res ${recommendedPx}px max)"
            else -> "Capable (High-Res ${recommendedPx}px max)"
        }
        val reason = if (heavyDspActive) {
            "Capable (${totalRamMb} MB RAM, $cpuCores cores). Capped at ${recommendedPx}px while heavy DSP runs to keep audio priority."
        } else {
            "Capable (${totalRamMb} MB RAM, $cpuCores cores, 64-bit). Will automatically downscale under memory pressure to protect audio."
        }

        return RawArtworkCapabilityReport(
            isSupported = true,
            reason = reason,
            tierLabel = tier,
            maxRecommendedPx = recommendedPx,
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            cpuCores = cpuCores,
            is64Bit = true
        )
    }
}
