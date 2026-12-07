package com.example.audio.spatial

enum class SafSpatialMode(
    val code: Int,
    val label: String,
    val shortLabel: String
) {
    BINAURAL_3D(0, "Binaural 3D", "Binaural"),
    VIRTUAL_SPEAKER(1, "Virtual Speaker", "V-Speaker"),
    SURROUND(2, "Surround Virtualization", "Surround"),
    AMBISONICS(3, "Ambisonics Scene", "Ambisonics"),
    ROOM_ACOUSTICS(4, "Room Acoustics", "Room"),
    HEAD_TRACKING(5, "Head Tracking", "Head Track"),
    SOFA(6, "SOFA HRTF", "SOFA");

    companion object {
        fun fromCode(code: Int): SafSpatialMode =
            entries.firstOrNull { it.code == code } ?: BINAURAL_3D
    }
}

enum class SafVirtualLayout(val code: Int, val label: String) {
    STEREO_2_0(0, "Stereo 2.0"),
    QUAD_4_0(1, "Quad 4.0");

    companion object {
        fun fromCode(code: Int): SafVirtualLayout =
            entries.firstOrNull { it.code == code } ?: STEREO_2_0
    }
}

enum class SafSurroundLayout(val code: Int, val label: String) {
    SURROUND_5_1(0, "5.1 Surround"),
    SURROUND_7_1(1, "7.1 Surround");

    companion object {
        fun fromCode(code: Int): SafSurroundLayout =
            entries.firstOrNull { it.code == code } ?: SURROUND_5_1
    }
}

enum class SafAmbiOrder(val order: Int, val label: String) {
    FIRST_ORDER(1, "1st Order (FOA)"),
    SECOND_ORDER(2, "2nd Order (SOA)"),
    THIRD_ORDER(3, "3rd Order (TOA)");

    companion object {
        fun fromOrder(order: Int): SafAmbiOrder =
            entries.firstOrNull { it.order == order } ?: FIRST_ORDER
    }
}

enum class SafAmbiChannelOrder(val code: Int, val label: String) {
    ACN(0, "ACN"),
    FUMA(1, "FuMa");

    companion object {
        fun fromCode(code: Int): SafAmbiChannelOrder =
            entries.firstOrNull { it.code == code } ?: ACN
    }
}

enum class SafAmbiNorm(val code: Int, val label: String) {
    N3D(0, "N3D"),
    SN3D(1, "SN3D"),
    FUMA(2, "FuMa");

    companion object {
        fun fromCode(code: Int): SafAmbiNorm =
            entries.firstOrNull { it.code == code } ?: SN3D
    }
}

data class SafSpatialConfig(
    val modeCode: Int = SafSpatialMode.BINAURAL_3D.code,
    val hrtfInterpolationEnabled: Boolean = true,
    val virtualLayoutCode: Int = SafVirtualLayout.STEREO_2_0.code,
    val virtualSpeakerBinauralOut: Boolean = true,
    val speakerAngleDeg: Float = 30.0f,
    val speakerSeparation: Float = 1.0f,
    val phantomCenterGain: Float = 1.0f,
    val surroundLayoutCode: Int = SafSurroundLayout.SURROUND_5_1.code,
    val surroundUseBinauralForStereoOut: Boolean = true,
    val surroundAllowPhysicalMultichannel: Boolean = false,
    val ambisonicsOrder: Int = 1,
    val ambisonicsChannelOrderCode: Int = SafAmbiChannelOrder.ACN.code,
    val ambisonicsNormCode: Int = SafAmbiNorm.SN3D.code,
    val ambisonicsDecodeToBinaural: Boolean = true,
    val sceneYawDeg: Float = 0.0f,
    val scenePitchDeg: Float = 0.0f,
    val sceneRollDeg: Float = 0.0f,
    val azimuthOffsetDeg: Float = 0.0f,
    val elevationOffsetDeg: Float = 0.0f,
    val sourceDistanceMeters: Float = 1.5f,
    val stereoSpread: Float = 1.0f,
    val roomEnabled: Boolean = false,
    val roomSize: Float = 0.45f,
    val roomAbsorption: Float = 0.40f,
    val roomReverbTimeSec: Float = 0.65f,
    val roomWetDryMix: Float = 0.25f,
    val headTrackingEnabled: Boolean = false,
    val customSofaDisplayName: String = ""
)

data class SofaProfileMetadata(
    val displayName: String,
    val internalFilePath: String,
    val fileSizeBytes: Long
)

data class HeadOrientationEuler(
    val yawDeg: Float = 0.0f,
    val pitchDeg: Float = 0.0f,
    val rollDeg: Float = 0.0f
)

data class SpatialRuntimeState(
    val nativeLoaded: Boolean = false,
    val telemetry: SpatialTelemetrySnapshot = SpatialTelemetrySnapshot(),
    val sofaStatus: SofaStatusSnapshot = SofaStatusSnapshot(),
    val activeSofaName: String = "",
    val isSensorAvailable: Boolean = false,
    val isTrackingActive: Boolean = false,
    val headOrientation: HeadOrientationEuler = HeadOrientationEuler(),
    val isLoadingSofa: Boolean = false,
    val sofaImportError: String = "",
    val sofaFileSizeBytes: Long = 0L
)
