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
import com.example.ui.widget.AurisMusicWidgetProvider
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
        assertEquals(AudioFormatType.UNKNOWN, AudioFormatType.fromFileName("archive.aiff"))
        assertEquals(AudioFormatType.UNKNOWN, AudioFormatType.fromFileName("master.alac"))
        assertEquals(AudioFormatType.OGG, AudioFormatType.fromFileName("track.ogg"))
        assertEquals(AudioFormatType.OPUS, AudioFormatType.fromFileName("track.opus"))
        assertEquals(AudioFormatType.MP3, AudioFormatType.fromFileName("song.mp3"))
        assertEquals(AudioFormatType.UNKNOWN, AudioFormatType.fromFileName("unsupported.dsf"))
        assertEquals(AudioFormatType.UNKNOWN, AudioFormatType.fromFileName("unsupported.dff"))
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
        assertTrue(PlaybackTransportBadge.EXCLUSIVE.isExclusiveHardware)
        assertFalse(PlaybackTransportBadge.EXCLUSIVE_DSP.isExclusiveHardware)
        assertFalse(PlaybackTransportBadge.SHARED.isExclusiveHardware)
        assertFalse(PlaybackTransportBadge.STANDARD.isExclusiveHardware)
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
        val off = AurisMusicWidgetProvider.resolveRepeatVisualState(PlaybackRepeatMode.REPEAT_OFF)
        val all = AurisMusicWidgetProvider.resolveRepeatVisualState(PlaybackRepeatMode.REPEAT_ALL)
        val one = AurisMusicWidgetProvider.resolveRepeatVisualState(PlaybackRepeatMode.REPEAT_ONE)
        val stop = AurisMusicWidgetProvider.resolveRepeatVisualState(PlaybackRepeatMode.PLAY_THEN_STOP)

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
}
