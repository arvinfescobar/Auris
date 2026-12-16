package com.example.audio.spatial

import android.util.Log

/**
 * Low-latency JNI bridge to the native Spatial Audio Framework (SAF v1.3.4) +
 * Eigen 3.4.0 spatial DSP engine bundled inside `libcinencci_aaudio.so`.
 */
class NativeSpatialEngine {

    private var nativeHandle: Long = 0L
    private val sofaLock = Any()

    @Volatile
    private var disposed: Boolean = false

    val isAvailable: Boolean
        get() = isLibraryLoaded && nativeHandle != 0L && !disposed

    init {
        if (isLibraryLoaded) {
            nativeHandle = runCatching { nativeCreateSpatialEngine() }
                .onFailure { Log.e(TAG, "Failed to create native spatial engine", it) }
                .getOrDefault(0L)
        }
    }

    @Synchronized
    fun configure(
        enabled: Boolean,
        mode: Int,
        sampleRate: Int,
        inputChannels: Int,
        outputChannels: Int,
        hrtfInterpolationEnabled: Boolean,
        virtualLayout: Int,
        virtualSpeakerBinauralOut: Boolean,
        surroundLayout: Int,
        surroundUseBinauralForStereoOut: Boolean,
        surroundAllowPhysicalMultichannel: Boolean,
        ambisonicsOrder: Int,
        ambisonicsChannelOrder: Int,
        ambisonicsNorm: Int,
        ambisonicsDecodeToBinaural: Boolean,
        roomEnabled: Boolean,
        headTrackingEnabled: Boolean,
        azimuthOffsetDeg: Float,
        elevationOffsetDeg: Float,
        sourceDistanceMeters: Float,
        stereoSpread: Float,
        speakerAngleDeg: Float,
        speakerSeparation: Float,
        phantomCenterGain: Float,
        sceneYawDeg: Float,
        scenePitchDeg: Float,
        sceneRollDeg: Float,
        roomSize: Float,
        roomAbsorption: Float,
        roomReverbTimeSec: Float,
        roomWetDryMix: Float
    ): Boolean {
        if (!isAvailable) return false
        val flags = (if (roomEnabled) 0x1 else 0) or (if (headTrackingEnabled) 0x2 else 0)
        val intParams = intArrayOf(
            if (enabled) 1 else 0,
            mode,
            sampleRate,
            inputChannels,
            outputChannels,
            if (hrtfInterpolationEnabled) 1 else 0,
            virtualLayout,
            if (virtualSpeakerBinauralOut) 1 else 0,
            surroundLayout,
            if (surroundUseBinauralForStereoOut) 1 else 0,
            if (surroundAllowPhysicalMultichannel) 1 else 0,
            ambisonicsOrder,
            ambisonicsChannelOrder,
            ambisonicsNorm,
            if (ambisonicsDecodeToBinaural) 1 else 0,
            flags
        )
        val floatParams = floatArrayOf(
            azimuthOffsetDeg,
            elevationOffsetDeg,
            sourceDistanceMeters,
            stereoSpread,
            speakerAngleDeg,
            speakerSeparation,
            phantomCenterGain,
            sceneYawDeg,
            scenePitchDeg,
            sceneRollDeg,
            roomSize,
            roomAbsorption,
            roomReverbTimeSec,
            roomWetDryMix
        )
        return nativeConfigureSpatial(nativeHandle, intParams, floatParams)
    }

    fun loadSofaFile(filePath: String): Boolean {
        if (!isAvailable) return false
        return synchronized(sofaLock) {
            if (!isAvailable) return false
            nativeLoadSofa(nativeHandle, filePath)
        }
    }

    fun clearCustomSofa() {
        if (!isAvailable) return
        synchronized(sofaLock) {
            if (isAvailable) {
                nativeClearSofa(nativeHandle)
            }
        }
    }

    fun getSofaStatus(): Triple<IntArray, String, String>? {
        if (!isAvailable) return null
        val outInts = IntArray(6)
        val packed = nativeGetSofaStatus(nativeHandle, outInts)
        val parts = packed.split('|', limit = 3)
        val title = parts.getOrElse(0) { "" }
        val db = parts.getOrElse(1) { "" }
        val err = parts.getOrElse(2) { "" }
        return Triple(outInts, "$title|$db", err)
    }

    fun getSofaStatusDetailed(): SofaStatusSnapshot {
        if (!isAvailable) {
            return SofaStatusSnapshot(
                isCustomLoaded = false,
                isValid = false,
                numMeasurements = 0,
                numReceivers = 2,
                irLength = 0,
                sampleRate = 48000,
                title = "",
                databaseName = "",
                errorMessage = "Native spatial engine unavailable"
            )
        }
        val outInts = IntArray(6)
        val packed = nativeGetSofaStatus(nativeHandle, outInts)
        val parts = packed.split('|', limit = 3)
        return SofaStatusSnapshot(
            isCustomLoaded = outInts[0] != 0,
            isValid = outInts[1] != 0,
            numMeasurements = outInts[2],
            numReceivers = outInts[3],
            irLength = outInts[4],
            sampleRate = outInts[5],
            title = parts.getOrElse(0) { "" },
            databaseName = parts.getOrElse(1) { "" },
            errorMessage = parts.getOrElse(2) { "" }
        )
    }

