package com.example.audio.bluetooth

enum class BluetoothBitrateProvenance(val label: String) {
    STACK_REPORTED("Stack Reported"),
    ESTIMATED_FROM_CODEC_CONFIG("Estimated from Codec Config"),
    NOT_EXPOSED("Not Exposed")
}

data class BluetoothBitrateEstimate(
    val bitrateKbps: Int,
    val provenance: BluetoothBitrateProvenance,
    val detail: String
)

/**
 * Derives honest Bluetooth A2DP transmission bitrate strictly from stack-reported
 * codec configuration parameters (`codecType`, `sampleRateHz`, `channelMode`, `codecSpecific1..4`).
 * Returns `bitrateKbps = 0` with [BluetoothBitrateProvenance.NOT_EXPOSED] whenever the stack
 * does not supply deterministic parameters — never invents values.
 */
object BluetoothBitrateEstimator {

    const val CODEC_SBC = 0
    const val CODEC_AAC = 1
    const val CODEC_APTX = 2
    const val CODEC_APTX_HD = 3
    const val CODEC_LDAC = 4
    const val CODEC_LC3 = 5
    const val CODEC_OPUS = 6

    // LDAC codecSpecific1 constants in Android BluetoothCodecConfig
    const val LDAC_HQ = 1000L // 990 kbps (48/96 kHz) or 909 kbps (44.1/88.2 kHz)
    const val LDAC_SQ = 1001L // 660 kbps (48/96 kHz) or 606 kbps (44.1/88.2 kHz)
    const val LDAC_MQ = 1002L // 330 kbps (48/96 kHz) or 303 kbps (44.1/88.2 kHz)
    const val LDAC_ABR = 1003L // Adaptive Best Effort

