package com.example.audio.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import java.util.Locale

/**
 * Raw USB Audio Class (UAC 1.0 / 2.0 / 3.0) hardware descriptor summary.
 * Strictly separated from Android AudioDeviceInfo / AudioMixerAttributes HAL reports.
 */
data class UsbDescriptorCapabilities(
    val isAvailable: Boolean = false,
    val hasUsbPermission: Boolean = false,
    val rawDescriptorReadSucceeded: Boolean = false,
    val uacProtocolCode: Int = -1,
    val uacVersionLabel: String = "Unknown",
    val interfaceCount: Int = 0,
    val audioControlCount: Int = 0,
    val audioStreamingCount: Int = 0,
    val endpointCount: Int = 0,
    val maxIsoPacketBytes: Int = 0,
    val sampleRatesHz: List<Int> = emptyList(),
    val hasContinuousSampleRateRange: Boolean = false,
    val continuousMinHz: Int = 0,
    val continuousMaxHz: Int = 0,
    val bitDepths: List<Int> = emptyList(),
    val channelCounts: List<Int> = emptyList(),
    val supportsPcm: Boolean = false,
    val supportsFloat: Boolean = false,
    val supportsDsdOrRawData: Boolean = false,
    val rawDsdRatesHz: List<Int> = emptyList(),
    val clockSourceCount: Int = 0,
    val notes: String = ""
) {
    val maxSampleRateHz: Int
        get() = maxOf(sampleRatesHz.maxOrNull() ?: 0, continuousMaxHz)
}

object UsbAudioDescriptorParser {

    private const val USB_DT_CONFIG = 0x02
    private const val USB_DT_INTERFACE = 0x04
    private const val USB_DT_ENDPOINT = 0x05
    private const val USB_DT_CS_INTERFACE = 0x24

    private const val USB_SUBCLASS_AUDIOCONTROL = 0x01
    private const val USB_SUBCLASS_AUDIOSTREAMING = 0x02

    const val UAC_PROTOCOL_1_0 = 0x00
    const val UAC_PROTOCOL_2_0 = 0x20
    const val UAC_PROTOCOL_3_0 = 0x30

    private const val UAC_AC_INPUT_TERMINAL = 0x02
    private const val UAC_AC_OUTPUT_TERMINAL = 0x03
    private const val UAC_AC_FEATURE_UNIT = 0x06
    private const val UAC2_AC_CLOCK_SOURCE = 0x0A
    private const val UAC2_AC_CLOCK_SELECTOR = 0x0B

    private const val UAC_AS_GENERAL = 0x01
    private const val UAC_AS_FORMAT_TYPE = 0x02

    private val STANDARD_AUDIOPHILE_RATES = listOf(
        44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000, 705600, 768000
    )

