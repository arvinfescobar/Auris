package com.example

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.audio.decoder.DirectAiffPcmReader
import com.example.audio.engine.SignalPathInfo
import com.example.data.model.LyricLine
import com.example.data.model.Track
import com.example.ui.components.SyncedLyricsOverlay
import com.example.ui.components.computeKineticLineStyle
import com.example.ui.components.formatLyricTimestampBadge
import com.example.ui.theme.CinencciTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DirectAiffAndLyricsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `aiff 16-bit big endian decodes to exact little endian pcm and seeks`() {
        val samplePcm = shortArrayOf(1000, -1000, 12345, -23456)
        val rawBe = ByteBuffer.allocate(samplePcm.size * 2).order(ByteOrder.BIG_ENDIAN).apply {
            samplePcm.forEach { putShort(it) }
        }.array()
        val file = buildIffFile("AIFF", sampleRate = 48000, channels = 2, bits = 16, ssndPcm = rawBe)
        try {
            val reader = DirectAiffPcmReader.openFile(file)
            assertNotNull(reader)
            reader!!.use { r ->
                assertEquals(48000, r.header.sampleRate)
                assertEquals(2, r.header.channelCount)
                assertEquals(16, r.header.sourceBitsPerSample)
                val out = ByteArray(rawBe.size)
                val (n, pts) = r.readFrames(out)
                assertEquals(rawBe.size, n)
                assertEquals(0L, pts)
                val decoded = ShortArray(4)
                ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(decoded)
                assertEquals(samplePcm.toList(), decoded.toList())
                val seeked = r.seekUs(20_000L)
                assertTrue(seeked > 0L)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun `aifc raw unsigned 8bit sowt in24 in32 fl32 and fl64 decode cleanly without noise`() {
        // 1. AIFC 'raw ' unsigned 8-bit: [128, 255] -> [0, 127*256]
        val u8File = buildIffFile("AIFC", 44100, 1, 8, byteArrayOf(128.toByte(), 255.toByte()), compression = "raw ")
        // 2. AIFC 'sowt' 16-bit LE passthrough
        val sowtBytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(512).putShort(-512).array()
        val sowtFile = buildIffFile("AIFC", 44100, 2, 16, sowtBytes, compression = "sowt")
        // 3. AIFC 'in24' 24-bit BE -> LE
        val in24Bytes = byteArrayOf(0x12, 0x34, 0x56, 0xFE.toByte(), 0xDC.toByte(), 0xBA.toByte())
        val in24File = buildIffFile("AIFC", 96000, 1, 24, in24Bytes, compression = "in24")
        // 4. AIFC 'fl32' 32-bit BE float
        val fl32Bytes = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putFloat(0.25f).putFloat(-0.5f).array()
        val fl32File = buildIffFile("AIFC", 48000, 2, 32, fl32Bytes, compression = "fl32")
        // 5. AIFC 'fl64' 64-bit BE double -> 32-bit LE float
        val fl64Bytes = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putDouble(0.75).array()
        val fl64File = buildIffFile("AIFC", 48000, 1, 64, fl64Bytes, compression = "fl64")

        try {
            DirectAiffPcmReader.openFile(u8File)!!.use { r ->
                val out = ByteArray(4)
                val (n, _) = r.readFrames(out)
                assertEquals(4, n)
                val s0 = ByteBuffer.wrap(out, 0, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
                val s1 = ByteBuffer.wrap(out, 2, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
                assertEquals(0, s0)
                assertEquals(127 * 256, s1)
            }
            DirectAiffPcmReader.openFile(sowtFile)!!.use { r ->
                assertTrue(r.header.isLittleEndian)
                val out = ByteArray(4)
                assertEquals(4, r.readFrames(out).first)
                assertEquals(sowtBytes.toList(), out.toList())
            }
            DirectAiffPcmReader.openFile(in24File)!!.use { r ->
                val out = ByteArray(6)
                assertEquals(6, r.readFrames(out).first)
                assertEquals(0x56.toByte(), out[0])
                assertEquals(0x34.toByte(), out[1])
                assertEquals(0x12.toByte(), out[2])
            }
            DirectAiffPcmReader.openFile(fl32File)!!.use { r ->
                assertTrue(r.header.isFloat)
                val out = ByteArray(8)
                assertEquals(8, r.readFrames(out).first)
                val f0 = ByteBuffer.wrap(out, 0, 4).order(ByteOrder.LITTLE_ENDIAN).float
                val f1 = ByteBuffer.wrap(out, 4, 4).order(ByteOrder.LITTLE_ENDIAN).float
                assertEquals(0.25f, f0, 0.0001f)
                assertEquals(-0.5f, f1, 0.0001f)
            }
            DirectAiffPcmReader.openFile(fl64File)!!.use { r ->
                assertTrue(r.header.isFloat)
                assertEquals(32, r.header.outputBitsPerSample)
                val out = ByteArray(4)
                assertEquals(4, r.readFrames(out).first)
                val f0 = ByteBuffer.wrap(out, 0, 4).order(ByteOrder.LITTLE_ENDIAN).float
                assertEquals(0.75f, f0, 0.0001f)
            }
        } finally {
            listOf(u8File, sowtFile, in24File, fl32File, fl64File).forEach { it.delete() }
        }
    }

    @Test
    fun `kinetic lyrics helper and overlay render timestamps and seek on tap`() {
        assertEquals("0:05", formatLyricTimestampBadge(5_100L))
        assertEquals("2:07", formatLyricTimestampBadge(127_000L))

        val (activeScale, activeAlpha) = computeKineticLineStyle(index = 1, activeIndex = 1, isAutoSynced = true)
        val (neighborScale, neighborAlpha) = computeKineticLineStyle(index = 2, activeIndex = 1, isAutoSynced = true)
        assertTrue(activeScale > neighborScale)
        assertTrue(activeAlpha > neighborAlpha)

        val lyrics = listOf(
            LyricLine(0L, "Opening chord"),
            LyricLine(65_000L, "Second verse line"),
            LyricLine(132_000L, "Chorus rises")
        )
        var seekTarget = -1L

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true, isMaterialYou = false) {
                val listState = rememberLazyListState()
                SyncedLyricsOverlay(
                    visible = true,
                    currentTrack = Track(
                        id = 1L,
                        uri = "content://track/1",
                        filePath = "/music/song.flac",
                        title = "Track One",
                        artist = "Artist One",
                        album = "Album One",
                        durationMs = 200_000L,
                        sampleRate = 96000,
                        bitDepth = 24,
                        bitrateKbps = 2400,
                        format = "FLAC",
                        fileSizeBytes = 10_000_000L,
                        signatureHash = "h1"
                    ),
                    lyricsList = lyrics,
                    activeLyricIndex = 0,
                    lyricsListState = listState,
                    signalPath = SignalPathInfo(
                        sourceFormat = "FLAC",
                        sourceSpec = "24-bit / 96 kHz",
                        engineMode = "ANDE",
                        isBitPerfect = true,
                        dspBypassed = false,
                        audioFlingerBypassed = true,
                        outputTarget = "USB DAC",
                        outputSpec = "24-bit / 96 kHz",
                        bufferLatencyMs = 4.2f
                    ),
                    autoMmapLatencyCompMs = 0L,
                    lyricsAutoMmapSyncEnabled = true,
                    lyricsManualOffsetMs = 0L,
                    lyricsFontSizeSp = 19f,
                    onToggleLyricsAutoMmapSync = {},
                    onAdjustLyricsOffsetMs = {},
                    onResetLyricsOffset = {},
                    onAdjustLyricsFontSizeSp = {},
                    onResetLyricsFontSize = {},
                    onSeek = { seekTarget = it },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dedicated_fullscreen_lyrics_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("lyrics_timestamp_1", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("1:05").assertDoesNotExist()
        composeTestRule.onNodeWithTag("lyrics_line_1").performClick()
        composeTestRule.waitForIdle()
        assertEquals(65_000L, seekTarget)

        val parsed = Track(
            id = 2L,
            uri = "content://track/2",
            filePath = "/music/lyrics_test.flac",
            title = "Track Two",
            artist = "Artist",
            album = "Album",
            durationMs = 200_000L,
            sampleRate = 48000,
            bitDepth = 24,
            bitrateKbps = 2400,
            format = "FLAC",
            fileSizeBytes = 10_000_000L,
            signatureHash = "h2",
            lyricsRaw = "[ 00:05.250 ] Intro line\n[01:12.50]Chorus rises"
        ).parseLyrics()
        assertEquals(2, parsed.size)
        assertEquals(5_250L, parsed[0].timeMs)
        assertEquals("Intro line", parsed[0].text)
        assertEquals(72_500L, parsed[1].timeMs)
        assertEquals("Chorus rises", parsed[1].text)
    }

    private fun buildIffFile(
        formType: String,
        sampleRate: Int,
        channels: Int,
        bits: Int,
        ssndPcm: ByteArray,
        compression: String? = null
    ): File {
        val commOut = ByteArrayOutputStream()
        val commBb = ByteBuffer.allocate(18).order(ByteOrder.BIG_ENDIAN)
        commBb.putShort(channels.toShort())
        val frameSize = (channels * ((bits + 7) / 8)).coerceAtLeast(1)
        commBb.putInt(ssndPcm.size / frameSize)
        commBb.putShort(bits.toShort())
        commBb.put(encodeExtended80(sampleRate))
        commOut.write(commBb.array())
        if (formType == "AIFC" && compression != null) {
            commOut.write(compression.toByteArray(Charsets.US_ASCII))
            commOut.write(byteArrayOf(0, 0)) // Pascal empty pstring padded to even
        }
        val commBytes = commOut.toByteArray()

        val ssndPayload = ByteBuffer.allocate(8 + ssndPcm.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(0)
            .putInt(0)
            .put(ssndPcm)
            .array()

        val totalBodySize = 4 + 8 + commBytes.size + (commBytes.size and 1) + 8 + ssndPayload.size + (ssndPayload.size and 1)
        val file = File.createTempFile("cinencci_test_", ".aiff")
        file.outputStream().use { fos ->
            val hdr = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
            hdr.put("FORM".toByteArray(Charsets.US_ASCII))
            hdr.putInt(totalBodySize)
            hdr.put(formType.toByteArray(Charsets.US_ASCII))
            fos.write(hdr.array())

            fos.write("COMM".toByteArray(Charsets.US_ASCII))
            fos.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(commBytes.size).array())
            fos.write(commBytes)
            if ((commBytes.size and 1) == 1) fos.write(0)

            fos.write("SSND".toByteArray(Charsets.US_ASCII))
            fos.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(ssndPayload.size).array())
            fos.write(ssndPayload)
            if ((ssndPayload.size and 1) == 1) fos.write(0)
        }
        return file
    }

    private fun encodeExtended80(sampleRate: Int): ByteArray {
        val out = ByteArray(10)
        if (sampleRate <= 0) return out
        val highestBit = 31 - Integer.numberOfLeadingZeros(sampleRate)
        val exp = 16383 + highestBit
        out[0] = ((exp ushr 8) and 0xFF).toByte()
        out[1] = (exp and 0xFF).toByte()
        val mantissa = sampleRate.toLong() shl (63 - highestBit)
        for (i in 0 until 8) {
            out[2 + i] = ((mantissa ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }
        return out
    }
}
