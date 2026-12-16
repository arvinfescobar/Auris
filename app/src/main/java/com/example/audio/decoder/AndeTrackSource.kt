package com.example.audio.decoder

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.audio.nativeengine.AndeCapabilities
import com.example.audio.nativeengine.AndeOpenInfo
import com.example.audio.nativeengine.NativeAAudioEngine
import com.example.audio.nativeengine.NativeDecodeEngine
import com.example.data.model.Track
import java.io.File

data class AndeOpenedSource(
    val source: AndeTrackSource,
    val sampleRate: Int,
    val channelCount: Int,
    val androidEncoding: Int,
    val durationUs: Long,
    val pathLabel: String,
    val neonActive: Boolean,
    val pathCode: Int = NativeDecodeEngine.PATH_NONE,
    val dsdSampleRateHz: Int = 0,
    val dsdMultiplier: Int = 0,
    val isDff: Boolean = false
)

/**
 * Unified track source backed by the Cinencci Native Decode Engine (ANDE):
 *  1) Native C++ Direct RIFF/WAVE & AIFF PCM readers, Native ALAC, Native FLAC, Native DSD (DSF/DFF)
 *  2) Native C++ NDK MediaExtractor + MediaCodec with dedicated producer thread & SPSC packets
 *  3) Kotlin Direct RIFF/WAVE & AIFF PCM reader fallback when native .so is unavailable
 */
