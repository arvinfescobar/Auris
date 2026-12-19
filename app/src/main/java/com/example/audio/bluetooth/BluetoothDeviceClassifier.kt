package com.example.audio.bluetooth

import android.bluetooth.BluetoothClass
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.os.ParcelUuid
import java.util.Locale

/**
 * Classifies Bluetooth devices using official Android device-class codes and advertised
 * service UUIDs first, falling back to cautious ambiguous-only hints. Never infers codecs,
 * bitrates, or hardware audio specifications from device names.
 */
object BluetoothDeviceClassifier {

    private const val UUID_AUDIO_SINK = "0000110b"
    private const val UUID_HEADSET = "00001108"
    private const val UUID_HANDSFREE = "0000111e"
    private const val UUID_AVRCP_TARGET = "0000110c"
    private const val UUID_AVRCP_CONTROLLER = "0000110e"
    private const val UUID_HEADSET_HS = "00001131"
    private const val UUID_HEARING_AID_ASHA = "0000fdf0"
    private const val UUID_HEARING_ACCESS = "00001854"
    private const val UUID_LE_AUDIO_PACS = "00001850"
    private const val UUID_LE_AUDIO_ASCS = "0000184e"
    private const val UUID_LE_AUDIO_BASS = "0000184f"

    // Standard Bluetooth CoD device-class constants (kept local for JVM unit testability)
    const val MAJOR_MISC = BluetoothClass.Device.Major.MISC
    const val MAJOR_COMPUTER = BluetoothClass.Device.Major.COMPUTER
    const val MAJOR_PHONE = BluetoothClass.Device.Major.PHONE
    const val MAJOR_NETWORKING = BluetoothClass.Device.Major.NETWORKING
    const val MAJOR_AUDIO_VIDEO = BluetoothClass.Device.Major.AUDIO_VIDEO
    const val MAJOR_PERIPHERAL = BluetoothClass.Device.Major.PERIPHERAL
    const val MAJOR_IMAGING = BluetoothClass.Device.Major.IMAGING
    const val MAJOR_WEARABLE = BluetoothClass.Device.Major.WEARABLE
    const val MAJOR_TOY = BluetoothClass.Device.Major.TOY
    const val MAJOR_HEALTH = BluetoothClass.Device.Major.HEALTH
    const val MAJOR_UNCATEGORIZED = BluetoothClass.Device.Major.UNCATEGORIZED

    const val AV_WEARABLE_HEADSET = BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET
    const val AV_HANDSFREE = BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
    const val AV_LOUDSPEAKER = BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER
    const val AV_PORTABLE_AUDIO = BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO
    const val AV_CAR_AUDIO = BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO
    const val AV_HIFI_AUDIO = BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO
    const val AV_HEADPHONES = BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES
    const val AV_SET_TOP_BOX = BluetoothClass.Device.AUDIO_VIDEO_SET_TOP_BOX
    const val AV_UNCATEGORIZED = BluetoothClass.Device.AUDIO_VIDEO_UNCATEGORIZED