    fun getTelemetry(): SpatialTelemetrySnapshot {
        if (!isAvailable) {
            return SpatialTelemetrySnapshot()
        }
        val outInts = IntArray(11)
        val outFloats = FloatArray(4)
        val warning = nativeGetSpatialTelemetry(nativeHandle, outInts, outFloats)
        return SpatialTelemetrySnapshot(
            isInitialized = outInts[0] != 0,
            isActive = outInts[1] != 0,
            activeMode = outInts[2],
            sampleRate = outInts[3],
            inputChannels = outInts[4],
            outputChannels = outInts[5],
            activeOrder = outInts[6],
            usingCustomSofa = outInts[7] != 0,
            headTrackingApplied = outInts[8] != 0,
            hrirDirectionCount = outInts[9],
            hrirFilterLength = outInts[10],
            lastYawDeg = outFloats[0],
            lastPitchDeg = outFloats[1],
            lastRollDeg = outFloats[2],
            estimatedMaxItdMs = outFloats[3],
            validationWarning = warning
        )
    }

    fun setHeadOrientation(yawDeg: Float, pitchDeg: Float, rollDeg: Float) {
        if (!isAvailable) return
        nativeSetHeadOrientation(nativeHandle, yawDeg, pitchDeg, rollDeg)
    }

    fun resetState() {
        if (!isAvailable) return
        nativeResetSpatialState(nativeHandle)
    }

    fun processInterleaved(
        inputInterleaved: FloatArray,
        numInputFrames: Int,
        outputInterleaved: FloatArray,
        maxOutputFrames: Int
    ): Int {
        if (!isAvailable || numInputFrames <= 0 || maxOutputFrames <= 0) return 0
        return nativeProcessSpatialInterleaved(
            nativeHandle,
            inputInterleaved,
            numInputFrames,
            outputInterleaved,
            maxOutputFrames
        )
    }

    @Synchronized
    fun release() {
        if (!disposed && nativeHandle != 0L) {
            val h = nativeHandle
            nativeHandle = 0L
            disposed = true
            nativeDestroySpatialEngine(h)
        }
    }

    private external fun nativeCreateSpatialEngine(): Long
    private external fun nativeDestroySpatialEngine(handle: Long)
    private external fun nativeConfigureSpatial(handle: Long, intParams: IntArray, floatParams: FloatArray): Boolean
    private external fun nativeLoadSofa(handle: Long, filePath: String): Boolean
    private external fun nativeClearSofa(handle: Long)
    private external fun nativeGetSofaStatus(handle: Long, outInts: IntArray): String
    private external fun nativeGetSpatialTelemetry(handle: Long, outInts: IntArray, outFloats: FloatArray): String
    private external fun nativeSetHeadOrientation(handle: Long, yawDeg: Float, pitchDeg: Float, rollDeg: Float)
    private external fun nativeResetSpatialState(handle: Long)
    private external fun nativeProcessSpatialInterleaved(
        handle: Long,
        inputInterleaved: FloatArray,
        numInputFrames: Int,
        outputInterleaved: FloatArray,
        maxOutputFrames: Int
    ): Int

    companion object {
        private const val TAG = "NativeSpatialEngine"

        @Volatile
        var isLibraryLoaded: Boolean = false
            private set

        init {
            isLibraryLoaded = runCatching {
                System.loadLibrary("cinencci_aaudio")
                true
            }.onFailure { err ->
                runCatching { Log.w(TAG, "libcinencci_aaudio could not be loaded: ${err.message}") }
            }.getOrDefault(false)
        }
    }
}

data class SofaStatusSnapshot(
    val isCustomLoaded: Boolean = false,
    val isValid: Boolean = true,
    val numMeasurements: Int = 0,
    val numReceivers: Int = 2,
    val irLength: Int = 0,
    val sampleRate: Int = 48000,
    val title: String = "",
    val databaseName: String = "",
    val errorMessage: String = ""
)

data class SpatialTelemetrySnapshot(
    val isInitialized: Boolean = false,
    val isActive: Boolean = false,
    val activeMode: Int = 0,
    val sampleRate: Int = 48000,
    val inputChannels: Int = 2,
    val outputChannels: Int = 2,
    val activeOrder: Int = 0,
    val usingCustomSofa: Boolean = false,
    val headTrackingApplied: Boolean = false,
    val hrirDirectionCount: Int = 0,
    val hrirFilterLength: Int = 0,
    val lastYawDeg: Float = 0.0f,
    val lastPitchDeg: Float = 0.0f,
    val lastRollDeg: Float = 0.0f,
    val estimatedMaxItdMs: Float = 0.65f,
    val validationWarning: String = ""
)
