package com.example

import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.hal.PlaybackTransportBadge
import com.example.data.model.AudioFormatType
import com.example.data.model.Track
import com.example.ui.ScreenTab
import com.example.ui.widget.CinencciMusicWidgetProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun testAudioFormatResolution() {
        assertEquals(AudioFormatType.FLAC, AudioFormatType.fromFileName("track.flac"))
        assertEquals(AudioFormatType.WAV, AudioFormatType.fromFileName("studio.wav"))
        assertEquals(AudioFormatType.AIFF, AudioFormatType.fromFileName("archive.aiff"))
        assertEquals(AudioFormatType.AIFF, AudioFormatType.fromFileName("archive.aif"))
        assertEquals(AudioFormatType.AIFF, AudioFormatType.fromFileName("archive.aifc"))
        assertEquals(AudioFormatType.ALAC, AudioFormatType.fromFileName("master.alac"))
        assertEquals(AudioFormatType.OGG, AudioFormatType.fromFileName("track.ogg"))
        assertEquals(AudioFormatType.OPUS, AudioFormatType.fromFileName("track.opus"))
        assertEquals(AudioFormatType.MP3, AudioFormatType.fromFileName("song.mp3"))
        assertEquals(AudioFormatType.DSF, AudioFormatType.fromFileName("studio.dsf"))
        assertEquals(AudioFormatType.DFF, AudioFormatType.fromFileName("studio.dff"))
        assertEquals(AudioFormatType.UNKNOWN, AudioFormatType.fromFileName("unsupported.xyz"))
    }

    @Test
    fun testTrackSampleRateAndBadgeFormatting() {
        val flacTrack = Track(
            id = 1,
            uri = "demo://flac_192",
            filePath = "flac_192.flac",
            title = "FLAC Master",
            artist = "Artist",
            album = "Album",
            durationMs = 245000L,
            sampleRate = 192000,
            bitDepth = 24,
            bitrateKbps = 9216,
            format = "FLAC 24/192",
            fileSizeBytes = 50000000L,
            signatureHash = "hash1",
            isHiRes = true
        )
        assertEquals("192 kHz", flacTrack.sampleRateFormatted)
        assertEquals("24-bit", flacTrack.bitDepthFormatted)
        assertEquals("4:05", flacTrack.durationFormatted)
        assertEquals("HI-RES 24/192", flacTrack.audioBadgeLabel)
    }

    @Test
    fun testAudiophileDefaultSettings() {
        val settings = AudiophileSettings()
        assertTrue(settings.isBitPerfectEnabled)
        assertTrue(settings.isMmapExclusiveEnabled)
        assertTrue(settings.bypassDeviceDsp)
        assertTrue(settings.isGaplessEnabled)
        assertEquals(OutputEngineType.AAUDIO_MMAP_EXCLUSIVE, settings.outputEngine)
    }

    @Test
    fun testPlaybackTransportBadgeEnums() {
        assertEquals("EXCLUSIVE", PlaybackTransportBadge.EXCLUSIVE.badgeText)
        assertEquals("EXCLUSIVE+DSP", PlaybackTransportBadge.EXCLUSIVE_DSP.badgeText)
        assertEquals("SHARED", PlaybackTransportBadge.SHARED.badgeText)
        assertEquals("SHARED+DSP", PlaybackTransportBadge.SHARED_DSP.badgeText)
        assertEquals("STANDARD", PlaybackTransportBadge.STANDARD.badgeText)
        assertEquals("STANDARD+DSP", PlaybackTransportBadge.STANDARD_DSP.badgeText)
        assertEquals("USB BIT-PERFECT", PlaybackTransportBadge.USB_BIT_PERFECT.badgeText)
        assertEquals("USB STANDARD", PlaybackTransportBadge.USB_STANDARD.badgeText)
        assertEquals("USB BIT-PERFECT UNAVAILABLE", PlaybackTransportBadge.USB_BIT_PERFECT_UNAVAILABLE.badgeText)
        assertEquals("USB BIT-PERFECT FALLBACK", PlaybackTransportBadge.USB_BIT_PERFECT_FALLBACK.badgeText)
        assertTrue(PlaybackTransportBadge.entries.none { it.badgeText.contains("USB EXCLUSIVE", ignoreCase = true) })
        assertTrue(PlaybackTransportBadge.EXCLUSIVE.isExclusiveHardware)
        assertFalse(PlaybackTransportBadge.EXCLUSIVE_DSP.isExclusiveHardware)
        assertFalse(PlaybackTransportBadge.SHARED.isExclusiveHardware)
        assertFalse(PlaybackTransportBadge.STANDARD.isExclusiveHardware)
        assertFalse(PlaybackTransportBadge.USB_BIT_PERFECT.isExclusiveHardware)
    }

    @Test
    fun testDspProcessorMasterBypass() {
        val dsp = DspProcessor()
        val settings = DspSettings(isMasterDspEnabled = false)

        // When Master DSP is disabled, processPcm16 must leave samples untouched
        val samples = shortArrayOf(1000, -1000, 2000, -2000)
        dsp.processPcm16(buffer = samples, length = samples.size, settings = settings)
        assertEquals(1000.toShort(), samples[0])
        assertEquals((-1000).toShort(), samples[1])
        assertEquals(2000.toShort(), samples[2])
        assertEquals((-2000).toShort(), samples[3])
    }

    @Test
    fun testScreenTabNavigationOrder() {
        val tabs = ScreenTab.entries
        assertEquals(
            listOf(ScreenTab.NOW_PLAYING, ScreenTab.LIBRARY, ScreenTab.ACOUSTICS, ScreenTab.SETTINGS),
            tabs
        )
    }

    @Test
    fun testWidgetRepeatVisualStatesAreDistinct() {
        val off = CinencciMusicWidgetProvider.resolveRepeatVisualState(PlaybackRepeatMode.REPEAT_OFF)
        val all = CinencciMusicWidgetProvider.resolveRepeatVisualState(PlaybackRepeatMode.REPEAT_ALL)
        val one = CinencciMusicWidgetProvider.resolveRepeatVisualState(PlaybackRepeatMode.REPEAT_ONE)
        val stop = CinencciMusicWidgetProvider.resolveRepeatVisualState(PlaybackRepeatMode.PLAY_THEN_STOP)

        assertNotEquals(off, all)
        assertNotEquals(all, one)
        assertNotEquals(one, stop)
        assertNotEquals(off, stop)
        assertEquals(R.drawable.ic_widget_repeat, all.first)
        assertEquals(R.drawable.ic_widget_repeat_one, one.first)
        assertEquals(R.drawable.ic_widget_repeat_stop, stop.first)
        assertEquals(0, off.third)
        assertEquals(R.drawable.bg_widget_toggle_active, all.third)
    }

    @Test
    fun testAlbumTracksSortedByTrackNumber() {
        val t3 = Track(id = 3, uri = "u3", filePath = "f3", title = "Third", artist = "Artist", album = "Album", durationMs = 100, sampleRate = 44100, bitDepth = 16, bitrateKbps = 1411, format = "FLAC", fileSizeBytes = 100, signatureHash = "s3", trackNumber = 3)
        val t1 = Track(id = 1, uri = "u1", filePath = "f1", title = "First", artist = "Artist", album = "Album", durationMs = 100, sampleRate = 44100, bitDepth = 16, bitrateKbps = 1411, format = "FLAC", fileSizeBytes = 100, signatureHash = "s1", trackNumber = 1)
        val t2 = Track(id = 2, uri = "u2", filePath = "f2", title = "Second", artist = "Artist", album = "Album", durationMs = 100, sampleRate = 44100, bitDepth = 16, bitrateKbps = 1411, format = "FLAC", fileSizeBytes = 100, signatureHash = "s2", trackNumber = 2)

        val list = listOf(t3, t1, t2)
        val sorted = list.sortedWith(
            compareBy<Track> { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                .thenBy { it.title.lowercase() }
        )
        assertEquals(1, sorted[0].trackNumber)
        assertEquals(2, sorted[1].trackNumber)
        assertEquals(3, sorted[2].trackNumber)
    }

    @Test
    fun testLyricsParsing() {
        val lrc = """
            [00:00.00]First line of lyrics
            [00:15.50]Second line at fifteen seconds
            [01:02.345]Third line at one minute two seconds
        """.trimIndent()

        val track = Track(
            id = 3,
            uri = "demo://test",
            filePath = "test.flac",
            title = "Test",
            artist = "Artist",
            album = "Album",
            durationMs = 120000L,
            sampleRate = 96000,
            bitDepth = 24,
            bitrateKbps = 4608,
            format = "FLAC",
            fileSizeBytes = 10000L,
            signatureHash = "hash3",
            lyricsRaw = lrc
        )

        val parsed = track.parseLyrics()
        assertEquals(3, parsed.size)
        assertEquals(0L, parsed[0].timeMs)
        assertEquals("First line of lyrics", parsed[0].text)
        assertEquals(15500L, parsed[1].timeMs)
        assertEquals("Second line at fifteen seconds", parsed[1].text)
        assertEquals(62345L, parsed[2].timeMs)
    }

    @Test
    fun `testLatencyProfilesInclude1024And2048UpTo32768Frames`() {
        val frames = com.example.audio.engine.LatencyProfile.entries.map { it.frames }
        assertEquals(listOf(64, 128, 256, 512, 1024, 2048, 4096, 8192, 16384, 32768), frames)
        assertEquals(1024, com.example.audio.engine.LatencyProfile.EXCLUSIVE_HIGH.frames)
        assertEquals(2048, com.example.audio.engine.LatencyProfile.EXTENDED_BUFFER.frames)
        assertEquals(4096, com.example.audio.engine.LatencyProfile.STUDIO_4K.frames)
        assertEquals(8192, com.example.audio.engine.LatencyProfile.DEEP_8K.frames)
        assertEquals(16384, com.example.audio.engine.LatencyProfile.ULTRA_16K.frames)
        assertEquals(32768, com.example.audio.engine.LatencyProfile.MAX_32K.frames)
    }

    @Test
    fun testDspBiquadResponseCurveMatchesMultiBandPresetAndClippingTelemetry() {
        val bands = listOf(
            com.example.audio.dsp.PeqBand(1, 32f, 3.0f, 0.8f, com.example.audio.dsp.PeqFilterType.LOW_SHELF, true),
            com.example.audio.dsp.PeqBand(2, 64f, 0.0f, 1.4f, com.example.audio.dsp.PeqFilterType.PEAKING, true),
            com.example.audio.dsp.PeqBand(3, 250f, 0.0f, 1.4f, com.example.audio.dsp.PeqFilterType.PEAKING, true),
            com.example.audio.dsp.PeqBand(4, 1000f, 6.0f, 1.2f, com.example.audio.dsp.PeqFilterType.PEAKING, true),
            com.example.audio.dsp.PeqBand(5, 3000f, 0.0f, 1.4f, com.example.audio.dsp.PeqFilterType.PEAKING, true),
            com.example.audio.dsp.PeqBand(6, 6000f, 0.0f, 1.4f, com.example.audio.dsp.PeqFilterType.PEAKING, true),
            com.example.audio.dsp.PeqBand(7, 12000f, 2.0f, 0.9f, com.example.audio.dsp.PeqFilterType.HIGH_SHELF, true),
            com.example.audio.dsp.PeqBand(8, 25f, 0.0f, 0.707f, com.example.audio.dsp.PeqFilterType.HIGH_PASS, true),
            com.example.audio.dsp.PeqBand(9, 14000f, 0.0f, 0.707f, com.example.audio.dsp.PeqFilterType.LOW_PASS, true)
        )

        // At 1 kHz, peaking +6dB band dominates total curve
        val dbAt1k = DspProcessor.evaluateTotalCurveDb(bands, 1000.0, 48000)
        assertTrue("Expected >= 5.5dB boost at 1kHz, got $dbAt1k", dbAt1k >= 5.5f)

        // Above 14 kHz LPF cutoff, 20kHz should be attenuated relative to 1kHz
        val dbAt20k = DspProcessor.evaluateTotalCurveDb(bands, 20000.0, 48000)
        assertTrue("Expected attenuation at 20kHz below 0dB, got $dbAt20k", dbAt20k < 0.0f)

        val settings = DspSettings(isMasterDspEnabled = true, peqBands = bands)
        val (maxBoostDb, recPreampDb) = DspProcessor.computePresetClipHeadroom(settings, 48000)
        assertTrue("Expected predicted boost >= 5.5dB, got $maxBoostDb", maxBoostDb >= 5.5f)
        assertTrue("Expected negative recommended preamp <= -5.5dB, got $recPreampDb", recPreampDb <= -5.5f)

        // Verify processPcm16 triggers clip telemetry on loud 1kHz tone under +6dB boost
        val dsp = DspProcessor()
        var latestTelemetry = com.example.audio.dsp.DspClipTelemetry()
        dsp.onClipTelemetry = { latestTelemetry = it }
        dsp.updateFilters(settings, 48000)

        val buf = ShortArray(2048)
        for (i in 0 until 1024) {
            val s = (kotlin.math.sin(2.0 * kotlin.math.PI * 1000.0 * i / 48000.0) * 28000.0).toInt().toShort()
            buf[i * 2] = s
            buf[i * 2 + 1] = s
        }
        dsp.processPcm16(buf, buf.size, settings)
        assertTrue("Expected clipping telemetry on +6dB boosted hot PCM", latestTelemetry.isClipping)
        assertTrue("Expected clipCount > 0", latestTelemetry.clipCount > 0)
        assertTrue("Expected negative recommendedPreampDb", latestTelemetry.recommendedPreampDb < 0f)
    }

    @Test
    fun testDirectAiffIeee80SampleRatesAndHeaderParsing() {
        // 44100 Hz in 80-bit IEEE 754 extended precision: 0x400E 0xAC44 0x0000...
        val sr44k = byteArrayOf(0x40, 0x0E, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0)
        assertEquals(44100, com.example.audio.decoder.DirectAiffPcmReader.decodeIeee80SampleRate(sr44k))

        // 96000 Hz: 0x400F 0xBB80 0x0000...
        val sr96k = byteArrayOf(0x40, 0x0F, 0xBB.toByte(), 0x80.toByte(), 0, 0, 0, 0, 0, 0)
        assertEquals(96000, com.example.audio.decoder.DirectAiffPcmReader.decodeIeee80SampleRate(sr96k))

        // 192000 Hz: 0x4010 0xBB80 0x0000...
        val sr192k = byteArrayOf(0x40, 0x10, 0xBB.toByte(), 0x80.toByte(), 0, 0, 0, 0, 0, 0)
        assertEquals(192000, com.example.audio.decoder.DirectAiffPcmReader.decodeIeee80SampleRate(sr192k))

        // Construct valid minimal FORM/AIFF 24-bit 2ch 96kHz buffer with 2 frames (12 bytes PCM)
        val totalSize = 54 + 12
        val aiff = ByteArray(totalSize)
        fun putAscii(off: Int, s: String) {
            for (i in s.indices) aiff[off + i] = s[i].code.toByte()
        }
        fun putBe32(off: Int, v: Int) {
            aiff[off] = ((v ushr 24) and 0xFF).toByte()
            aiff[off + 1] = ((v ushr 16) and 0xFF).toByte()
            aiff[off + 2] = ((v ushr 8) and 0xFF).toByte()
            aiff[off + 3] = (v and 0xFF).toByte()
        }
        fun putBe16(off: Int, v: Int) {
            aiff[off] = ((v ushr 8) and 0xFF).toByte()
            aiff[off + 1] = (v and 0xFF).toByte()
        }
        putAscii(0, "FORM")
        putBe32(4, totalSize - 8)
        putAscii(8, "AIFF")
        putAscii(12, "COMM")
        putBe32(16, 18)
        putBe16(20, 2) // 2 channels
        putBe32(22, 2) // 2 frames
        putBe16(26, 24) // 24-bit
        System.arraycopy(sr96k, 0, aiff, 28, 10)
        putAscii(38, "SSND")
        putBe32(42, 8 + 12)
        putBe32(46, 0)
        putBe32(50, 0)

        val hdr = com.example.audio.decoder.DirectAiffPcmReader.parseHeaderFromBytes(aiff)
        requireNotNull(hdr)
        assertEquals(96000, hdr.sampleRate)
        assertEquals(2, hdr.channelCount)
        assertEquals(24, hdr.sourceBitsPerSample)
        assertEquals(2L, hdr.totalFrames)
        assertFalse(hdr.isLittleEndian)
        assertFalse(hdr.isFloat)
    }

    @Test
    fun testScanPathNormalizerAcceptsAiffAndAlac() {
        assertTrue(com.example.data.scanner.ScanPathNormalizer.isSupportedAudioCandidate("/music/album/01.aiff", "audio/aiff"))
        assertTrue(com.example.data.scanner.ScanPathNormalizer.isSupportedAudioCandidate("/music/album/01.aif", null))
        assertTrue(com.example.data.scanner.ScanPathNormalizer.isSupportedAudioCandidate("/music/album/01.aifc", "audio/x-aiff"))
        assertTrue(com.example.data.scanner.ScanPathNormalizer.isSupportedAudioCandidate("/music/album/02.alac", "audio/alac"))
        assertFalse(com.example.data.scanner.ScanPathNormalizer.isExplicitExcludedExtension("/music/album/01.aiff"))
        assertFalse(com.example.data.scanner.ScanPathNormalizer.isExplicitExcludedExtension("/music/album/02.alac"))
        assertTrue(com.example.data.scanner.ScanPathNormalizer.isSupportedAudioCandidate("/music/album/03.dsf", null))
        assertTrue(com.example.data.scanner.ScanPathNormalizer.isSupportedAudioCandidate("/music/album/04.dff", "audio/dsd"))
    }
}
