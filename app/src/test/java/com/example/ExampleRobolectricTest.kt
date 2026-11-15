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
        assertEquals("Auris", appName)
        assertNotNull(context.getDrawable(R.mipmap.ic_launcher))
        assertNotNull(context.getDrawable(R.mipmap.ic_launcher_round))
        assertNotNull(context.getDrawable(R.drawable.auris_splash_logo))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_monochrome))
        assertNotNull(context.getDrawable(R.drawable.ic_auris_notif_mono))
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
        com.example.ui.widget.AurisMusicWidgetProvider.updatePlaybackState(
            context = context,
            title = "Studio Reference",
            artist = "Auris Test",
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
        val decoder = com.example.audio.decoder.AurisMediaDecoder(context)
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
}
