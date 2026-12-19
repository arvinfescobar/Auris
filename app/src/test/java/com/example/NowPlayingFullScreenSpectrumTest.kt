package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.SignalPathInfo
import com.example.audio.engine.SpectrumPresentationMode
import com.example.audio.engine.SpectrumVisualizerDamping
import com.example.audio.engine.SpectrumVisualizerStyle
import com.example.data.model.Track
import com.example.ui.components.NowPlayingSpectrumVisualizer
import com.example.ui.components.SpectrumBandCalculator
import com.example.ui.components.SpectrumVisualizerConfigDialog
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.theme.CinencciTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NowPlayingFullScreenSpectrumTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var prefsStore: EnginePreferencesStore

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("cinencci_engine_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefsStore = EnginePreferencesStore(context)
    }

    @Test
    fun `spectrum band calculator matches DspProcessor log frequency bounds and dBFS conversion`() {
        val specs = SpectrumBandCalculator.DISPLAY_BAND_SPECS
        assertEquals(32, specs.size)
        assertTrue(abs(specs.first().lowHz - 20.0) < 0.01)
        assertTrue(abs(specs.last().highHz - 20_000.0) < 0.1)

        for (i in specs.indices) {
            val s = specs[i]
            assertTrue("lowHz must be < centerHz for band $i", s.lowHz < s.centerHz)
            assertTrue("centerHz must be < highHz for band $i", s.centerHz < s.highHz)
            if (i > 0) {
                assertTrue("centerHz must strictly increase", s.centerHz > specs[i - 1].centerHz)
                assertTrue("bands must be contiguous", abs(s.lowHz - specs[i - 1].highHz) < 0.01)
            }
        }

        // Inverse of ((db + 72) / 72)
        assertEquals(-72f, SpectrumBandCalculator.normalizedToDbfs(0f), 0.01f)
        assertEquals(-36f, SpectrumBandCalculator.normalizedToDbfs(0.5f), 0.01f)
        assertEquals(0f, SpectrumBandCalculator.normalizedToDbfs(1f), 0.01f)

        // Tap coordinate mapping
        assertEquals(0, SpectrumBandCalculator.barIndexForX(0f, 320f))
        assertEquals(16, SpectrumBandCalculator.barIndexForX(160f, 320f))
        assertEquals(31, SpectrumBandCalculator.barIndexForX(319.9f, 320f))
    }

    @Test
    fun `engine preferences default to visual presentation mode with artwork dim enabled and persist changes`() {
        val defaults = prefsStore.loadSettings()
        assertEquals(SpectrumPresentationMode.VISUAL, defaults.spectrumPresentationMode)
        assertTrue(defaults.isNowPlayingArtworkDimEnabled)

        prefsStore.saveSettings(
            defaults.copy(
                spectrumPresentationMode = SpectrumPresentationMode.INSPECTION,
                isNowPlayingArtworkDimEnabled = false
            )
        )
        val reloaded = prefsStore.loadSettings()
        assertEquals(SpectrumPresentationMode.INSPECTION, reloaded.spectrumPresentationMode)
        assertFalse(reloaded.isNowPlayingArtworkDimEnabled)
    }

    @Test
    fun `spectrum config dialog exposes all three presentation modes and artwork dim toggle`() {
        var mode by mutableStateOf(SpectrumPresentationMode.VISUAL)
        var dimEnabled by mutableStateOf(true)
        var showColor by mutableStateOf(false)
        var showPeaks by mutableStateOf(true)

        composeTestRule.setContent {
            CinencciTheme {
                SpectrumVisualizerConfigDialog(
                    isEnabled = true,
                    spectrumBands = FloatArray(64) { 0.5f },
                    isPlaying = true,
                    style = SpectrumVisualizerStyle.REFINED_BARS,
                    damping = SpectrumVisualizerDamping.SILK,
                    showPeaks = showPeaks,
                    showColor = showColor,
                    presentationMode = mode,
                    isArtworkDimEnabled = dimEnabled,
                    onSelectStyle = {},
                    onSelectDamping = {},
                    onToggleShowPeaks = { showPeaks = it },
                    onToggleShowColor = { showColor = it },
                    onSelectPresentationMode = { mode = it },
                    onToggleArtworkDim = { dimEnabled = it },
                    onSetEnabled = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("spectrum_mode_visual").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("spectrum_mode_analytical").performScrollTo().performClick()
        assertEquals(SpectrumPresentationMode.ANALYTICAL, mode)

        composeTestRule.onNodeWithTag("spectrum_mode_inspection").performScrollTo().performClick()
        assertEquals(SpectrumPresentationMode.INSPECTION, mode)

        composeTestRule.onNodeWithTag("spectrum_color_toggle").performScrollTo().performClick()
        assertTrue(showColor)

        composeTestRule.onNodeWithTag("spectrum_peaks_toggle").performScrollTo().performClick()
        assertFalse(showPeaks)

        composeTestRule.onNodeWithTag("artwork_dim_toggle").performScrollTo().performClick()
        assertFalse(dimEnabled)
    }

    @Test
    @Config(qualifiers = "w412dp-h892dp-xxhdpi")
    fun `now playing renders edge to edge square artwork and toggles spectrum scrim`() {
        var dimEnabled by mutableStateOf(true)
        var spectrumEnabled by mutableStateOf(false)
        val track = Track(
            id = 1L,
            uri = "content://media/1",
            filePath = "/music/demo.flac",
            title = "Midnight Study",
            artist = "Cinencci Ensemble",
            album = "Nocturnes",
            durationMs = 240_000L,
            sampleRate = 96_000,
            bitDepth = 24,
            bitrateKbps = 2400,
            format = "FLAC",
            fileSizeBytes = 20_000_000L,
            signatureHash = "sig-fullscreen-1"
        )
        val signalPath = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "96kHz/24-bit",
            engineMode = "AAudio",
            isBitPerfect = true,
            dspBypassed = true,
            audioFlingerBypassed = true,
            outputTarget = "USB DAC",
            outputSpec = "96kHz/24-bit",
            bufferLatencyMs = 4.0f
        )

        composeTestRule.setContent {
            CinencciTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    NowPlayingScreen(
                        currentTrack = track,
                        isPlaying = true,
                        positionMs = 30_000L,
                        durationMs = 240_000L,
                        signalPath = signalPath,
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 1f,
                        analogVolumeDb = 0f,
                        isSpectrumVisualizerEnabled = spectrumEnabled,
                        isArtworkDimEnabled = dimEnabled,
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

        val artBounds = composeTestRule.onNodeWithTag("now_playing_album_art").assertIsDisplayed().getBoundsInRoot()
        val artWidth = (artBounds.right - artBounds.left).value
        val artHeight = (artBounds.bottom - artBounds.top).value
        assertEquals(412f, artWidth, 2f)
        assertEquals(412f, artHeight, 2f)
        assertTrue("Artwork must not be used as full-screen background (height=$artHeight)", artHeight < 892f)
        // Bare artwork stays undimmed when spectrum visualizer is off
        composeTestRule.onNodeWithTag("now_playing_artwork_scrim").assertDoesNotExist()
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()

        spectrumEnabled = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_artwork_scrim").assertIsDisplayed()

        dimEnabled = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_artwork_scrim").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w892dp-h412dp-xxhdpi")
    fun `now playing keeps true square artwork and unobstructed controls in landscape`() {
        val track = Track(
            id = 2L,
            uri = "content://media/2",
            filePath = "/music/landscape.flac",
            title = "Quiet Horizon",
            artist = "Cinencci Ensemble",
            album = "Sessions",
            durationMs = 210_000L,
            sampleRate = 96_000,
            bitDepth = 24,
            bitrateKbps = 2200,
            format = "FLAC",
            fileSizeBytes = 18_000_000L,
            signatureHash = "sig-landscape-2"
        )
        val signalPath = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "96kHz/24-bit",
            engineMode = "AAudio",
            isBitPerfect = true,
            dspBypassed = true,
            audioFlingerBypassed = true,
            outputTarget = "USB DAC",
            outputSpec = "96kHz/24-bit",
            bufferLatencyMs = 4.0f
        )

        composeTestRule.setContent {
            CinencciTheme {
                Box(modifier = Modifier.size(width = 892.dp, height = 412.dp)) {
                    NowPlayingScreen(
                        currentTrack = track,
                        isPlaying = true,
                        positionMs = 15_000L,
                        durationMs = 210_000L,
                        signalPath = signalPath,
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 1f,
                        analogVolumeDb = 0f,
                        isSpectrumVisualizerEnabled = false,
                        isArtworkDimEnabled = true,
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

        val artBounds = composeTestRule.onNodeWithTag("now_playing_album_art").assertIsDisplayed().getBoundsInRoot()
        val artWidth = (artBounds.right - artBounds.left).value
        val artHeight = (artBounds.bottom - artBounds.top).value
        assertTrue("Expected true 1:1 artwork in landscape (got ${artWidth}x${artHeight})", abs(artWidth - artHeight) <= 2f)
        assertTrue("Artwork must remain unobstructed inside landscape height", artHeight <= 412f)
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()
    }

    @Test
    fun `spectrum visualizer stays clean in visual mode and shows accurate dBFS readout in inspection mode`() {
        val bands = FloatArray(64) { 0.5f } // -36.0 dBFS across all bands
        var mode by mutableStateOf(SpectrumPresentationMode.VISUAL)

        composeTestRule.setContent {
            CinencciTheme {
                Box(modifier = Modifier.size(width = 360.dp, height = 220.dp)) {
                    NowPlayingSpectrumVisualizer(
                        spectrumBands = bands,
                        isPlaying = true,
                        style = SpectrumVisualizerStyle.REFINED_BARS,
                        damping = SpectrumVisualizerDamping.SILK,
                        showPeaks = true,
                        showColor = true,
                        presentationMode = mode,
                        isCompact = false
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("spectrum_inspection_card").assertDoesNotExist()

        mode = SpectrumPresentationMode.INSPECTION
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("spectrum_inspection_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spectrum_inspection_current_db", useUnmergedTree = true)
            .assertTextContains("-36.0 dBFS")
        composeTestRule.onNodeWithTag("spectrum_inspection_peak_db", useUnmergedTree = true)
            .assertTextContains("-36.0 dBFS")
    }
}
