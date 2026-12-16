package com.example

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.OutputEngineType
import com.example.audio.hal.DirectHalManager
import com.example.audio.hal.PlaybackTransportBadge
import com.example.data.art.ArtworkManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string and launcher icon from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Cinencci", appName)
        assertNotNull(context.getDrawable(R.mipmap.ic_launcher))
        assertNotNull(context.getDrawable(R.mipmap.ic_launcher_round))
        assertNotNull(context.getDrawable(R.drawable.ic_cinencci_splash_logo))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_monochrome))
        assertNotNull(context.getDrawable(R.drawable.ic_cinencci_notif_mono))
    }

    @Test
    fun `test direct hal verified badges never lie about exclusive mode`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val hal = DirectHalManager(context)

        // When active backend is AudioTrack (isAAudioBackendActive = false),
        // even requesting AAUDIO_MMAP_EXCLUSIVE MUST report STANDARD
        val fallbackStandard = hal.determineVerifiedBadge(
            outputEngine = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
            isMmapExclusiveRequested = true,
            isMasterDspActive = false,
            isMmapActuallyInUse = true,
            isAAudioBackendActive = false
        )
        assertEquals(PlaybackTransportBadge.STANDARD, fallbackStandard)
        assertEquals("STANDARD", fallbackStandard.badgeText)

        val exclusiveBadge = hal.determineVerifiedBadge(
            outputEngine = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
            isMmapExclusiveRequested = true,
            isMasterDspActive = false,
            isMmapActuallyInUse = true,
            isAAudioBackendActive = true
        )
        assertEquals(PlaybackTransportBadge.EXCLUSIVE, exclusiveBadge)
        assertEquals("EXCLUSIVE", exclusiveBadge.badgeText)

        val exclusiveDspBadge = hal.determineVerifiedBadge(
            outputEngine = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
            isMmapExclusiveRequested = true,
            isMasterDspActive = true,
            isMmapActuallyInUse = true,
            isAAudioBackendActive = true
        )
        assertEquals(PlaybackTransportBadge.EXCLUSIVE_DSP, exclusiveDspBadge)
        assertEquals("EXCLUSIVE+DSP", exclusiveDspBadge.badgeText)

        val sharedBadge = hal.determineVerifiedBadge(
            outputEngine = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
            isMmapExclusiveRequested = true,
            isMasterDspActive = false,
            isMmapActuallyInUse = false,
            isAAudioBackendActive = true
        )
        assertEquals(PlaybackTransportBadge.SHARED, sharedBadge)
        assertEquals("SHARED", sharedBadge.badgeText)

        val trackDspBadge = hal.determineVerifiedBadge(
            outputEngine = OutputEngineType.AUDIOTRACK_DIRECT,
            isMmapExclusiveRequested = false,
            isMasterDspActive = true,
            isAAudioBackendActive = false
        )
        assertEquals(PlaybackTransportBadge.STANDARD_DSP, trackDspBadge)
        assertEquals("STANDARD+DSP", trackDspBadge.badgeText)
    }

    @Test
    fun `test audio engine reports truthful standard audio track telemetry and focus state`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AudioEngine(context)
        try {
            engine.refreshAudioRouteVolumeLabel()
            val signal = engine.signalPath.value
            val diagnostics = engine.streamDiagnostics.value
            val volLabel = engine.adaptiveVolumeLabel.value
            assertEquals("STANDARD", signal.transportBadge)
            assertFalse(signal.isBitPerfectVerified)
            assertFalse(signal.isMmapExclusiveVerified)
            assertFalse(signal.isMixerBypassedVerified)
            assertEquals("AudioTrack", diagnostics.audioApi)
            assertEquals("SHARED", diagnostics.actualSharingMode)
            assertEquals("IDLE", engine.audioFocusState.value)
            assertFalse(volLabel.contains("USB HARDWARE VOLUME", ignoreCase = true))
        } finally {
            engine.release()
        }
    }

    @Test
    fun `test 6-stage artwork pipeline extracts without decode inspects metadata downsamples during decode and validates`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bigBitmap = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888)
        val baos = ByteArrayOutputStream()
        bigBitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        bigBitmap.recycle()
        val rawBytes = baos.toByteArray()

        // Stage 1: Persist raw artwork without immediate decode/re-encode
        val savedPath = ArtworkManager.persistRawArtworkBytes(context, "oversized_test", rawBytes)
        assertNotNull(savedPath)
        val savedFile = File(savedPath!!)
        assertTrue(savedFile.exists())
        assertEquals(rawBytes.size.toLong(), savedFile.length())

        // Stage 2: Inspect metadata (dimensions, MIME, encoding, bit depth, animation, color profile)
        val meta = ArtworkManager.inspectMetadataSync(context, savedFile.absolutePath)
        assertNotNull(meta)
        assertEquals(1200, meta!!.width)
        assertEquals(1200, meta.height)
        assertEquals("image/png", meta.mimeType)
        assertEquals("PNG Deflate", meta.encoding)
        assertEquals(32, meta.bitDepth)
        assertFalse(meta.isAnimated)
        assertTrue(meta.colorProfile.isNotBlank())

        // Stage 3 + Stage 4: Downsample DURING decoding (1200 -> <= 512 via inSampleSize/ImageDecoder) & validate
        val decoded = ArtworkManager.loadSampledBitmapBlocking(context, savedFile.absolutePath, 512, 512)
        assertNotNull(decoded)
        assertTrue(ArtworkManager.validateBitmap(decoded))
        assertTrue(decoded!!.width <= 512)
        assertTrue(decoded.height <= 512)
    }

    @Test
    fun `test artwork extractor handles external folder cover flac picture block and id3v2 apic fallback`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "art_extract_test").apply {
            deleteRecursively()
            mkdirs()
        }

        // Create tiny valid 32x32 PNG bytes
        val sampleBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val pngStream = ByteArrayOutputStream()
        sampleBmp.compress(Bitmap.CompressFormat.PNG, 100, pngStream)
        sampleBmp.recycle()
        val pngBytes = pngStream.toByteArray()

        // 1. External cover.png fallback when audio file has no embedded tags
        val coverFile = File(tempDir, "cover.png").apply { writeBytes(pngBytes) }
        val audioWithoutArt = File(tempDir, "track01.flac").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val extractedExternal = com.example.data.art.ArtworkExtractor.extractArtwork(
            context = context,
            filePath = audioWithoutArt.absolutePath,
            contentUri = null
        )
        assertTrue(extractedExternal is com.example.data.art.ArtworkExtractor.ExtractedArtwork.ExternalUri)
        assertEquals(
            coverFile.absolutePath,
            (extractedExternal as com.example.data.art.ArtworkExtractor.ExtractedArtwork.ExternalUri).uriOrPath
        )

        // 2. Stage 6 fallback resolves external folder cover when Track.artworkUri is missing
        val fallbackTrack = com.example.data.model.Track(
            id = 99, uri = "", filePath = audioWithoutArt.absolutePath,
            title = "External Cover Track", artist = "Artist", album = "Album",
            durationMs = 120000L, sampleRate = 96000, bitDepth = 24,
            bitrateKbps = 4608, format = "FLAC", fileSizeBytes = 1000L,
            signatureHash = "ext_cov_99", artworkUri = null
        )
        val fallbackBmp = ArtworkManager.loadSampledBitmapBlocking(
            context = context,
            source = "/nonexistent/broken_cache.bin",
            targetWidth = 128,
            targetHeight = 128,
            trackFallback = fallbackTrack
        )
        assertNotNull(fallbackBmp)
        assertTrue(ArtworkManager.validateBitmap(fallbackBmp))

        // 3. Synthetic FLAC METADATA_BLOCK_PICTURE extraction without decoding
        val mimeBytes = "image/png".toByteArray(Charsets.US_ASCII)
        val picPayload = java.nio.ByteBuffer.allocate(32 + mimeBytes.size + pngBytes.size).apply {
            order(java.nio.ByteOrder.BIG_ENDIAN)
            putInt(3) // Front cover
            putInt(mimeBytes.size)
            put(mimeBytes)
            putInt(0) // description len
            putInt(32); putInt(32); putInt(32); putInt(0)
            putInt(pngBytes.size)
            put(pngBytes)
        }.array()
        val flacFile = File(tempDir, "tagged.flac")
        val flacOut = ByteArrayOutputStream()
        flacOut.write("fLaC".toByteArray(Charsets.US_ASCII))
        flacOut.write(0x80 or 6) // isLast=1, type=6 (PICTURE)
        flacOut.write((picPayload.size shr 16) and 0xFF)
        flacOut.write((picPayload.size shr 8) and 0xFF)
        flacOut.write(picPayload.size and 0xFF)
        flacOut.write(picPayload)
        flacFile.writeBytes(flacOut.toByteArray())

        val flacExtracted = com.example.data.art.ArtworkExtractor.parseContainerFile(flacFile)
        assertNotNull(flacExtracted)
        assertEquals(pngBytes.size, flacExtracted!!.size)

        tempDir.deleteRecursively()
    }

    @Test
    fun `test artwork manager trim memory handles levels safely`() {
        ArtworkManager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        ArtworkManager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        ArtworkManager.clearMemoryCache()
    }

    @Test
    fun `test widget playback state update syncs shuffle and repeat`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.ui.widget.CinencciMusicWidgetProvider.updatePlaybackState(
            context = context,
            title = "Studio Reference",
            artist = "Cinencci Test",
            album = "Acoustics",
            isPlaying = true,
            artworkDrawable = null,
            artworkUri = null,
            positionMs = 15000L,
            durationMs = 180000L,
            isShuffle = true,
            repeatMode = com.example.audio.engine.PlaybackRepeatMode.REPEAT_ONE
        )
    }

    @Test
    fun `test previous button navigates back cleanly and double tap bypasses 3s restart guard`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AudioEngine(context)
        try {
            val t1 = com.example.data.model.Track(
                id = 1, uri = "demo://t1", filePath = "demo://t1",
                title = "Track One", artist = "Artist", album = "Album",
                durationMs = 180000L, sampleRate = 48000, bitDepth = 16,
                bitrateKbps = 1411, format = "FLAC", fileSizeBytes = 1000L, signatureHash = "h1"
            )
            val t2 = com.example.data.model.Track(
                id = 2, uri = "demo://t2", filePath = "demo://t2",
                title = "Track Two", artist = "Artist", album = "Album",
                durationMs = 180000L, sampleRate = 48000, bitDepth = 16,
                bitrateKbps = 1411, format = "FLAC", fileSizeBytes = 1000L, signatureHash = "h2"
            )
            engine.playTrackList(listOf(t1, t2), 1)
            assertEquals("Track Two", engine.currentTrack.value?.title)

            // Simulate >3s elapsed into Track Two: 1st Previous restarts Track Two; immediate 2nd goes to Track One
            engine.seekTo(12000L)
            engine.skipToPrevious()
            assertEquals("Track Two", engine.currentTrack.value?.title)
            assertEquals(0L, engine.playbackPositionMs.value)

            engine.skipToPrevious()
            assertEquals("Track One", engine.currentTrack.value?.title)
        } finally {
            engine.release()
        }
    }

    @Test
    fun `test cancelling decoder via stop or new play never triggers stale completion`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val decoder = com.example.audio.decoder.CinencciMediaDecoder(context)
        val dsp = com.example.audio.dsp.DspProcessor()
        var completions = 0
        val track = com.example.data.model.Track(
            id = 10, uri = "demo://slow", filePath = "/nonexistent/slow.flac",
            title = "Test", artist = "A", album = "B",
            durationMs = 60000L, sampleRate = 48000, bitDepth = 16,
            bitrateKbps = 1411, format = "FLAC", fileSizeBytes = 100L, signatureHash = "hs"
        )
        decoder.play(
            track = track,
            dspProcessor = dsp,
            dspSettings = { com.example.audio.dsp.DspSettings() },
            onProgress = { _, _ -> },
            onCompletion = { completions++ }
        )
        decoder.stop()
        Thread.sleep(150)
        assertEquals(0, completions)
    }

    @Test
    fun `test native aaudio engine bridge mappings and safe jvm fallback`() {
        val bridge = com.example.audio.nativeengine.NativeAAudioEngine()
        // On Robolectric JVM without Android bionic libaaudio.so, bridge reports unavailable cleanly without crashing
        assertFalse(bridge.isAvailable())
        assertEquals(-1, bridge.writeShorts(shortArrayOf(0, 0), 0, 2))
        bridge.release()

        // Verify encoding <-> AAudio format constant mappings
        assertEquals(
            com.example.audio.nativeengine.NativeAAudioEngine.FORMAT_PCM_I16,
            com.example.audio.nativeengine.NativeAAudioEngine.androidEncodingToAAudioFormat(android.media.AudioFormat.ENCODING_PCM_16BIT)
        )
        assertEquals(
            com.example.audio.nativeengine.NativeAAudioEngine.FORMAT_PCM_FLOAT,
            com.example.audio.nativeengine.NativeAAudioEngine.androidEncodingToAAudioFormat(android.media.AudioFormat.ENCODING_PCM_FLOAT)
        )
        assertEquals(
            com.example.audio.nativeengine.NativeAAudioEngine.FORMAT_PCM_I24_PACKED,
            com.example.audio.nativeengine.NativeAAudioEngine.androidEncodingToAAudioFormat(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)
        )
        assertEquals(
            com.example.audio.nativeengine.NativeAAudioEngine.FORMAT_PCM_I32,
            com.example.audio.nativeengine.NativeAAudioEngine.androidEncodingToAAudioFormat(android.media.AudioFormat.ENCODING_PCM_32BIT)
        )

        val telemetry = com.example.audio.nativeengine.NativeAAudioTelemetry(
            isStreamOpen = true,
            isStreamStarted = true,
            requestedSharingMode = com.example.audio.nativeengine.NativeAAudioEngine.SHARING_MODE_EXCLUSIVE,
            actualSharingMode = com.example.audio.nativeengine.NativeAAudioEngine.SHARING_MODE_EXCLUSIVE,
            requestedPerformanceMode = com.example.audio.nativeengine.NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY,
            actualPerformanceMode = com.example.audio.nativeengine.NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY,
            mmapVerificationMode = 1,
            isMMapUsed = true,
            streamStateCode = 4
        )
        assertEquals("EXCLUSIVE", telemetry.actualSharingLabel)
        assertEquals("LOW_LATENCY", telemetry.actualPerfLabel)
        assertEquals("STARTED", telemetry.streamStateLabel)
    }

    @Test
    fun `test usb dac capability matching selects high-res bit depth while internal 16-bit caps at 16-bit`() {
        // 24-bit 96kHz track on internal phone DAC supporting only 16-bit PCM -> drops cleanly to 16-bit, preserves 96kHz
        val internalSinkEncoding = DirectHalManager.selectBestOutputEncodingForDevice(
            sourceBitDepth = 24,
            decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
            deviceEncodings = intArrayOf(android.media.AudioFormat.ENCODING_PCM_16BIT),
            isUsbDevice = false,
            apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(android.media.AudioFormat.ENCODING_PCM_16BIT, internalSinkEncoding)

        // 24-bit 96kHz track on 32-bit capable USB DAC (16-bit, 32-bit, Float) -> upgrades to 32-bit container instead of 16-bit
        val usb32SinkEncoding = DirectHalManager.selectBestOutputEncodingForDevice(
            sourceBitDepth = 24,
            decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
            deviceEncodings = intArrayOf(
                android.media.AudioFormat.ENCODING_PCM_16BIT,
                android.media.AudioFormat.ENCODING_PCM_32BIT,
                android.media.AudioFormat.ENCODING_PCM_FLOAT
            ),
            isUsbDevice = true,
            apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(android.media.AudioFormat.ENCODING_PCM_32BIT, usb32SinkEncoding)

        // 24-bit track on USB DAC that advertises 24-bit packed alongside 32-bit -> matches 24-bit packed natively
        val usb24PackedSinkEncoding = DirectHalManager.selectBestOutputEncodingForDevice(
            sourceBitDepth = 24,
            decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
            deviceEncodings = intArrayOf(
                android.media.AudioFormat.ENCODING_PCM_16BIT,
                android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED,
                android.media.AudioFormat.ENCODING_PCM_32BIT
            ),
            isUsbDevice = true,
            apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED, usb24PackedSinkEncoding)

        // 16-bit 44.1kHz track on 32-bit USB DAC -> preserves 16-bit without unnecessary inflation
        val redbookOnUsb = DirectHalManager.selectBestOutputEncodingForDevice(
            sourceBitDepth = 16,
            decodedEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT,
            deviceEncodings = intArrayOf(
                android.media.AudioFormat.ENCODING_PCM_16BIT,
                android.media.AudioFormat.ENCODING_PCM_32BIT,
                android.media.AudioFormat.ENCODING_PCM_FLOAT
            ),
            isUsbDevice = true,
            apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(android.media.AudioFormat.ENCODING_PCM_16BIT, redbookOnUsb)

        // Sample rate matching: preserves 96kHz when supported, picks closest higher rate (48kHz for 44.1kHz), or caps at DAC max
        assertEquals(
            96000,
            DirectHalManager.selectBestSampleRateForDevice(96000, intArrayOf(44100, 48000, 96000, 192000))
        )
        assertEquals(
            48000,
            DirectHalManager.selectBestSampleRateForDevice(44100, intArrayOf(48000, 88200, 96000))
        )
        assertEquals(
            96000,
            DirectHalManager.selectBestSampleRateForDevice(192000, intArrayOf(44100, 48000, 96000))
        )
    }

    @Test
    fun `test playback queue always puts current track 1st 2nd next 3rd following and reset speed restores 1x`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AudioEngine(context)
        try {
            fun demoTrack(id: Long, title: String) = com.example.data.model.Track(
                id = id, uri = "demo://$id", filePath = "demo://$id",
                title = title, artist = "Artist", album = "Album",
                durationMs = 180000L, sampleRate = 48000, bitDepth = 16,
                bitrateKbps = 1411, format = "FLAC", fileSizeBytes = 1000L, signatureHash = "h$id"
            )
            val t1 = demoTrack(1, "Track 1")
            val t2 = demoTrack(2, "Track 2")
            val t3 = demoTrack(3, "Track 3")
            val t4 = demoTrack(4, "Track 4")

            // Starting at Track 3 (index 2) keeps currently playing track 1st, Track 4 2nd (next), Track 1 3rd, Track 2 4th
            engine.playTrackList(listOf(t1, t2, t3, t4), 2)
            assertEquals("Track 3", engine.currentTrack.value?.title)
            assertEquals(listOf("Track 3", "Track 4", "Track 1", "Track 2"), engine.playbackQueue.value.map { it.title })

            // Move 4th item (index 3: Track 2) to 2nd position -> right next to currently playing Track 3
            engine.moveQueueTrackToPosition(fromIndex = 3, targetPosition1Based = 2)
            assertEquals(listOf("Track 3", "Track 2", "Track 4", "Track 1"), engine.playbackQueue.value.map { it.title })

            // Position 1 is protected for currently playing track
            engine.moveQueueTrackToPosition(fromIndex = 0, targetPosition1Based = 3)
            assertEquals("Track 3", engine.playbackQueue.value[0].title)

            // Skip Next promotes 2nd (Track 2) to 1st, 3rd (Track 4) to 2nd
            engine.skipToNext()
            assertEquals("Track 2", engine.currentTrack.value?.title)
            assertEquals(listOf("Track 2", "Track 4", "Track 1", "Track 3"), engine.playbackQueue.value.map { it.title })

            // Skip Previous rotates Track 3 back to 1st and Track 2 to 2nd
            engine.skipToPrevious()
            assertEquals("Track 3", engine.currentTrack.value?.title)
            assertEquals(listOf("Track 3", "Track 2", "Track 4", "Track 1"), engine.playbackQueue.value.map { it.title })

            // Clicking 3rd track (index 2: Track 4) promotes Track 4 to 1st
            engine.playQueueIndex(2)
            assertEquals("Track 4", engine.currentTrack.value?.title)
            assertEquals(listOf("Track 4", "Track 1", "Track 3", "Track 2"), engine.playbackQueue.value.map { it.title })

            // Playback speed & Reset 1.0x verification
            engine.setPlaybackSpeed(1.45f)
            engine.togglePitchLock(false)
            assertEquals(1.45f, engine.playbackSpeed.value, 0.001f)
            assertFalse(engine.isPitchLock.value)

            engine.resetPlaybackSpeed()
            assertEquals(1.0f, engine.playbackSpeed.value, 0.001f)
            assertTrue(engine.isPitchLock.value)
        } finally {
            engine.release()
        }
    }

    @Test
    fun `test source match playback preserves exact source sample rate and hi-res bit depth regardless of 16bit 48kHz HAL default`() {
        // 24-bit 192kHz track with decoded FLOAT -> stays PCM_FLOAT and exact 192000 Hz (no 48kHz / 16-bit clamping)
        assertEquals(
            192000,
            DirectHalManager.selectSourceMatchedSampleRate(192000)
        )
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_FLOAT,
            DirectHalManager.selectSourceMatchedEncoding(
                sourceBitDepth = 24,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
                apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )

        // 24-bit packed decoder output on API 31+ -> preserves ENCODING_PCM_24BIT_PACKED natively
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED,
            DirectHalManager.selectSourceMatchedEncoding(
                sourceBitDepth = 24,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED,
                apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )

        // 32-bit 384kHz track -> stays 384000 Hz and ENCODING_PCM_32BIT
        assertEquals(
            384000,
            DirectHalManager.selectSourceMatchedSampleRate(384000)
        )
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_32BIT,
            DirectHalManager.selectSourceMatchedEncoding(
                sourceBitDepth = 32,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_32BIT,
                apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )

        // 16-bit 44.1kHz Redbook track -> stays exact 44100 Hz and ENCODING_PCM_16BIT
        assertEquals(
            44100,
            DirectHalManager.selectSourceMatchedSampleRate(44100)
        )
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_16BIT,
            DirectHalManager.selectSourceMatchedEncoding(
                sourceBitDepth = 16,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT,
                apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )

        // Guard rails for zero / out-of-range sample rates
        assertEquals(48000, DirectHalManager.selectSourceMatchedSampleRate(0))
        assertEquals(8000, DirectHalManager.selectSourceMatchedSampleRate(4000))
        assertEquals(768000, DirectHalManager.selectSourceMatchedSampleRate(768000))
        assertEquals(768000, DirectHalManager.selectSourceMatchedSampleRate(1536000))
    }

    @Test
    fun `test verifyDecodedPcmEncoding catches 16-bit and 24-bit integer pcm masquerading as pcm float`() {
        val sampleRate = 96000
        val channels = 2
        val framesPerBuffer = 1920 // 20ms at 96kHz
        val deltaPtsUs = 20_000L

        // Helper to build little-endian 16-bit sine PCM bytes (two channels)
        fun buildPcm16Bytes(numFrames: Int, amplitude: Int = 12000): ByteArray {
            val buf = java.nio.ByteBuffer.allocate(numFrames * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until numFrames) {
                val sample = (kotlin.math.sin(i * 0.08) * amplitude).toInt().toShort()
                buf.putShort(sample)
                buf.putShort(sample)
            }
            return buf.array()
        }

        // Helper to build little-endian 24-bit packed sine PCM bytes (3 bytes per sample * 2ch = 6 bytes/frame)
        fun buildPcm24PackedBytes(numFrames: Int): ByteArray {
            val out = ByteArray(numFrames * 6)
            var idx = 0
            for (i in 0 until numFrames) {
                val sample = (kotlin.math.sin(i * 0.08) * 4_000_000.0).toInt()
                for (c in 0 until 2) {
                    out[idx++] = (sample and 0xFF).toByte()
                    out[idx++] = ((sample shr 8) and 0xFF).toByte()
                    out[idx++] = ((sample shr 16) and 0xFF).toByte()
                }
            }
            return out
        }

        // Helper to build genuine IEEE-754 32-bit float PCM bytes
        fun buildPcmFloatBytes(numFrames: Int, amplitude: Float = 0.35f): ByteArray {
            val buf = java.nio.ByteBuffer.allocate(numFrames * 8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until numFrames) {
                val sample = (kotlin.math.sin(i * 0.08) * amplitude).toFloat()
                buf.putFloat(sample)
                buf.putFloat(sample)
            }
            return buf.array()
        }

        // Helper to build genuine 32-bit signed integer PCM bytes (high 24-bit magnitude shifted up)
        fun buildPcm32IntBytes(numFrames: Int): ByteArray {
            val buf = java.nio.ByteBuffer.allocate(numFrames * 8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until numFrames) {
                val sample = (kotlin.math.sin(i * 0.08) * 1_000_000_000.0).toInt()
                buf.putInt(sample)
                buf.putInt(sample)
            }
            return buf.array()
        }

        // Case 1: Decoder echoes ENCODING_PCM_FLOAT but emits 16-bit 96kHz PCM -> PTS ratio catches 2 B/sample => ENCODING_PCM_16BIT
        val fakeFloat16 = buildPcm16Bytes(framesPerBuffer)
        val resolved16 = com.example.audio.decoder.CinencciMediaDecoder.verifyDecodedPcmEncoding(
            reportedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
            sampleRate = sampleRate,
            channelCount = channels,
            frames = listOf(
                com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(fakeFloat16, 0L, 0),
                com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(fakeFloat16, deltaPtsUs, 0)
            )
        )
        assertEquals(android.media.AudioFormat.ENCODING_PCM_16BIT, resolved16)

        // Case 2: Single-buffer fallback when PTS delta unavailable -> IEEE-754 subnormal/exponent check rejects 16-bit int bytes
        assertFalse(com.example.audio.decoder.CinencciMediaDecoder.looksLikeValidPcmFloat(fakeFloat16))
        val singleBufResolved16 = com.example.audio.decoder.CinencciMediaDecoder.verifyDecodedPcmEncoding(
            reportedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
            sampleRate = sampleRate,
            channelCount = channels,
            frames = listOf(com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(fakeFloat16, 0L, 0))
        )
        assertEquals(android.media.AudioFormat.ENCODING_PCM_16BIT, singleBufResolved16)

        // Case 3: Decoder echoes ENCODING_PCM_FLOAT but emits 24-bit packed bytes -> PTS ratio catches 3 B/sample => ENCODING_PCM_24BIT_PACKED
        val fakeFloat24 = buildPcm24PackedBytes(framesPerBuffer)
        val resolved24 = com.example.audio.decoder.CinencciMediaDecoder.verifyDecodedPcmEncoding(
            reportedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
            sampleRate = sampleRate,
            channelCount = channels,
            frames = listOf(
                com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(fakeFloat24, 0L, 0),
                com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(fakeFloat24, deltaPtsUs, 0)
            )
        )
        assertEquals(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED, resolved24)

        // Case 4: Valid normal and quiet IEEE-754 PCM_FLOAT buffers pass verification untouched
        val realFloatNormal = buildPcmFloatBytes(framesPerBuffer, 0.35f)
        val realFloatQuiet = buildPcmFloatBytes(framesPerBuffer, 0.0002f)
        val silenceBytes = ByteArray(framesPerBuffer * 8)
        assertTrue(com.example.audio.decoder.CinencciMediaDecoder.looksLikeValidPcmFloat(realFloatNormal))
        assertTrue(com.example.audio.decoder.CinencciMediaDecoder.looksLikeValidPcmFloat(realFloatQuiet))
        assertTrue(com.example.audio.decoder.CinencciMediaDecoder.looksLikeValidPcmFloat(silenceBytes))
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_FLOAT,
            com.example.audio.decoder.CinencciMediaDecoder.verifyDecodedPcmEncoding(
                reportedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
                sampleRate = sampleRate,
                channelCount = channels,
                frames = listOf(
                    com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(realFloatNormal, 0L, 0),
                    com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(realFloatQuiet, deltaPtsUs, 0)
                )
            )
        )

        // Case 5: 32-bit integer bytes masquerading as PCM_FLOAT on API 31+ -> caught and mapped to ENCODING_PCM_32BIT
        val int32Bytes = buildPcm32IntBytes(framesPerBuffer)
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_32BIT,
            com.example.audio.decoder.CinencciMediaDecoder.verifyDecodedPcmEncoding(
                reportedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
                sampleRate = sampleRate,
                channelCount = channels,
                frames = listOf(
                    com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(int32Bytes, 0L, 0),
                    com.example.audio.decoder.CinencciMediaDecoder.PreRolledPcmFrame(int32Bytes, deltaPtsUs, 0)
                ),
                apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )
    }

    @Test
    fun `test repeat defaults off and signal path uses unmodified pcm wording`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AudioEngine(context)
        try {
            assertEquals(com.example.audio.engine.PlaybackRepeatMode.REPEAT_OFF, engine.repeatMode.value)
            val track = com.example.data.model.Track(
                id = 7, uri = "demo://unmodified", filePath = "demo://unmodified",
                title = "Master Reference", artist = "Artist", album = "Album",
                durationMs = 180000L, sampleRate = 96000, bitDepth = 24,
                bitrateKbps = 4608, format = "FLAC", fileSizeBytes = 1000L, signatureHash = "hu"
            )
            engine.playTrack(track)
            val path = engine.signalPath.value
            assertFalse(path.bitPerfectAuditReason.contains("unresampled", ignoreCase = true))
            assertFalse(path.dspSummary.contains("unresampled", ignoreCase = true))
            assertFalse(path.halStatus.contains("unresampled", ignoreCase = true))
        } finally {
            engine.release()
        }
    }

    @Test
    fun `test queue disables played tracks to prevent infinite loop unless repeat all or re-enabled`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AudioEngine(context)
        try {
            fun demoTrack(id: Long, title: String) = com.example.data.model.Track(
                id = id, uri = "demo://q$id", filePath = "demo://q$id",
                title = title, artist = "Artist", album = "Album",
                durationMs = 180000L, sampleRate = 48000, bitDepth = 16,
                bitrateKbps = 1411, format = "FLAC", fileSizeBytes = 1000L, signatureHash = "hq$id"
            )
            val t1 = demoTrack(1, "One")
            val t2 = demoTrack(2, "Two")
            val t3 = demoTrack(3, "Three")
            val t4 = demoTrack(4, "Four")

            assertEquals(com.example.audio.engine.PlaybackRepeatMode.REPEAT_OFF, engine.repeatMode.value)
            engine.playTrackList(listOf(t1, t2, t3, t4), 0)

            // Advance 1 -> 2 -> 3 -> 4
            engine.skipToNext()
            assertEquals(2L, engine.currentTrack.value?.id)
            assertTrue(engine.playedQueueTrackIds.value.contains(1L))

            engine.skipToNext()
            assertEquals(3L, engine.currentTrack.value?.id)
            assertTrue(engine.playedQueueTrackIds.value.containsAll(listOf(1L, 2L)))

            engine.skipToNext()
            assertEquals(4L, engine.currentTrack.value?.id)
            assertTrue(engine.playedQueueTrackIds.value.containsAll(listOf(1L, 2L, 3L)))

            // Re-enabling Track 1 via moveQueueTrackToPosition ("Play as") removes it from disabled set
            val idxOf1 = engine.playbackQueue.value.indexOfFirst { it.id == 1L }
            engine.moveQueueTrackToPosition(idxOf1, 2)
            assertFalse(engine.playedQueueTrackIds.value.contains(1L))
            assertEquals(1L, engine.playbackQueue.value[1].id)

            // Play next reaches Track 1 again cleanly
            engine.skipToNext()
            assertEquals(1L, engine.currentTrack.value?.id)

            // At end of pass (only Track 1 was re-enabled, 2, 3, 4 are already played), skipToNext stops instead of looping infinitely
            engine.skipToNext()
            assertFalse(engine.isPlaying.value)
            assertTrue(engine.playedQueueTrackIds.value.containsAll(listOf(1L, 2L, 3L, 4L)))

            // Cycling to REPEAT_ALL clears disabled played markers
            engine.cycleRepeatMode()
            assertEquals(com.example.audio.engine.PlaybackRepeatMode.REPEAT_ALL, engine.repeatMode.value)
            assertTrue(engine.playedQueueTrackIds.value.isEmpty())
        } finally {
            engine.release()
        }
    }

    @Test
    fun `test anti-clipping toggle automatically lowers replaygain preamp to negative safe headroom`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AudioEngine(context)
        try {
            val boostedBands = com.example.audio.dsp.DspSettings().peqBands.mapIndexed { idx, band ->
                if (idx == 3) band.copy(gainDb = 6.5f) else band
            }
            val hotPreset = com.example.audio.dsp.DspSettings(
                isMasterDspEnabled = true,
                peqBands = boostedBands,
                replayGain = com.example.audio.dsp.ReplayGainConfig(
                    isEnabled = false,
                    preampGainDb = 0.0f,
                    preventClipping = false
                )
            )
            engine.updateDspSettings(hotPreset)
            assertTrue(engine.dspClipTelemetry.value.isClipping)
            assertTrue(engine.dspClipTelemetry.value.recommendedPreampDb <= -6.5f)

            // Turning ON Anti-Clipping must auto-attenuate ReplayGain Preamp negative enough to clear clipping
            engine.toggleAntiClipping(true)
            val resolved = engine.dspSettings.value
            assertTrue(resolved.replayGain.preventClipping)
            assertTrue(resolved.replayGain.isEnabled)
            assertTrue(
                "Expected negative auto-preamp <= -6.5f, got ${resolved.replayGain.preampGainDb}",
                resolved.replayGain.preampGainDb <= -6.5f
            )
            assertFalse(engine.dspClipTelemetry.value.isClipping)
        } finally {
            engine.release()
        }
    }

    @Test
    fun `test folder rescan skips already indexed files avoids duplicates and prunes deleted ghosts`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.db.AppDatabase::class.java
        ).allowMainThreadQueries().build()
        val scanDir = File(context.cacheDir, "cinencci_zero_dup_scan_test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val repo = com.example.data.repository.MediaRepository(
                context = context,
                trackDao = db.trackDao(),
                playlistDao = db.playlistDao(),
                bookmarkDao = db.trackBookmarkDao()
            )
            val f1 = File(scanDir, "alpha_master.flac").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val f2 = File(scanDir, "beta_master.wav").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }

            val firstScan = repo.scanMediaLibrary(customFolders = listOf(scanDir.absolutePath))
            assertEquals(2, firstScan.newAdded)
            assertEquals(0, firstScan.duplicatesSkipped)
            assertEquals(2, db.trackDao().getAllTracksSnapshot().size)

            // Re-scan exact same folder: skips both existing files without creating duplicates or re-processing
            val secondScan = repo.scanMediaLibrary(customFolders = listOf(scanDir.absolutePath))
            assertEquals(0, secondScan.newAdded)
            assertEquals(2, secondScan.alreadyIndexedSkipped)
            assertEquals(0, secondScan.duplicatesSkipped)
            assertEquals(0, secondScan.ghostFilesPruned)
            assertEquals(2, db.trackDao().getAllTracksSnapshot().size)

            // Add 1 brand-new file -> takes only the new file and skips the 2 existing files
            val f3 = File(scanDir, "gamma_master.mp3").apply { writeBytes(byteArrayOf(9, 10, 11, 12)) }
            val thirdScan = repo.scanMediaLibrary(customFolders = listOf(scanDir.absolutePath))
            assertEquals(1, thirdScan.newAdded)
            assertEquals(2, thirdScan.alreadyIndexedSkipped)
            assertEquals(0, thirdScan.duplicatesSkipped)
            assertEquals(3, db.trackDao().getAllTracksSnapshot().size)

            // Delete 1 file on disk -> ghost pruning removes only that missing file
            assertTrue(f1.delete())
            assertTrue(f2.exists() && f3.exists())
            val fourthScan = repo.scanMediaLibrary(customFolders = listOf(scanDir.absolutePath))
            assertEquals(0, fourthScan.newAdded)
            assertEquals(2, fourthScan.alreadyIndexedSkipped)
            assertEquals(1, fourthScan.ghostFilesPruned)
            assertEquals(2, db.trackDao().getAllTracksSnapshot().size)
        } finally {
            scanDir.deleteRecursively()
            db.close()
        }
    }

    @Test
    fun `test main viewmodel preserves library category sort filter layout scroll states and multi-level back stack`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = com.example.ui.MainViewModel(app)
        try {
            vm.selectLibraryCategory(com.example.ui.screens.LibraryCategory.ARTISTS)
            vm.setSearchQuery("studio")
            vm.setLibraryFilter(com.example.ui.LibraryFilter.HI_RES_ONLY)
            vm.setLibrarySortOption(com.example.ui.LibrarySortOption.SAMPLE_RATE)
            vm.toggleLibrarySortDirection()
            vm.toggleLibraryLayout(com.example.ui.screens.LibraryCategory.TRACKS)

            val artistListState = vm.getCategoryListState(com.example.ui.screens.LibraryCategory.ARTISTS)
            val detailArtistState = vm.getDetailListState("artist_Miles")

            val dummyTrack = com.example.data.model.Track(
                id = 42, uri = "demo://42", filePath = "demo://42",
                title = "Blue", artist = "Miles", album = "Kind",
                durationMs = 180000L, sampleRate = 192000, bitDepth = 24,
                bitrateKbps = 4608, format = "FLAC", fileSizeBytes = 1000L, signatureHash = "h42"
            )
            val albumGroup = com.example.ui.screens.AlbumGroup(
                albumKey = "kind",
                albumTitle = "Kind",
                artist = "Miles",
                albumArtist = "Miles",
                year = "1959",
                tracks = listOf(dummyTrack),
                artworkDrawable = null,
                artworkUri = null
            )

            // Navigate 2 levels deep: Artists -> ArtistDetail -> AlbumDetail
            vm.pushLibraryDetail(com.example.ui.screens.LibraryDetailScreen.ArtistDetail("Miles", listOf(dummyTrack)))
            vm.pushLibraryDetail(com.example.ui.screens.LibraryDetailScreen.AlbumDetail(albumGroup))
            assertEquals(2, vm.libraryBackStack.value.size)

            // Switch to Now Playing tab and back to Library -> everything stays intact
            vm.selectTab(com.example.ui.ScreenTab.NOW_PLAYING)
            vm.selectTab(com.example.ui.ScreenTab.LIBRARY)

            assertEquals(com.example.ui.screens.LibraryCategory.ARTISTS, vm.selectedLibraryCategory.value)
            assertEquals("studio", vm.searchQuery.value)
            assertEquals(com.example.ui.LibraryFilter.HI_RES_ONLY, vm.libraryFilter.value)
            assertEquals(com.example.ui.LibrarySortOption.SAMPLE_RATE, vm.librarySortOption.value)
            assertFalse(vm.isLibrarySortAscending.value)
            assertEquals(true, vm.categoryGridLayouts.value[com.example.ui.screens.LibraryCategory.TRACKS])
            assertEquals(2, vm.libraryBackStack.value.size)
            assertTrue(artistListState === vm.getCategoryListState(com.example.ui.screens.LibraryCategory.ARTISTS))
            assertTrue(detailArtistState === vm.getDetailListState("artist_Miles"))

            // Pop 1st Back -> returns to ArtistDetail
            assertTrue(vm.popLibraryDetail())
            assertTrue(vm.libraryBackStack.value.lastOrNull() is com.example.ui.screens.LibraryDetailScreen.ArtistDetail)

            // Pop 2nd Back -> returns to Artists main tab with state intact
            assertTrue(vm.popLibraryDetail())
            assertTrue(vm.libraryBackStack.value.isEmpty())
            assertFalse(vm.popLibraryDetail())
        } finally {
            vm.audioEngine.release()
        }
    }

    @Test
    fun `test usb bit perfect verification gate covers all 5 truthful states and never uses usb exclusive`() {
        val disconnected = com.example.audio.usb.UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = false,
            apiLevel = 34,
            hasBitPerfectMixerConfig = true,
            isStreamActive = false,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = false,
            listenerConfirmedBitPerfect = false,
            frameworkPreferredConfirmedBitPerfect = false,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = true
        )
        assertEquals(com.example.audio.usb.UsbBitPerfectStatus.USB_DISCONNECTED, disconnected.status)
        assertEquals("USB DISCONNECTED", disconnected.status.label)

        val preApi34 = com.example.audio.usb.UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = 33,
            hasBitPerfectMixerConfig = true,
            isStreamActive = true,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = true,
            listenerConfirmedBitPerfect = true,
            frameworkPreferredConfirmedBitPerfect = true,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = true
        )
        assertEquals(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE, preApi34.status)

        val halUnsupported = com.example.audio.usb.UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = 34,
            hasBitPerfectMixerConfig = false,
            isStreamActive = true,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = true,
            listenerConfirmedBitPerfect = false,
            frameworkPreferredConfirmedBitPerfect = false,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = true
        )
        assertEquals(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE, halUnsupported.status)

        val idleReady = com.example.audio.usb.UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = 35,
            hasBitPerfectMixerConfig = true,
            isStreamActive = false,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = false,
            listenerConfirmedBitPerfect = false,
            frameworkPreferredConfirmedBitPerfect = false,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = true
        )
        assertEquals(com.example.audio.usb.UsbBitPerfectStatus.USB_STANDARD, idleReady.status)

        // DSP active or volume attenuated -> forces truthful USB BIT-PERFECT FALLBACK
        val dspActiveFallback = com.example.audio.usb.UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = 35,
            hasBitPerfectMixerConfig = true,
            isStreamActive = true,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = true,
            listenerConfirmedBitPerfect = true,
            frameworkPreferredConfirmedBitPerfect = true,
            isDspBypassed = false,
            isSoftwareVolumeBypassed = true
        )
        assertEquals(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK, dspActiveFallback.status)

        val volumeAttenuatedFallback = com.example.audio.usb.UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = 35,
            hasBitPerfectMixerConfig = true,
            isStreamActive = true,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = true,
            listenerConfirmedBitPerfect = true,
            frameworkPreferredConfirmedBitPerfect = true,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = false
        )
        assertEquals(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK, volumeAttenuatedFallback.status)

        // Requested but NOT confirmed by listener/framework -> NEVER claims USB BIT-PERFECT
        val unconfirmedFallback = com.example.audio.usb.UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = 35,
            hasBitPerfectMixerConfig = true,
            isStreamActive = true,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = true,
            listenerConfirmedBitPerfect = false,
            frameworkPreferredConfirmedBitPerfect = false,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = true,
            requestedMixerBehavior = "BIT_PERFECT",
            actualMixerBehavior = "DEFAULT"
        )
        assertEquals(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK, unconfirmedFallback.status)

        // Verified: listener/framework confirmed + USB routed + DSP bypassed + 0 dBFS unity volume
        val verified = com.example.audio.usb.UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = 35,
            hasBitPerfectMixerConfig = true,
            isStreamActive = true,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = true,
            listenerConfirmedBitPerfect = true,
            frameworkPreferredConfirmedBitPerfect = true,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = true,
            requestedMixerBehavior = "BIT_PERFECT",
            actualMixerBehavior = "BIT_PERFECT"
        )
        assertEquals(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT, verified.status)
        assertEquals("USB BIT-PERFECT", verified.status.label)

        // Ensure all 5 enum labels are strictly truthful and never report "USB EXCLUSIVE"
        com.example.audio.usb.UsbBitPerfectStatus.entries.forEach { st ->
            assertFalse(st.label.contains("EXCLUSIVE", ignoreCase = true))
        }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val hal = DirectHalManager(context)
        assertEquals(
            PlaybackTransportBadge.USB_BIT_PERFECT,
            hal.badgeForUsbStatus(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT)
        )
        assertEquals(
            PlaybackTransportBadge.USB_BIT_PERFECT_FALLBACK,
            hal.badgeForUsbStatus(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK)
        )
        assertEquals(
            PlaybackTransportBadge.USB_BIT_PERFECT_UNAVAILABLE,
            hal.badgeForUsbStatus(com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE)
        )
        assertEquals(
            PlaybackTransportBadge.USB_STANDARD,
            hal.badgeForUsbStatus(com.example.audio.usb.UsbBitPerfectStatus.USB_STANDARD)
        )
    }

    @Test
    fun `test usb dac 24bit integer selection avoids 32bit float fallback on empty or integer capable dacs`() {
        // USB DAC with empty reported encodings on API 31+ requests native 24-bit packed for 24-bit track (not 32-bit float)
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED,
            DirectHalManager.selectBestOutputEncodingForDevice(
                sourceBitDepth = 24,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
                deviceEncodings = intArrayOf(),
                isUsbDevice = true,
                apiLevel = android.os.Build.VERSION_CODES.S
            )
        )

        // USB DAC advertising Float + 24-bit Packed + 32-bit prefers 24-bit Packed natively for 24-bit track
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED,
            DirectHalManager.selectBestOutputEncodingForDevice(
                sourceBitDepth = 24,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
                deviceEncodings = intArrayOf(
                    android.media.AudioFormat.ENCODING_PCM_16BIT,
                    android.media.AudioFormat.ENCODING_PCM_FLOAT,
                    android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED,
                    android.media.AudioFormat.ENCODING_PCM_32BIT
                ),
                isUsbDevice = true,
                apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )

        // USB DAC advertising Float + 32-bit Int (no 24-bit packed) selects 32-bit Int instead of Float
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_32BIT,
            DirectHalManager.selectBestOutputEncodingForDevice(
                sourceBitDepth = 24,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
                deviceEncodings = intArrayOf(
                    android.media.AudioFormat.ENCODING_PCM_16BIT,
                    android.media.AudioFormat.ENCODING_PCM_FLOAT,
                    android.media.AudioFormat.ENCODING_PCM_32BIT
                ),
                isUsbDevice = true,
                apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )

        // 32-bit track on USB DAC advertising Float + 32-bit Int selects 32-bit Int instead of Float
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_32BIT,
            DirectHalManager.selectBestOutputEncodingForDevice(
                sourceBitDepth = 32,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
                deviceEncodings = intArrayOf(
                    android.media.AudioFormat.ENCODING_PCM_16BIT,
                    android.media.AudioFormat.ENCODING_PCM_FLOAT,
                    android.media.AudioFormat.ENCODING_PCM_32BIT
                ),
                isUsbDevice = true,
                apiLevel = android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            )
        )

        // Pre-API 31 USB DAC gracefully falls back to Float when 24-bit/32-bit int formats aren't available
        assertEquals(
            android.media.AudioFormat.ENCODING_PCM_FLOAT,
            DirectHalManager.selectBestOutputEncodingForDevice(
                sourceBitDepth = 24,
                decodedEncoding = android.media.AudioFormat.ENCODING_PCM_FLOAT,
                deviceEncodings = intArrayOf(),
                isUsbDevice = true,
                apiLevel = android.os.Build.VERSION_CODES.R
            )
        )
    }

    @Test
    fun `test float to pcm 24bit packed and 32bit integer le packing preserves exact frame counts and sample values`() {
        val samples = floatArrayOf(
            0.0f,
            1.0f,
            -1.0f,
            0.5f,
            -0.5f,
            Float.NaN,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY
        )

        // 24-bit packed LE: exact 3 bytes/sample (no timing/speed drift)
        val out24 = ByteArray(samples.size * 3)
        val written24 = com.example.audio.decoder.CinencciMediaDecoder.packFloatsToPcm24PackedLe(
            floats = samples,
            sampleCount = samples.size,
            outBytes = out24
        )
        assertEquals(samples.size * 3, written24)

        fun readSigned24Le(bytes: ByteArray, index: Int): Int {
            val b = index * 3
            val raw = (bytes[b].toInt() and 0xFF) or
                ((bytes[b + 1].toInt() and 0xFF) shl 8) or
                ((bytes[b + 2].toInt() and 0xFF) shl 16)
            return if ((raw and 0x800000) != 0) raw or -0x1000000 else raw
        }

        assertEquals(0, readSigned24Le(out24, 0))
        assertEquals(8388607, readSigned24Le(out24, 1))
        assertEquals(-8388607, readSigned24Le(out24, 2))
        assertEquals(4194304, readSigned24Le(out24, 3))
        assertEquals(-4194304, readSigned24Le(out24, 4))
        // Non-finite samples clamp cleanly to silence (0) instead of overflowing or hissing
        assertEquals(0, readSigned24Le(out24, 5))
        assertEquals(0, readSigned24Le(out24, 6))
        assertEquals(0, readSigned24Le(out24, 7))

        // 32-bit signed integer LE: exact 4 bytes/sample (no timing/speed drift)
        val out32 = ByteArray(samples.size * 4)
        val written32 = com.example.audio.decoder.CinencciMediaDecoder.packFloatsToPcm32Le(
            floats = samples,
            sampleCount = samples.size,
            outBytes = out32
        )
        assertEquals(samples.size * 4, written32)

        fun readSigned32Le(bytes: ByteArray, index: Int): Int {
            val b = index * 4
            return (bytes[b].toInt() and 0xFF) or
                ((bytes[b + 1].toInt() and 0xFF) shl 8) or
                ((bytes[b + 2].toInt() and 0xFF) shl 16) or
                ((bytes[b + 3].toInt() and 0xFF) shl 24)
        }

        assertEquals(0, readSigned32Le(out32, 0))
        assertEquals(Int.MAX_VALUE, readSigned32Le(out32, 1))
        assertEquals(-Int.MAX_VALUE, readSigned32Le(out32, 2))
        assertEquals(1073741824, readSigned32Le(out32, 3))
        assertEquals(-1073741824, readSigned32Le(out32, 4))
        assertEquals(0, readSigned32Le(out32, 5))
        assertEquals(0, readSigned32Le(out32, 6))
        assertEquals(0, readSigned32Le(out32, 7))
    }
}
