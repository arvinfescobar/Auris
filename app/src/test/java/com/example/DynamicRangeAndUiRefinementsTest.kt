package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.analysis.DynamicRangeAnalyzer
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.SignalPathInfo
import com.example.data.model.DynamicRangeSource
import com.example.data.model.Track
import com.example.ui.components.AlphabetScrollerDefaults
import com.example.ui.components.AlphabetScrollerOverlay
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.SignalPathSheet
import com.example.ui.components.TrackItem
import com.example.ui.components.resolveAlphabetJumpIndex
import com.example.ui.screens.LibraryCategory
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.theme.CinencciTheme
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class DynamicRangeAndUiRefinementsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun writeWav16Stereo(
        file: File,
        sampleRate: Int,
        samplesL: DoubleArray,
        samplesR: DoubleArray
    ) {
        val frames = minOf(samplesL.size, samplesR.size)
        val dataBytes = frames * 4
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1.toShort()) // PCM
        buf.putShort(2.toShort()) // stereo
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 4)
        buf.putShort(4.toShort())
        buf.putShort(16.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)
        for (i in 0 until frames) {
            val l = (samplesL[i].coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
            val r = (samplesR[i].coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
            buf.putShort(l)
            buf.putShort(r)
        }
        file.writeBytes(buf.array())
    }

    private fun writeWav24Stereo(
        file: File,
        sampleRate: Int,
        samplesL: DoubleArray,
        samplesR: DoubleArray
    ) {
        val frames = minOf(samplesL.size, samplesR.size)
        val dataBytes = frames * 6
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1.toShort()) // PCM
        buf.putShort(2.toShort()) // stereo
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 6)
        buf.putShort(6.toShort())
        buf.putShort(24.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)
        for (i in 0 until frames) {
            val li = (samplesL[i].coerceIn(-1.0, 1.0) * 8388607.0).toInt()
            val ri = (samplesR[i].coerceIn(-1.0, 1.0) * 8388607.0).toInt()
            buf.put((li and 0xFF).toByte())
            buf.put(((li ushr 8) and 0xFF).toByte())
            buf.put(((li ushr 16) and 0xFF).toByte())
            buf.put((ri and 0xFF).toByte())
            buf.put(((ri ushr 8) and 0xFF).toByte())
            buf.put(((ri ushr 16) and 0xFF).toByte())
        }
        file.writeBytes(buf.array())
    }

    private fun buildMinimalFlacWithDrTag(tagKey: String, tagValue: String): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.US_ASCII))
        out.write(0x00)
        out.write(0x00); out.write(0x00); out.write(34)
        out.write(ByteArray(34))

        val vendor = "CinencciTest".toByteArray(Charsets.UTF_8)
        val comment = "$tagKey=$tagValue".toByteArray(Charsets.UTF_8)
        val vcBuf = ByteBuffer.allocate(4 + vendor.size + 4 + 4 + comment.size).order(ByteOrder.LITTLE_ENDIAN)
        vcBuf.putInt(vendor.size)
        vcBuf.put(vendor)
        vcBuf.putInt(1)
        vcBuf.putInt(comment.size)
        vcBuf.put(comment)
        val vcBytes = vcBuf.array()

        out.write(0x84)
        out.write((vcBytes.size ushr 16) and 0xFF)
        out.write((vcBytes.size ushr 8) and 0xFF)
        out.write(vcBytes.size and 0xFF)
        out.write(vcBytes)
        return out.toByteArray()
    }

    private fun buildMinimalMp3WithTxxxDrTag(description: String, value: String): ByteArray {
        val descBytes = description.toByteArray(Charsets.ISO_8859_1)
        val valBytes = value.toByteArray(Charsets.ISO_8859_1)
        val payload = ByteArray(1 + descBytes.size + 1 + valBytes.size)
        payload[0] = 0x00
        System.arraycopy(descBytes, 0, payload, 1, descBytes.size)
        payload[1 + descBytes.size] = 0x00
        System.arraycopy(valBytes, 0, payload, 2 + descBytes.size, valBytes.size)

        val frameSize = payload.size
        val tagSize = 10 + frameSize
        val buf = ByteBuffer.allocate(10 + tagSize)
        buf.put("ID3".toByteArray(Charsets.US_ASCII))
        buf.put(0x03.toByte()); buf.put(0x00.toByte())
        buf.put(0x00.toByte())
        buf.put(((tagSize ushr 21) and 0x7F).toByte())
        buf.put(((tagSize ushr 14) and 0x7F).toByte())
        buf.put(((tagSize ushr 7) and 0x7F).toByte())
        buf.put((tagSize and 0x7F).toByte())

        buf.put("TXXX".toByteArray(Charsets.US_ASCII))
        buf.putInt(frameSize)
        buf.putShort(0)
        buf.put(payload)
        return buf.array()
    }

    private fun sampleUnavailableTrack(id: Long = 200L) = Track(
        id = id,
        uri = "demo://$id",
        filePath = "demo://$id",
        title = "Extremely Long Symphony Movement Name That Should Scroll With Marquee Smoothly",
        artist = "Clara Ensemble",
        album = "Studio One",
        durationMs = 180_000L,
        sampleRate = 96000,
        bitDepth = 24,
        bitrateKbps = 4608,
        format = "FLAC",
        fileSizeBytes = 32_000_000L,
        signatureHash = "u_$id",
        dynamicRangeScore = null,
        dynamicRangeSource = DynamicRangeSource.UNAVAILABLE.name,
        dynamicRangeStatus = Track.DR_UNAVAILABLE
    )

    @Test
    fun `embedded DR tag parser validates ranges and reads FLAC Vorbis and ID3v2 TXXX tags accurately`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(14, DynamicRangeAnalyzer.parseDynamicRangeTagValue("14"))
        assertEquals(14, DynamicRangeAnalyzer.parseDynamicRangeTagValue("DR14"))
        assertEquals(12, DynamicRangeAnalyzer.parseDynamicRangeTagValue("11.6 dB"))
        assertNull(DynamicRangeAnalyzer.parseDynamicRangeTagValue("144"))
        assertNull(DynamicRangeAnalyzer.parseDynamicRangeTagValue("0"))
        assertNull(DynamicRangeAnalyzer.parseDynamicRangeTagValue(""))

        val tmpDir = File(context.cacheDir, "dr_tag_test").apply { deleteRecursively(); mkdirs() }
        try {
            val flacFile = File(tmpDir, "tagged.flac").apply {
                writeBytes(buildMinimalFlacWithDrTag("DYNAMIC RANGE", "13"))
            }
            val mp3File = File(tmpDir, "tagged.mp3").apply {
                writeBytes(buildMinimalMp3WithTxxxDrTag("TT_DYNAMIC_RANGE", "DR9"))
            }

            val flacTrack = Track(
                id = 1L, uri = "file://${flacFile.absolutePath}", filePath = flacFile.absolutePath,
                title = "FLAC Tag", artist = "Test", album = "Test",
                durationMs = 10_000L, sampleRate = 96000, bitDepth = 24, bitrateKbps = 2400,
                format = "FLAC", fileSizeBytes = flacFile.length(), signatureHash = "h1"
            )
            val mp3Track = flacTrack.copy(
                id = 2L, uri = "file://${mp3File.absolutePath}", filePath = mp3File.absolutePath,
                title = "MP3 Tag", format = "MP3", bitDepth = 16, signatureHash = "h2"
            )

            val flacResult = DynamicRangeAnalyzer.extractEmbeddedDynamicRange(context, flacTrack)
            assertEquals(13, flacResult.score)
            assertEquals(DynamicRangeSource.EMBEDDED, flacResult.source)

            val mp3Result = DynamicRangeAnalyzer.extractEmbeddedDynamicRange(context, mp3Track)
            assertEquals(9, mp3Result.score)
            assertEquals(DynamicRangeSource.EMBEDDED, mp3Result.source)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `offline TT-DR analyzer never infers DR from bit depth and reports UNAVAILABLE on short or silent files`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpDir = File(context.cacheDir, "dr_signal_test").apply { deleteRecursively(); mkdirs() }
        try {
            val sr = 8000
            val frames = sr * 9 // three 3-second blocks

            // 16-bit dynamic audio: sharp transient crests with moderate RMS
            val dynL = DoubleArray(frames) { i ->
                val inBlock = i % (sr * 3)
                val base = 0.08 * sin(2.0 * PI * 220.0 * i / sr)
                val transient = if (inBlock < 80) 0.90 * sin(2.0 * PI * 440.0 * i / sr) else 0.0
                (base + transient).coerceIn(-0.98, 0.98)
            }
            val dynWav16 = File(tmpDir, "dynamic_16bit.wav")
            writeWav16Stereo(dynWav16, sr, dynL, dynL)

            // 24-bit brickwall clipped/compressed square-like wave: low crest factor (~3 dB)
            val flatL = DoubleArray(frames) { i ->
                if (sin(2.0 * PI * 440.0 * i / sr) >= 0.0) 0.85 else -0.85
            }
            val flatWav24 = File(tmpDir, "brickwall_24bit.wav")
            writeWav24Stereo(flatWav24, sr, flatL, flatL)

            // Too short (< 0.5s) and pure digital silence
            val tinyWav = File(tmpDir, "tiny.wav")
            writeWav16Stereo(tinyWav, sr, DoubleArray(200) { 0.5 }, DoubleArray(200) { 0.5 })
            val silentWav = File(tmpDir, "silence.wav")
            writeWav16Stereo(silentWav, sr, DoubleArray(sr * 2), DoubleArray(sr * 2))

            val dynTrack = Track(
                id = 10L, uri = "file://${dynWav16.absolutePath}", filePath = dynWav16.absolutePath,
                title = "Dynamic 16bit", artist = "A", album = "B", durationMs = 9000L,
                sampleRate = sr, bitDepth = 16, bitrateKbps = 256, format = "WAV",
                fileSizeBytes = dynWav16.length(), signatureHash = "s1"
            )
            val flatTrack = dynTrack.copy(
                id = 11L, uri = "file://${flatWav24.absolutePath}", filePath = flatWav24.absolutePath,
                title = "Brickwall 24bit", bitDepth = 24, signatureHash = "s2"
            )
            val tinyTrack = dynTrack.copy(
                id = 12L, uri = "file://${tinyWav.absolutePath}", filePath = tinyWav.absolutePath,
                signatureHash = "s3"
            )
            val silentTrack = dynTrack.copy(
                id = 13L, uri = "file://${silentWav.absolutePath}", filePath = silentWav.absolutePath,
                signatureHash = "s4"
            )
            val missingTrack = dynTrack.copy(
                id = 14L, uri = "demo://nonexistent", filePath = "/no/such/file.flac",
                signatureHash = "s5"
            )

            val dynDr = DynamicRangeAnalyzer.analyzeTrack(context, dynTrack)
            val flatDr = DynamicRangeAnalyzer.analyzeTrack(context, flatTrack)
            val tinyDr = DynamicRangeAnalyzer.analyzeTrack(context, tinyTrack)
            val silentDr = DynamicRangeAnalyzer.analyzeTrack(context, silentTrack)
            val missingDr = DynamicRangeAnalyzer.analyzeTrack(context, missingTrack)

            assertNotNull(dynDr.score)
            assertNotNull(flatDr.score)
            assertEquals(DynamicRangeSource.ANALYZED, dynDr.source)
            assertEquals(DynamicRangeSource.ANALYZED, flatDr.source)
            assertTrue(
                "Dynamic 16-bit audio (${dynDr.score}) must score higher DR than brickwalled 24-bit audio (${flatDr.score})",
                dynDr.score!! >= flatDr.score!! + 8
            )
            assertTrue("Brickwalled square wave should score <= DR4, was ${flatDr.score}", flatDr.score!! <= 4)

            assertNull(tinyDr.score)
            assertEquals(DynamicRangeSource.UNAVAILABLE, tinyDr.source)
            assertNull(silentDr.score)
            assertEquals(DynamicRangeSource.UNAVAILABLE, silentDr.source)
            assertNull(missingDr.score)
            assertEquals(DynamicRangeSource.UNAVAILABLE, missingDr.source)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `track item omits unavailable DR pill, shows Unavailable in inspector, and renders 56dp square artwork`() {
        val track = sampleUnavailableTrack(200L)
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    TrackItem(track = track, isCurrentTrack = false, isPlaying = false, onClick = {})
                }
            }
        }
        composeTestRule.waitForIdle()
        val itemArtBounds = composeTestRule.onNodeWithTag("track_item_artwork_${track.id}", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("Expected enlarged square track artwork >= 55dp", (itemArtBounds.right - itemArtBounds.left) >= 55.dp)
        composeTestRule.onNodeWithText("DR", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("track_more_options_${track.id}").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Track Info").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Unavailable", substring = false).assertIsDisplayed()
    }

    @Test
    fun `signal path sheet distinguishes analyzed DR measurement label cleanly`() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    SignalPathSheet(
                        signalPath = SignalPathInfo(
                            sourceFormat = "FLAC",
                            sourceSpec = "96 kHz • 24-bit",
                            engineMode = "AAUDIO MMAP",
                            isBitPerfect = true,
                            dspBypassed = true,
                            audioFlingerBypassed = true,
                            outputTarget = "USB DAC",
                            outputSpec = "96 kHz • 24-bit",
                            bufferLatencyMs = 4.0f,
                            dynamicRange = 11,
                            dynamicRangeSource = DynamicRangeSource.ANALYZED
                        ),
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("DR11 (Measured)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `now playing omits unavailable DR badge cleanly`() {
        val unavailableTrack = sampleUnavailableTrack(202L)
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    NowPlayingScreen(
                        currentTrack = unavailableTrack,
                        isPlaying = false,
                        positionMs = 0L,
                        durationMs = 180_000L,
                        signalPath = SignalPathInfo(
                            sourceFormat = "FLAC",
                            sourceSpec = "96 kHz • 24-bit",
                            engineMode = "AAUDIO",
                            isBitPerfect = false,
                            dspBypassed = true,
                            audioFlingerBypassed = false,
                            outputTarget = "Headphones",
                            outputSpec = "48 kHz • 16-bit",
                            bufferLatencyMs = 8.0f,
                            dynamicRange = null,
                            dynamicRangeSource = DynamicRangeSource.UNAVAILABLE
                        ),
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 1.0f,
                        analogVolumeDb = 0f,
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeatMode = {},
                        onSetSleepTimer = {},
                        onSetSleepTimerEndOfTrack = {},
                        onSetAnalogVolume = {},
                        onOpenQueue = {},
                        onBackClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("DR", substring = true).assertDoesNotExist()
    }

    @Test
    fun `alphabet scroller jump logic handles hashes and nearest sections while overlay stays hidden at rest`() {
        val leading = listOf('1', 'A', 'D', 'Z')
        assertEquals(0, resolveAlphabetJumpIndex('#', leading, AlphabetScrollerDefaults.FULL_ALPHABET))
        assertEquals(1, resolveAlphabetJumpIndex('A', leading, AlphabetScrollerDefaults.FULL_ALPHABET))
        assertEquals(1, resolveAlphabetJumpIndex('B', leading, AlphabetScrollerDefaults.FULL_ALPHABET)) // nearest available A (dist 1 < D dist 2)
        assertEquals(2, resolveAlphabetJumpIndex('C', leading, AlphabetScrollerDefaults.FULL_ALPHABET)) // nearest available D
        assertEquals(3, resolveAlphabetJumpIndex('Y', leading, AlphabetScrollerDefaults.FULL_ALPHABET)) // nearest available Z

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                val listState = rememberLazyListState()
                val scope = rememberCoroutineScope()
                Box(modifier = Modifier.size(width = 360.dp, height = 640.dp)) {
                    AlphabetScrollerOverlay(
                        listState = listState,
                        itemCount = 26,
                        availableLetters = setOf('A', 'D', 'Z'),
                        autoHideDelayMs = 3_000L,
                        onLetterSelected = { ch ->
                            scope.launch {
                                val idx = resolveAlphabetJumpIndex(ch, leading)
                                if (idx >= 0) listState.scrollToItem(idx)
                            }
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("alphabet_scroller_overlay").assertDoesNotExist()
    }

    @Test
    fun `library artists grid displays prominent square artwork`() {
        val tracks = listOf(sampleUnavailableTrack(1L))
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    LibraryScreen(
                        tracks = tracks,
                        playlists = emptyList(),
                        currentTrack = tracks.first(),
                        isPlaying = true,
                        searchQuery = "",
                        selectedCategory = LibraryCategory.ARTISTS,
                        categoryGridLayouts = mapOf(LibraryCategory.ARTISTS to true),
                        onSearchChange = {},
                        onTrackClick = {},
                        onCreatePlaylist = {},
                        onDeletePlaylist = {},
                        onPlayTrackList = { _, _ -> }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        val artistArtBounds = composeTestRule.onNodeWithTag("artist_grid_artwork_Clara Ensemble", useUnmergedTree = true)
            .assertIsDisplayed()
            .getBoundsInRoot()
        val w = artistArtBounds.right - artistArtBounds.left
        val h = artistArtBounds.bottom - artistArtBounds.top
        assertTrue("Expected large square artist artwork >= 120dp, got $w", w >= 120.dp)
        assertTrue("Expected 1:1 square aspect ratio, got $w x $h", abs(w.value - h.value) <= 2f)
    }

    @Test
    fun `mini player renders square artwork at least 46dp cleanly`() {
        val track = sampleUnavailableTrack(9L)
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                MiniPlayerBar(
                    track = track,
                    isPlaying = true,
                    positionMs = 30_000L,
                    durationMs = 210_000L,
                    onBarClick = {},
                    onTogglePlayPause = {},
                    onSkipNext = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        val miniArtBounds = composeTestRule.onNodeWithTag("mini_player_artwork", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("Expected compact square mini-player artwork >= 46dp", (miniArtBounds.right - miniArtBounds.left) >= 46.dp)
    }
}