    fun classify(
        majorDeviceClass: Int?,
        deviceClass: Int?,
        serviceUuids: List<String> = emptyList(),
        rawDeviceName: String? = null,
        audioDeviceInfoType: Int? = null
    ): BluetoothDeviceCategory {
        // Explicit hearing-aid route from AudioDeviceInfo
        if (audioDeviceInfoType == AudioDeviceInfo.TYPE_HEARING_AID) {
            return BluetoothDeviceCategory.HEARING_AID
        }

        val normalizedUuids = serviceUuids.map { it.lowercase(Locale.US) }
        val hasHearingUuid = normalizedUuids.any {
            it.startsWith(UUID_HEARING_AID_ASHA) || it.startsWith(UUID_HEARING_ACCESS)
        }
        val hasAudioSinkUuid = normalizedUuids.any {
            it.startsWith(UUID_AUDIO_SINK) ||
                it.startsWith(UUID_LE_AUDIO_PACS) ||
                it.startsWith(UUID_LE_AUDIO_ASCS) ||
                it.startsWith(UUID_LE_AUDIO_BASS)
        }
        val hasHeadsetUuid = normalizedUuids.any {
            it.startsWith(UUID_HEADSET) ||
                it.startsWith(UUID_HANDSFREE) ||
                it.startsWith(UUID_HEADSET_HS)
        }
        val hasAvrcpUuid = normalizedUuids.any {
            it.startsWith(UUID_AVRCP_TARGET) || it.startsWith(UUID_AVRCP_CONTROLLER)
        }

        if (hasHearingUuid) {
            return BluetoothDeviceCategory.HEARING_AID
        }

        // Strict exclusion for clearly non-audio majors unless an explicit A2DP/LE Audio Sink UUID is advertised
        if (majorDeviceClass != null) {
            when (majorDeviceClass) {
                MAJOR_PHONE,
                MAJOR_COMPUTER,
                MAJOR_NETWORKING,
                MAJOR_PERIPHERAL,
                MAJOR_IMAGING,
                MAJOR_TOY,
                MAJOR_HEALTH,
                MAJOR_WEARABLE -> {
                    // Smartwatches, phones, laptops, mice, keyboards, trackers stay out of primary audio inventory
                    return BluetoothDeviceCategory.NON_AUDIO
                }
            }
        }

        // Primary classification from official Bluetooth Class of Device (AUDIO_VIDEO)
        if (deviceClass != null) {
            when (deviceClass) {
                AV_HEADPHONES -> return BluetoothDeviceCategory.HEADPHONES
                AV_WEARABLE_HEADSET, AV_HANDSFREE -> return BluetoothDeviceCategory.HEADSET
                AV_CAR_AUDIO -> return BluetoothDeviceCategory.CAR_AUDIO
                AV_LOUDSPEAKER -> {
                    return if (audioDeviceInfoType == AudioDeviceInfo.TYPE_BLE_SPEAKER) {
                        BluetoothDeviceCategory.SPEAKER
                    } else {
                        refineSpeakerSubType(rawDeviceName)
                    }
                }
                AV_HIFI_AUDIO -> return BluetoothDeviceCategory.RECEIVER
                AV_PORTABLE_AUDIO -> return refinePortableAudioSubType(rawDeviceName)
                AV_SET_TOP_BOX -> return BluetoothDeviceCategory.RECEIVER
                AV_UNCATEGORIZED -> {
                    return refineAmbiguousAudio(
                        hasAudioSinkUuid = hasAudioSinkUuid,
                        hasHeadsetUuid = hasHeadsetUuid,
                        rawDeviceName = rawDeviceName,
                        audioDeviceInfoType = audioDeviceInfoType
                    )
                }
            }
        }

        if (majorDeviceClass == MAJOR_AUDIO_VIDEO || hasAudioSinkUuid || hasHeadsetUuid || hasAvrcpUuid) {
            return refineAmbiguousAudio(
                hasAudioSinkUuid = hasAudioSinkUuid,
                hasHeadsetUuid = hasHeadsetUuid,
                rawDeviceName = rawDeviceName,
                audioDeviceInfoType = audioDeviceInfoType
            )
        }

        if (audioDeviceInfoType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            audioDeviceInfoType == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            audioDeviceInfoType == AudioDeviceInfo.TYPE_BLE_SPEAKER
        ) {
            return when (audioDeviceInfoType) {
                AudioDeviceInfo.TYPE_BLE_SPEAKER -> BluetoothDeviceCategory.SPEAKER
                AudioDeviceInfo.TYPE_BLE_HEADSET -> BluetoothDeviceCategory.HEADSET
                else -> BluetoothDeviceCategory.UNKNOWN_AUDIO
            }
        }

        // Incomplete or uncategorized device class: keep discoverable as OTHER rather than misclassifying or silently dropping
        return BluetoothDeviceCategory.OTHER
    }

    fun classifyFromBluetoothClass(
        btClass: BluetoothClass?,
        uuids: Array<ParcelUuid>? = null,
        rawDeviceName: String? = null,
        audioDeviceInfoType: Int? = null
    ): BluetoothDeviceCategory {
        val uuidStrings = uuids?.mapNotNull { it?.uuid?.toString() } ?: emptyList()
        return classify(
            majorDeviceClass = btClass?.majorDeviceClass,
            deviceClass = btClass?.deviceClass,
            serviceUuids = uuidStrings,
            rawDeviceName = rawDeviceName,
            audioDeviceInfoType = audioDeviceInfoType
        )
    }

    private fun refineSpeakerSubType(rawName: String?): BluetoothDeviceCategory {
        val lower = rawName?.lowercase(Locale.US).orEmpty()
        return when {
            lower.contains("soundbar") || lower.contains("sound bar") -> BluetoothDeviceCategory.SOUNDBAR
            else -> BluetoothDeviceCategory.SPEAKER
        }
    }