class AndeTrackSource private constructor(
    private val nativeDecoder: NativeDecodeEngine?,
    private val kotlinWavReader: DirectWavPcmReader?,
    private val kotlinAiffReader: DirectAiffPcmReader?,
    private val pfdToClose: ParcelFileDescriptor?,
    private val afdToClose: AssetFileDescriptor?,
    val pathLabel: String,
    val pathCode: Int,
    val neonActive: Boolean,
    initialSampleRate: Int,
    initialChannelCount: Int,
    initialEncoding: Int,
    val durationUs: Long,
    val dsdSampleRateHz: Int = 0,
    val dsdMultiplier: Int = 0,
    val isDff: Boolean = false
) {
    val isDsdSource: Boolean
        get() = pathCode == NativeDecodeEngine.PATH_NATIVE_DSD

    @Volatile
    var currentPtsUs: Long = 0L
        private set

    @Volatile
    var currentSampleRate: Int = initialSampleRate
        private set

    @Volatile
    var currentChannelCount: Int = initialChannelCount
        private set

    @Volatile
    var currentEncoding: Int = initialEncoding
        private set

    private val metaLongs = LongArray(1)
    private val formatInts = IntArray(3)

    fun configureDsdOutput(
        dsdOutputMode: Int,
        targetPcmSampleRateHz: Int,
        initialDopOddMarker: Boolean = false
    ): com.example.audio.nativeengine.DsdConfiguredFormat? {
        val dec = nativeDecoder ?: return null
        val configured = dec.configureDsdOutput(dsdOutputMode, targetPcmSampleRateHz, initialDopOddMarker)
        if (configured != null) {
            currentSampleRate = configured.sampleRateHz
            currentEncoding = configured.androidEncoding
        }
        return configured
    }

    fun getNextDopMarker(): Boolean {
        return nativeDecoder?.getNextDopMarker() == true
    }

    fun setDsdNoiseShapingMode(mode: Int) {
        nativeDecoder?.setDsdNoiseShapingMode(mode)
    }

    fun seekUs(targetUs: Long): Long {
        val safeUs = targetUs.coerceIn(0L, durationUs.coerceAtLeast(targetUs))
        currentPtsUs = safeUs
        if (nativeDecoder != null) {
            nativeDecoder.seekUs(safeUs)
            return safeUs
        }
        if (kotlinWavReader != null) {
            val actual = kotlinWavReader.seekUs(safeUs)
            currentPtsUs = actual
            return actual
        }
        if (kotlinAiffReader != null) {
            val actual = kotlinAiffReader.seekUs(safeUs)
            currentPtsUs = actual
            return actual
        }
        return safeUs
    }

    /**
     * Reads next decoded PCM packet into preallocated [outBytes].
     * Returns byte count (> 0), 0 on timeout, -1 on EOS, -2 on error.
     */
    fun readPacket(outBytes: ByteArray, waitMs: Int = 8): Int {
        nativeDecoder?.let { dec ->
            val res = dec.readPacket(outBytes, metaLongs, formatInts, waitMs)
            if (res.byteCount >= 0) {
                currentPtsUs = res.ptsUs.coerceAtLeast(0L)
                currentSampleRate = res.sampleRate.coerceAtLeast(8000)
                currentChannelCount = res.channelCount.coerceIn(1, 8)
                currentEncoding = res.androidEncoding
            } else if (res.byteCount == -1) {
                currentPtsUs = durationUs
            }
            return res.byteCount
        }

        kotlinWavReader?.let { reader ->
            val (n, pts) = reader.readFrames(outBytes, outBytes.size)
            return if (n < 0) {
                currentPtsUs = durationUs
                -1
            } else {
                currentPtsUs = pts
                n
            }
        }

        kotlinAiffReader?.let { reader ->
            val (n, pts) = reader.readFrames(outBytes, outBytes.size)
            return if (n < 0) {
                currentPtsUs = durationUs
                -1
            } else {
                currentPtsUs = pts
                n
            }
        }

        return -2
    }

    fun close() {
        try { nativeDecoder?.release() } catch (_: Throwable) {}
        try { kotlinWavReader?.close() } catch (_: Throwable) {}
        try { kotlinAiffReader?.close() } catch (_: Throwable) {}
        try { afdToClose?.close() } catch (_: Throwable) {}
        try { pfdToClose?.close() } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "AndeTrackSource"

        fun tryOpen(
            context: Context,
            track: Track,
            allowFloatOutputHint: Boolean
        ): AndeOpenedSource? {
            if (track.filePath.startsWith("demo://") || track.uri.startsWith("demo://")) {
                return null
            }

            var pfd: ParcelFileDescriptor? = null
            var afd: AssetFileDescriptor? = null
            var rawFd = -1
            var offset = 0L
            var length = -1L

            try {
                if (track.filePath.isNotEmpty() && !track.filePath.startsWith("content://")) {
                    val file = File(track.filePath)
                    if (file.exists() && file.canRead()) {
                        pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                        rawFd = pfd.fd
                        offset = 0L
                        length = file.length()
                    }
                }
                if (rawFd < 0) {
                    val contentUriStr = when {
                        track.filePath.startsWith("content://") -> track.filePath
                        track.uri.startsWith("content://") || track.uri.startsWith("file://") -> track.uri
                        else -> ""
                    }
                    if (contentUriStr.isNotEmpty()) {
                        val parsed = Uri.parse(contentUriStr)
                        afd = context.contentResolver.openAssetFileDescriptor(parsed, "r")
                        if (afd != null) {
                            rawFd = afd.parcelFileDescriptor.fd
                            offset = afd.startOffset.coerceAtLeast(0L)
                            length = afd.declaredLength
                        } else {
                            pfd = context.contentResolver.openFileDescriptor(parsed, "r")
                            if (pfd != null) {
                                rawFd = pfd.fd
                                offset = 0L
                                length = pfd.statSize
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.d(TAG, "FD open unavailable for ANDE (${track.title}): ${t.message}")
                try { afd?.close() } catch (_: Throwable) {}
                try { pfd?.close() } catch (_: Throwable) {}
                pfd = null
                afd = null
                rawFd = -1
            }

            // 1. Primary path: Native C++ ANDE (Direct WAV/PCM or NDK MediaCodec + ARM64 NEON)
            if (rawFd >= 0 && NativeAAudioEngine.isNativeLoaded()) {
                val nativeDec = NativeDecodeEngine()
                if (nativeDec.isAvailable()) {
                    val openInfo: AndeOpenInfo = nativeDec.openFd(
                        fd = rawFd,
                        offsetBytes = offset,
                        lengthBytes = length,
                        formatHint = track.format,
                        bitDepthHint = track.bitDepth,
                        allowFloatOutputHint = allowFloatOutputHint
                    )
                    if (openInfo.success) {
                        val dsdInfo = if (openInfo.pathCode == NativeDecodeEngine.PATH_NATIVE_DSD) {
                            nativeDec.getDsdStreamInfo()
                        } else null
                        val src = AndeTrackSource(
                            nativeDecoder = nativeDec,
                            kotlinWavReader = null,
                            kotlinAiffReader = null,
                            pfdToClose = pfd,
                            afdToClose = afd,
                            pathLabel = openInfo.pathLabel,
                            pathCode = openInfo.pathCode,
                            neonActive = openInfo.neonActive,
                            initialSampleRate = openInfo.sampleRate,
                            initialChannelCount = openInfo.channelCount,
                            initialEncoding = openInfo.androidEncoding,
                            durationUs = if (openInfo.durationUs > 0L) openInfo.durationUs else (track.durationMs * 1000L),
                            dsdSampleRateHz = dsdInfo?.dsdSampleRateHz ?: 0,
                            dsdMultiplier = dsdInfo?.dsdMultiplier ?: 0,
                            isDff = dsdInfo?.isDff ?: false
                        )
                        return AndeOpenedSource(
                            source = src,
                            sampleRate = openInfo.sampleRate,
                            channelCount = openInfo.channelCount,
                            androidEncoding = openInfo.androidEncoding,
                            durationUs = src.durationUs,
                            pathLabel = openInfo.pathLabel,
                            neonActive = openInfo.neonActive,
                            pathCode = openInfo.pathCode,
                            dsdSampleRateHz = src.dsdSampleRateHz,
                            dsdMultiplier = src.dsdMultiplier,
                            isDff = src.isDff
                        )
                    }
                }
                nativeDec.release()
            }

            // 2. Kotlin zero-codec RIFF/WAVE fallback when native .so isn't present or FD is WAV
            val isWavHint = track.format.equals("WAV", ignoreCase = true) ||
                track.filePath.endsWith(".wav", ignoreCase = true) ||
                track.uri.endsWith(".wav", ignoreCase = true)
            if (isWavHint && track.filePath.isNotEmpty() && !track.filePath.startsWith("content://")) {
                val wavReader = DirectWavPcmReader.openFile(File(track.filePath))
                if (wavReader != null) {
                    try { afd?.close() } catch (_: Throwable) {}
                    try { pfd?.close() } catch (_: Throwable) {}
                    val hdr = wavReader.header
                    val caps: AndeCapabilities = NativeDecodeEngine.queryCapabilities()
                    val src = AndeTrackSource(
                        nativeDecoder = null,
                        kotlinWavReader = wavReader,
                        kotlinAiffReader = null,
                        pfdToClose = null,
                        afdToClose = null,
                        pathLabel = "ANDE Direct WAV/PCM",
                        pathCode = NativeDecodeEngine.PATH_DIRECT_WAV_PCM,
                        neonActive = caps.hasNeon,
                        initialSampleRate = hdr.sampleRate,
                        initialChannelCount = hdr.channelCount,
                        initialEncoding = hdr.androidEncoding,
                        durationUs = if (hdr.durationUs > 0L) hdr.durationUs else (track.durationMs * 1000L)
                    )
                    return AndeOpenedSource(
                        source = src,
                        sampleRate = hdr.sampleRate,
                        channelCount = hdr.channelCount,
                        androidEncoding = hdr.androidEncoding,
                        durationUs = src.durationUs,
                        pathLabel = src.pathLabel,
                        neonActive = caps.hasNeon,
                        pathCode = NativeDecodeEngine.PATH_DIRECT_WAV_PCM
                    )
                }
            }

            // 3. Kotlin zero-codec FORM/AIFF fallback when native .so isn't present
            val isAiffHint = track.format.equals("AIFF", ignoreCase = true) ||
                track.filePath.endsWith(".aif", ignoreCase = true) ||
                track.filePath.endsWith(".aiff", ignoreCase = true) ||
                track.filePath.endsWith(".aifc", ignoreCase = true) ||
                track.uri.endsWith(".aif", ignoreCase = true) ||
                track.uri.endsWith(".aiff", ignoreCase = true) ||
                track.uri.endsWith(".aifc", ignoreCase = true)
            if (isAiffHint) {
                val aiffReader = if (track.filePath.isNotEmpty() && !track.filePath.startsWith("content://")) {
                    DirectAiffPcmReader.openFile(File(track.filePath))
                } else if (afd != null) {
                    DirectAiffPcmReader.openFileDescriptor(afd.fileDescriptor, offset, length)
                } else if (pfd != null) {
                    DirectAiffPcmReader.openFileDescriptor(pfd.fileDescriptor, offset, length)
                } else null
                if (aiffReader != null) {
                    val hdr = aiffReader.header
                    val caps: AndeCapabilities = NativeDecodeEngine.queryCapabilities()
                    val src = AndeTrackSource(
                        nativeDecoder = null,
                        kotlinWavReader = null,
                        kotlinAiffReader = aiffReader,
                        pfdToClose = pfd,
                        afdToClose = afd,
                        pathLabel = "ANDE Direct AIFF/PCM",
                        pathCode = NativeDecodeEngine.PATH_DIRECT_AIFF_PCM,
                        neonActive = caps.hasNeon,
                        initialSampleRate = hdr.sampleRate,
                        initialChannelCount = hdr.channelCount,
                        initialEncoding = hdr.androidEncoding,
                        durationUs = if (hdr.durationUs > 0L) hdr.durationUs else (track.durationMs * 1000L)
                    )
                    return AndeOpenedSource(
                        source = src,
                        sampleRate = hdr.sampleRate,
                        channelCount = hdr.channelCount,
                        androidEncoding = hdr.androidEncoding,
                        durationUs = src.durationUs,
                        pathLabel = src.pathLabel,
                        neonActive = caps.hasNeon,
                        pathCode = NativeDecodeEngine.PATH_DIRECT_AIFF_PCM
                    )
                }
            }

            try { afd?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
            return null
        }
    }
}