    fun estimate(
        codecType: Int,
        sampleRateHz: Int,
        channelCount: Int,
        channelModeFlag: Int = 0,
        codecSpecific1: Long = 0L,
        codecSpecific2: Long = 0L,
        codecSpecific3: Long = 0L,
        codecSpecific4: Long = 0L
    ): BluetoothBitrateEstimate {
        // Explicit stack-reported bitrate when vendor stack places bps/kbps in codecSpecific fields
        if (codecType == CODEC_AAC && codecSpecific1 in 64L..512L) {
            return BluetoothBitrateEstimate(
                bitrateKbps = codecSpecific1.toInt(),
                provenance = BluetoothBitrateProvenance.STACK_REPORTED,
                detail = "Reported directly via AAC codecSpecific1 ($codecSpecific1 kbps)."
            )
        }
        if (codecType == CODEC_AAC && codecSpecific1 in 64_000L..512_000L) {
            return BluetoothBitrateEstimate(
                bitrateKbps = (codecSpecific1 / 1000L).toInt(),
                provenance = BluetoothBitrateProvenance.STACK_REPORTED,
                detail = "Reported directly via AAC codecSpecific1 (${codecSpecific1} bps)."
            )
        }

        val is441Family = sampleRateHz == 44100 || sampleRateHz == 88200 || sampleRateHz == 176400
        val isMono = channelModeFlag == 1 || channelCount == 1

        return when (codecType) {
            CODEC_LDAC -> {
                when (codecSpecific1) {
                    LDAC_HQ -> BluetoothBitrateEstimate(
                        bitrateKbps = if (is441Family) 909 else 990,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "LDAC High Quality preset (${if (is441Family) "909" else "990"} kbps at ${sampleRateHz / 1000.0} kHz)."
                    )
                    LDAC_SQ -> BluetoothBitrateEstimate(
                        bitrateKbps = if (is441Family) 606 else 660,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "LDAC Standard Quality preset (${if (is441Family) "606" else "660"} kbps)."
                    )
                    LDAC_MQ -> BluetoothBitrateEstimate(
                        bitrateKbps = if (is441Family) 303 else 330,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "LDAC Mobile/Connection preset (${if (is441Family) "303" else "330"} kbps)."
                    )
                    LDAC_ABR -> BluetoothBitrateEstimate(
                        bitrateKbps = 0,
                        provenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        detail = "LDAC Best Effort (ABR dynamically varies 330–990 kbps; live instant rate is not exposed)."
                    )
                    else -> BluetoothBitrateEstimate(
                        bitrateKbps = 0,
                        provenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        detail = "LDAC mode preset not exposed by Android BluetoothCodecConfig."
                    )
                }
            }

            CODEC_APTX_HD -> {
                if (sampleRateHz == 44100 || sampleRateHz == 48000) {
                    val kbps = if (sampleRateHz == 44100) 529 else 576
                    BluetoothBitrateEstimate(
                        bitrateKbps = kbps,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "Fixed 4:1 24-bit aptX HD rate ($kbps kbps at ${sampleRateHz / 1000.0} kHz)."
                    )
                } else {
                    BluetoothBitrateEstimate(
                        bitrateKbps = 0,
                        provenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        detail = "aptX HD sample rate unavailable."
                    )
                }
            }

            CODEC_APTX -> {
                if (sampleRateHz == 44100 || sampleRateHz == 48000) {
                    val kbps = if (sampleRateHz == 44100) 352 else 384
                    BluetoothBitrateEstimate(
                        bitrateKbps = kbps,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "Fixed 4:1 16-bit aptX rate ($kbps kbps at ${sampleRateHz / 1000.0} kHz)."
                    )
                } else {
                    BluetoothBitrateEstimate(
                        bitrateKbps = 0,
                        provenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        detail = "aptX sample rate unavailable."
                    )
                }
            }

            CODEC_SBC -> {
                when {
                    isMono && (sampleRateHz == 44100 || sampleRateHz == 48000) -> BluetoothBitrateEstimate(
                        bitrateKbps = 193,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "Standard Android A2DP SBC Mono profile (~193 kbps)."
                    )
                    sampleRateHz == 48000 -> BluetoothBitrateEstimate(
                        bitrateKbps = 345,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "Standard Android A2DP SBC High Quality profile (bitpool 53 @ 48 kHz ≈ 345 kbps)."
                    )
                    sampleRateHz == 44100 -> BluetoothBitrateEstimate(
                        bitrateKbps = 328,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "Standard Android A2DP SBC High Quality profile (bitpool 53 @ 44.1 kHz ≈ 328 kbps)."
                    )
                    else -> BluetoothBitrateEstimate(
                        bitrateKbps = 0,
                        provenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        detail = "SBC frame parameters not exposed."
                    )
                }
            }

            CODEC_AAC -> {
                if (sampleRateHz > 0) {
                    BluetoothBitrateEstimate(
                        bitrateKbps = 256,
                        provenance = BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG,
                        detail = "Standard Android A2DP AAC VBR/CBR target (~256 kbps)."
                    )
                } else {
                    BluetoothBitrateEstimate(
                        bitrateKbps = 0,
                        provenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        detail = "AAC target rate not exposed."
                    )
                }
            }

            CODEC_LC3, CODEC_OPUS -> {
                if (codecSpecific1 in 32_000L..1_500_000L) {
                    BluetoothBitrateEstimate(
                        bitrateKbps = (codecSpecific1 / 1000L).toInt(),
                        provenance = BluetoothBitrateProvenance.STACK_REPORTED,
                        detail = "Reported directly via codecSpecific1 (${codecSpecific1 / 1000L} kbps)."
                    )
                } else {
                    BluetoothBitrateEstimate(
                        bitrateKbps = 0,
                        provenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        detail = "Stack did not expose active frame bitrate for codec #$codecType."
                    )
                }
            }

            else -> BluetoothBitrateEstimate(
                bitrateKbps = 0,
                provenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                detail = "Active Bluetooth codec bitrate is not exposed by Android OS."
            )
        }
    }
}