    fun inspectUsbDevice(usbManager: UsbManager?, device: UsbDevice?): UsbDescriptorCapabilities {
        if (device == null) return UsbDescriptorCapabilities(isAvailable = false)

        var uacProtocol = -1
        var audioControlCount = 0
        var audioStreamingCount = 0
        var endpointCount = 0
        var maxIsoPacket = 0
        var hasVendorRaw = false
        var firstAcInterfaceNum = -1

        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                if (intf.interfaceProtocol > uacProtocol) {
                    uacProtocol = intf.interfaceProtocol
                }
                when (intf.interfaceSubclass) {
                    USB_SUBCLASS_AUDIOCONTROL -> {
                        audioControlCount++
                        if (firstAcInterfaceNum < 0) firstAcInterfaceNum = intf.id
                    }
                    USB_SUBCLASS_AUDIOSTREAMING -> audioStreamingCount++
                }
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    endpointCount++
                    if (ep.maxPacketSize > maxIsoPacket) {
                        maxIsoPacket = ep.maxPacketSize
                    }
                }
            } else if (intf.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC) {
                hasVendorRaw = true
            }
        }

        val fallbackUacLabel = formatUacVersionLabel(uacProtocol)
        val hasPerm = try {
            usbManager?.hasPermission(device) == true
        } catch (_: Throwable) {
            false
        }

        if (!hasPerm || usbManager == null) {
            return UsbDescriptorCapabilities(
                isAvailable = true,
                hasUsbPermission = false,
                rawDescriptorReadSucceeded = false,
                uacProtocolCode = uacProtocol,
                uacVersionLabel = fallbackUacLabel,
                interfaceCount = device.interfaceCount,
                audioControlCount = audioControlCount,
                audioStreamingCount = audioStreamingCount,
                endpointCount = endpointCount,
                maxIsoPacketBytes = maxIsoPacket,
                supportsDsdOrRawData = hasVendorRaw,
                notes = "UsbDevice metadata read without UsbDeviceConnection permission; raw UAC clock/format descriptors require USB permission."
            )
        }

        var conn: UsbDeviceConnection? = null
        return try {
            conn = usbManager.openDevice(device)
            if (conn != null) {
                inspectUsbDeviceWithConnection(
                    device = device,
                    conn = conn,
                    fallbackProtocol = uacProtocol,
                    fallbackAcInterface = firstAcInterfaceNum,
                    hasVendorRaw = hasVendorRaw,
                    audioControlCount = audioControlCount,
                    audioStreamingCount = audioStreamingCount,
                    endpointCount = endpointCount,
                    maxIsoPacket = maxIsoPacket
                )
            } else {
                UsbDescriptorCapabilities(
                    isAvailable = true,
                    hasUsbPermission = true,
                    rawDescriptorReadSucceeded = false,
                    uacProtocolCode = uacProtocol,
                    uacVersionLabel = fallbackUacLabel,
                    interfaceCount = device.interfaceCount,
                    audioControlCount = audioControlCount,
                    audioStreamingCount = audioStreamingCount,
                    endpointCount = endpointCount,
                    maxIsoPacketBytes = maxIsoPacket,
                    supportsDsdOrRawData = hasVendorRaw,
                    notes = "UsbManager.openDevice() returned null; showing UsbInterface summary."
                )
            }
        } catch (t: Throwable) {
            UsbDescriptorCapabilities(
                isAvailable = true,
                hasUsbPermission = hasPerm,
                rawDescriptorReadSucceeded = false,
                uacProtocolCode = uacProtocol,
                uacVersionLabel = fallbackUacLabel,
                interfaceCount = device.interfaceCount,
                audioControlCount = audioControlCount,
                audioStreamingCount = audioStreamingCount,
                endpointCount = endpointCount,
                maxIsoPacketBytes = maxIsoPacket,
                supportsDsdOrRawData = hasVendorRaw,
                notes = "Read-only USB descriptor open failed (${t.message ?: "unavailable"})."
            )
        } finally {
            try {
                conn?.close()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Inspects raw descriptors and UAC2 Clock Source GET_RANGE using an already-open connection
     * without claiming interfaces or closing the caller's UsbDeviceConnection.
     */
    fun inspectUsbDeviceWithConnection(
        device: UsbDevice,
        conn: UsbDeviceConnection,
        fallbackProtocol: Int = -1,
        fallbackAcInterface: Int = -1,
        hasVendorRaw: Boolean = false,
        audioControlCount: Int = 0,
        audioStreamingCount: Int = 0,
        endpointCount: Int = 0,
        maxIsoPacket: Int = 0
    ): UsbDescriptorCapabilities {
        val raw = conn.rawDescriptors
        if (raw == null || raw.isEmpty()) {
            return UsbDescriptorCapabilities(
                isAvailable = true,
                hasUsbPermission = true,
                rawDescriptorReadSucceeded = false,
                uacProtocolCode = fallbackProtocol,
                uacVersionLabel = formatUacVersionLabel(fallbackProtocol),
                interfaceCount = device.interfaceCount,
                audioControlCount = audioControlCount,
                audioStreamingCount = audioStreamingCount,
                endpointCount = endpointCount,
                maxIsoPacketBytes = maxIsoPacket,
                supportsDsdOrRawData = hasVendorRaw,
                notes = "UsbDeviceConnection returned empty rawDescriptors; showing UsbInterface summary."
            )
        }

        val parsed = parseRawInternal(
            raw = raw,
            fallbackInterfaceCount = device.interfaceCount,
            fallbackProtocol = fallbackProtocol
        )

        val acIf = parsed.firstAcInterfaceNumber.takeIf { it >= 0 }
            ?: fallbackAcInterface.takeIf { it >= 0 }
            ?: 0

        val clockRateMap = if (parsed.clockSourceIds.isNotEmpty() &&
            parsed.caps.uacProtocolCode >= UAC_PROTOCOL_2_0
        ) {
            queryUac2ClockSourceRatesByClockId(
                conn = conn,
                acInterfaceNum = acIf,
                clockIds = parsed.clockSourceIds
            )
        } else {
            emptyMap()
        }

        val allClockRates = clockRateMap.values.flatten()
        val mergedRates = (parsed.caps.sampleRatesHz + allClockRates).distinct().sorted()

        return parsed.caps.copy(
            hasUsbPermission = true,
            rawDescriptorReadSucceeded = true,
            supportsDsdOrRawData = parsed.caps.supportsDsdOrRawData || hasVendorRaw,
            sampleRatesHz = mergedRates
        )
    }

    private data class InternalParseResult(
        val caps: UsbDescriptorCapabilities,
        val firstAcInterfaceNumber: Int,
        val clockSourceIds: List<Int>
    )

    private fun queryUac2ClockSourceRatesByClockId(
        conn: UsbDeviceConnection,
        acInterfaceNum: Int,
        clockIds: List<Int>
    ): Map<Int, List<Int>> {
        val result = LinkedHashMap<Int, List<Int>>()
        val buf = ByteArray(256)
        for (clockId in clockIds) {
            try {
                // UAC2 GET_RANGE (bRequest = 0x02) on CS_SAM_FREQ_CONTROL (CS = 0x01, CN = 0x00 -> wValue = 0x0100)
                val read = conn.controlTransfer(
                    0xA1,
                    0x02,
                    0x0100,
                    ((clockId and 0xFF) shl 8) or (acInterfaceNum and 0xFF),
                    buf,
                    buf.size,
                    150
                )
                if (read >= 14) {
                    val parsed = parseUac2ClockRangeResponse(buf, read)
                    if (parsed.isNotEmpty()) {
                        result[clockId] = parsed
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return result
    }

    @JvmStatic
    fun parseUac2ClockRangeResponse(buf: ByteArray, length: Int = buf.size): List<Int> {
        if (length < 14 || buf.size < length) return emptyList()
        val numSubRanges = u16le(buf, 0).coerceAtMost((length - 2) / 12)
        if (numSubRanges <= 0) return emptyList()
        val found = linkedSetOf<Int>()
        for (i in 0 until numSubRanges) {
            val base = 2 + i * 12
            if (base + 12 > length) break
            val minHz = u32le(buf, base)
            val maxHz = u32le(buf, base + 4)
            val resHz = u32le(buf, base + 8)
            if (minHz <= 0 || maxHz < minHz) continue
            if (minHz == maxHz || resHz == 0L) {
                if (minHz in 8000L..1_536_000L) found.add(minHz.toInt())
                if (maxHz in 8000L..1_536_000L) found.add(maxHz.toInt())
            } else {
                for (std in STANDARD_AUDIOPHILE_RATES) {
                    val s = std.toLong()
                    if (s in minHz..maxHz) {
                        if (resHz <= 1L || (s - minHz) % resHz == 0L) {
                            found.add(std)
                        }
                    }
                }
                if (minHz in 8000L..1_536_000L) found.add(minHz.toInt())
                if (maxHz in 8000L..1_536_000L) found.add(maxHz.toInt())
            }
        }
        return found.toList().sorted()
    }

    @JvmStatic
    fun parseRawConfigurationDescriptors(
        raw: ByteArray,
        fallbackInterfaceCount: Int = 0,
        fallbackProtocol: Int = -1
    ): UsbDescriptorCapabilities {
        return parseRawInternal(raw, fallbackInterfaceCount, fallbackProtocol).caps
    }

    private fun parseRawInternal(
        raw: ByteArray,
        fallbackInterfaceCount: Int,
        fallbackProtocol: Int
    ): InternalParseResult {
        var pos = 0
        var currentClass = 0
        var currentSubClass = 0
        var currentProtocol = fallbackProtocol.coerceAtLeast(0)
        var maxProtocol = fallbackProtocol

        var acCount = 0
        var asCount = 0
        var epCount = 0
        var maxIsoPacket = 0
        var firstAcInterfaceNum = -1
        val uniqueInterfaceNums = linkedSetOf<Int>()
        val clockSourceIds = linkedSetOf<Int>()

        val sampleRates = linkedSetOf<Int>()
        val rawDsdRates = linkedSetOf<Int>()
        val bitDepths = linkedSetOf<Int>()
        val channelCounts = linkedSetOf<Int>()
        var hasContinuous = false
        var continuousMin = 0
        var continuousMax = 0
        var supportsPcm = false
        var supportsFloat = false
        var supportsDsdOrRaw = false
        var currentAltIsRawDsd = false

        while (pos + 2 <= raw.size) {
            val bLength = raw[pos].toInt() and 0xFF
            val bDescriptorType = raw[pos + 1].toInt() and 0xFF
            if (bLength < 2 || pos + bLength > raw.size) break

            when (bDescriptorType) {
                USB_DT_CONFIG -> Unit
                USB_DT_INTERFACE -> {
                    if (bLength >= 9) {
                        val intfNum = raw[pos + 2].toInt() and 0xFF
                        val altSetting = raw[pos + 3].toInt() and 0xFF
                        val intfClass = raw[pos + 5].toInt() and 0xFF
                        val intfSubClass = raw[pos + 6].toInt() and 0xFF
                        val intfProtocol = raw[pos + 7].toInt() and 0xFF
                        currentClass = intfClass
                        currentSubClass = intfSubClass
                        currentProtocol = intfProtocol
                        if (intfSubClass == USB_SUBCLASS_AUDIOSTREAMING) {
                            currentAltIsRawDsd = false
                        }
                        uniqueInterfaceNums.add(intfNum)

                        if (intfClass == UsbConstants.USB_CLASS_AUDIO) {
                            if (intfProtocol > maxProtocol) maxProtocol = intfProtocol
                            if (altSetting == 0) {
                                when (intfSubClass) {
                                    USB_SUBCLASS_AUDIOCONTROL -> {
                                        acCount++
                                        if (firstAcInterfaceNum < 0) firstAcInterfaceNum = intfNum
                                    }
                                    USB_SUBCLASS_AUDIOSTREAMING -> asCount++
                                }
                            } else if (intfSubClass == USB_SUBCLASS_AUDIOSTREAMING && asCount == 0) {
                                asCount++
                            }
                        } else if (intfClass == UsbConstants.USB_CLASS_VENDOR_SPEC) {
                            supportsDsdOrRaw = true
                        }
                    }
                }
                USB_DT_ENDPOINT -> {
                    if (bLength >= 6 && currentClass == UsbConstants.USB_CLASS_AUDIO) {
                        epCount++
                        val rawMaxPacket = u16le(raw, pos + 4)
                        val packetBytes = (rawMaxPacket and 0x07FF) * (1 + ((rawMaxPacket shr 11) and 0x03))
                        if (packetBytes > maxIsoPacket) maxIsoPacket = packetBytes
                    }
                }
                USB_DT_CS_INTERFACE -> {
                    if (bLength >= 3 && currentClass == UsbConstants.USB_CLASS_AUDIO) {
                        val subtype = raw[pos + 2].toInt() and 0xFF
                        if (currentSubClass == USB_SUBCLASS_AUDIOCONTROL) {
                            if (currentProtocol >= UAC_PROTOCOL_2_0 && subtype == UAC2_AC_CLOCK_SOURCE && bLength >= 4) {
                                val cid = raw[pos + 3].toInt() and 0xFF
                                clockSourceIds.add(cid)
                            }
                        } else if (currentSubClass == USB_SUBCLASS_AUDIOSTREAMING) {
                            when (subtype) {
                                UAC_AS_GENERAL -> {
                                    if (currentProtocol == UAC_PROTOCOL_1_0 && bLength >= 7) {
                                        val formatTag = u16le(raw, pos + 5)
                                        when (formatTag) {
                                            0x0001 -> supportsPcm = true
                                            0x0003 -> supportsFloat = true
                                            0x0000, 0x0006, 0x1001, 0x1002 -> {
                                                supportsDsdOrRaw = true
                                                currentAltIsRawDsd = true
                                            }
                                        }
                                    } else if (currentProtocol >= UAC_PROTOCOL_2_0 && bLength >= 11) {
                                        val bmFormats = u32le(raw, pos + 6)
                                        val formatType = raw[pos + 5].toInt() and 0xFF
                                        val ch = raw[pos + 10].toInt() and 0xFF
                                        if ((bmFormats and 0x01L) != 0L) supportsPcm = true
                                        if ((bmFormats and 0x04L) != 0L) supportsFloat = true
                                        if ((bmFormats and 0x80000000L) != 0L || formatType == 4) {
                                            supportsDsdOrRaw = true
                                            currentAltIsRawDsd = true
                                        }
                                        if (ch in 1..32) channelCounts.add(ch)
                                    }
                                }
                                UAC_AS_FORMAT_TYPE -> {
                                    if (bLength >= 6) {
                                        val formatType = raw[pos + 3].toInt() and 0xFF
                                        if (formatType == 1 || formatType == 4) {
                                            if (formatType == 4) {
                                                supportsDsdOrRaw = true
                                                currentAltIsRawDsd = true
                                            }
                                            if (currentProtocol == UAC_PROTOCOL_1_0 && bLength >= 8) {
                                                val ch = raw[pos + 4].toInt() and 0xFF
                                                val bitRes = raw[pos + 6].toInt() and 0xFF
                                                val samFreqType = raw[pos + 7].toInt() and 0xFF
                                                if (ch in 1..32) channelCounts.add(ch)
                                                if (bitRes in listOf(8, 16, 20, 24, 32)) bitDepths.add(bitRes)

                                                if (samFreqType == 0 && bLength >= 14) {
                                                    val minHz = u24le(raw, pos + 8)
                                                    val maxHz = u24le(raw, pos + 11)
                                                    if (minHz in 8000..1_536_000 && maxHz >= minHz && maxHz <= 1_536_000) {
                                                        hasContinuous = true
                                                        continuousMin = if (continuousMin == 0) minHz else minOf(continuousMin, minHz)
                                                        continuousMax = maxOf(continuousMax, maxHz)
                                                        val stdMatches = STANDARD_AUDIOPHILE_RATES.filter { it in minHz..maxHz }
                                                        stdMatches.forEach { r ->
                                                            sampleRates.add(r)
                                                            if (currentAltIsRawDsd) rawDsdRates.add(r)
                                                        }
                                                        sampleRates.add(minHz)
                                                        sampleRates.add(maxHz)
                                                        if (currentAltIsRawDsd) {
                                                            rawDsdRates.add(minHz)
                                                            rawDsdRates.add(maxHz)
                                                        }
                                                    }
                                                } else if (samFreqType > 0) {
                                                    for (i in 0 until samFreqType) {
                                                        val fOff = pos + 8 + i * 3
                                                        if (fOff + 3 > pos + bLength) break
                                                        val hz = u24le(raw, fOff)
                                                        if (hz in 8000..1_536_000) {
                                                            sampleRates.add(hz)
                                                            if (currentAltIsRawDsd) rawDsdRates.add(hz)
                                                        }
                                                    }
                                                }
                                            } else if (currentProtocol >= UAC_PROTOCOL_2_0) {
                                                val bitRes = raw[pos + 5].toInt() and 0xFF
                                                if (bitRes in listOf(8, 16, 20, 24, 32)) bitDepths.add(bitRes)
                                                if (bLength >= 11) {
                                                    val samFreqType = raw[pos + 6].toInt() and 0xFF
                                                    if (samFreqType == 0 && bLength >= 13) {
                                                        val minHz = u24le(raw, pos + 7)
                                                        val maxHz = u24le(raw, pos + 10)
                                                        if (minHz in 8000..1_536_000 && maxHz in minHz..1_536_000) {
                                                            hasContinuous = true
                                                            continuousMin = if (continuousMin == 0) minHz else minOf(continuousMin, minHz)
                                                            continuousMax = maxOf(continuousMax, maxHz)
                                                            sampleRates.add(minHz)
                                                            sampleRates.add(maxHz)
                                                            if (currentAltIsRawDsd) {
                                                                rawDsdRates.add(minHz)
                                                                rawDsdRates.add(maxHz)
                                                            }
                                                        }
                                                    } else if (samFreqType > 0) {
                                                        for (i in 0 until samFreqType) {
                                                            val fOff = pos + 7 + i * 3
                                                            if (fOff + 3 > pos + bLength) break
                                                            val hz = u24le(raw, fOff)
                                                            if (hz in 8000..1_536_000) {
                                                                sampleRates.add(hz)
                                                                if (currentAltIsRawDsd) rawDsdRates.add(hz)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        } else if (formatType == 3) {
                                            supportsDsdOrRaw = true
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            pos += bLength
        }

        val resolvedProtocol = if (maxProtocol >= 0) maxProtocol else fallbackProtocol
        val uacLabel = formatUacVersionLabel(resolvedProtocol)
        val ratesSorted = sampleRates.toList().sorted()
        val bitsSorted = bitDepths.toList().sorted()
        val chSorted = channelCounts.toList().sorted()

        val note = buildString {
            append("Parsed raw USB configuration descriptors ($uacLabel). ")
            if (ratesSorted.isNotEmpty()) {
                append("Descriptor sample rates: ${ratesSorted.joinToString { formatRateKhz(it) }}. ")
            } else if (resolvedProtocol >= UAC_PROTOCOL_2_0) {
                append("UAC2 Clock Source descriptors present; rates governed by USB clock endpoints. ")
            }
            if (supportsDsdOrRaw) {
                append("RAW_DATA / DSD or vendor class alt-setting detected in descriptor.")
            }
        }.trim()

        val caps = UsbDescriptorCapabilities(
            isAvailable = uniqueInterfaceNums.isNotEmpty() || fallbackInterfaceCount > 0,
            hasUsbPermission = true,
            rawDescriptorReadSucceeded = true,
            uacProtocolCode = resolvedProtocol,
            uacVersionLabel = uacLabel,
            interfaceCount = maxOf(uniqueInterfaceNums.size, fallbackInterfaceCount),
            audioControlCount = acCount,
            audioStreamingCount = asCount,
            endpointCount = epCount,
            maxIsoPacketBytes = maxIsoPacket,
            sampleRatesHz = ratesSorted,
            hasContinuousSampleRateRange = hasContinuous,
            continuousMinHz = continuousMin,
            continuousMaxHz = continuousMax,
            bitDepths = bitsSorted,
            channelCounts = chSorted,
            supportsPcm = supportsPcm || bitsSorted.isNotEmpty(),
            supportsFloat = supportsFloat,
            supportsDsdOrRawData = supportsDsdOrRaw,
            rawDsdRatesHz = rawDsdRates.toList().sorted(),
            clockSourceCount = clockSourceIds.size,
            notes = note
        )
        return InternalParseResult(
            caps = caps,
            firstAcInterfaceNumber = firstAcInterfaceNum,
            clockSourceIds = clockSourceIds.toList()
        )
    }

    private fun formatUacVersionLabel(protocol: Int): String = when (protocol) {
        UAC_PROTOCOL_1_0 -> "USB Audio Class 1.0 (UAC1)"
        UAC_PROTOCOL_2_0 -> "USB Audio Class 2.0 (UAC2)"
        UAC_PROTOCOL_3_0 -> "USB Audio Class 3.0 (UAC3)"
        else -> if (protocol >= 0) {
            "USB Audio Class (Protocol 0x${Integer.toHexString(protocol)})"
        } else {
            "USB Audio Class"
        }
    }

    fun formatRateKhz(hz: Int): String {
        if (hz <= 0) return "—"
        return if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(Locale.US, "%.1f kHz", hz / 1000.0)
    }

    private fun u16le(b: ByteArray, off: Int): Int {
        return (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
    }

    private fun u24le(b: ByteArray, off: Int): Int {
        return (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16)
    }

    private fun u32le(b: ByteArray, off: Int): Long {
        return (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)
    }
}