    private fun refinePortableAudioSubType(rawName: String?): BluetoothDeviceCategory {
        val lower = rawName?.lowercase(Locale.US).orEmpty()
        return when {
            lower.contains("buds") || lower.contains("earbud") || lower.contains("pods") ||
                lower.contains("tws") || lower.contains("iem") -> BluetoothDeviceCategory.EARPHONES
            lower.contains("headphone") -> BluetoothDeviceCategory.HEADPHONES
            lower.contains("speaker") -> BluetoothDeviceCategory.SPEAKER
            lower.contains("soundbar") -> BluetoothDeviceCategory.SOUNDBAR
            lower.contains("receiver") || lower.contains("dac") -> BluetoothDeviceCategory.RECEIVER
            else -> BluetoothDeviceCategory.UNKNOWN_AUDIO
        }
    }

    private fun refineAmbiguousAudio(
        hasAudioSinkUuid: Boolean,
        hasHeadsetUuid: Boolean,
        rawDeviceName: String?,
        audioDeviceInfoType: Int?
    ): BluetoothDeviceCategory {
        if (audioDeviceInfoType == AudioDeviceInfo.TYPE_BLE_SPEAKER) return BluetoothDeviceCategory.SPEAKER
        val lower = rawDeviceName?.lowercase(Locale.US).orEmpty()
        return when {
            lower.contains("soundbar") || lower.contains("sound bar") -> BluetoothDeviceCategory.SOUNDBAR
            lower.contains("car ") || lower.contains("car-") || lower.contains("carplay") ||
                lower.contains("android auto") || lower.contains("sync") && lower.contains("ford") -> BluetoothDeviceCategory.CAR_AUDIO
            lower.contains("receiver") || lower.contains("btr") || lower.contains("qudelix") -> BluetoothDeviceCategory.RECEIVER
            lower.contains("buds") || lower.contains("earbud") || lower.contains("pods") ||
                lower.contains("tws") -> BluetoothDeviceCategory.EARPHONES
            lower.contains("speaker") -> BluetoothDeviceCategory.SPEAKER
            lower.contains("headphone") -> BluetoothDeviceCategory.HEADPHONES
            hasHeadsetUuid && !hasAudioSinkUuid -> BluetoothDeviceCategory.HEADSET
            hasAudioSinkUuid -> BluetoothDeviceCategory.UNKNOWN_AUDIO
            else -> BluetoothDeviceCategory.UNKNOWN_AUDIO
        }
    }

    fun buildProfileSummary(
        serviceUuids: List<String>,
        isA2dpConnected: Boolean,
        isBleAudio: Boolean = false
    ): String {
        val normalized = serviceUuids.map { it.lowercase(Locale.US) }
        val labels = mutableListOf<String>()
        if (isA2dpConnected || normalized.any { it.startsWith(UUID_AUDIO_SINK) }) labels += "A2DP"
        if (normalized.any { it.startsWith(UUID_AVRCP_TARGET) || it.startsWith(UUID_AVRCP_CONTROLLER) }) labels += "AVRCP"
        if (normalized.any { it.startsWith(UUID_HANDSFREE) }) labels += "HFP"
        if (normalized.any { it.startsWith(UUID_HEADSET) || it.startsWith(UUID_HEADSET_HS) }) labels += "HSP"
        if (isBleAudio || normalized.any { it.startsWith(UUID_LE_AUDIO_PACS) || it.startsWith(UUID_LE_AUDIO_ASCS) }) labels += "LE Audio"
        if (normalized.any { it.startsWith(UUID_HEARING_AID_ASHA) || it.startsWith(UUID_HEARING_ACCESS) }) labels += "Hearing Aid"
        return if (labels.isEmpty()) "Profile Not Exposed" else labels.distinct().joinToString(" · ")
    }

    fun formatPcmEncodings(encodings: IntArray): List<String> {
        return buildList {
            for (enc in encodings) {
                when (enc) {
                    AudioFormat.ENCODING_PCM_8BIT -> add("PCM 8-bit")
                    AudioFormat.ENCODING_PCM_16BIT -> add("PCM 16-bit")
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> add("PCM 24-bit")
                    AudioFormat.ENCODING_PCM_32BIT -> add("PCM 32-bit")
                    AudioFormat.ENCODING_PCM_FLOAT -> add("PCM Float32")
                }
            }
        }.distinct()
    }

    fun formatChannelConfiguration(channelCounts: IntArray): String {
        val distinct = channelCounts.filter { it > 0 }.distinct().sorted()
        if (distinct.isEmpty()) return "Not Exposed"
        return distinct.joinToString(", ") { count ->
            when (count) {
                1 -> "Mono (1 ch)"
                2 -> "Stereo (2 ch)"
                else -> "$count ch"
            }
        }
    }
}
