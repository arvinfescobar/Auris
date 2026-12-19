package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.engine.ArtworkVisibilityMode
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.SignalPathInfo
import com.example.data.model.LyricLine
import com.example.data.model.Track
import com.example.ui.components.ArtworkOverlaySettingsBlock
import com.example.ui.components.InteractiveNavigationTourOverlay
import com.example.ui.components.OnboardingAnchorRegistry
import com.example.ui.components.OnboardingPreferencesStore
import com.example.ui.components.OnboardingWelcomeOverlay
import com.example.ui.components.SyncedLyricsOverlay
import com.example.ui.components.buildOnboardingTourSteps
import com.example.ui.components.rememberEngineTypeMetrics
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h892dp-xxhdpi")
class ArtworkVisibilityAndOnboardingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(OnboardingPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun sampleTrack() = Track(
        id = 77L,
        uri = "content://media/77",
        filePath = "/music/aurora.flac",
        title = "Northern Lights",
        artist = "Cinencci Ensemble",
        album = "Winter Sessions",
        durationMs = 210_000L,
        sampleRate = 96_000,
        bitDepth = 24,
        bitrateKbps = 2500,
        format = "FLAC",
        fileSizeBytes = 25_000_000L,
        signatureHash = "sig_77"
    )

    private fun sampleSignalPath() = SignalPathInfo(
        sourceFormat = "FLAC",
        sourceSpec = "96 kHz / 24-bit",
        engineMode = "AAudio",
        isBitPerfect = true,
        dspBypassed = true,
        audioFlingerBypassed = true,
        outputTarget = "USB DAC",
        outputSpec = "96 kHz / 24-bit",
        bufferLatencyMs = 4.0f
    )

    @Test
    fun `engine preferences store persists artwork mode and darkness level with legacy migration`() {
        val store = EnginePreferencesStore(context)
        val saved = AudiophileSettings(
            artworkVisibilityMode = ArtworkVisibilityMode.HIDDEN,
            artworkDarknessLevel = 0.82f,
            isNowPlayingArtworkDimEnabled = false
        )
        store.saveSettings(saved)

        val reloaded = store.loadSettings()
        assertEquals(ArtworkVisibilityMode.HIDDEN, reloaded.artworkVisibilityMode)
        assertEquals(0.82f, reloaded.artworkDarknessLevel, 0.001f)

        // Legacy JSON lacking artworkVisibilityMode migrates cleanly from isNowPlayingArtworkDimEnabled
        val legacyFalse = EnginePreferencesStore.deserialize("""{"isNowPlayingArtworkDimEnabled":false}""")
        assertEquals(ArtworkVisibilityMode.NORMAL, legacyFalse.artworkVisibilityMode)
        val legacyTrue = EnginePreferencesStore.deserialize("""{"isNowPlayingArtworkDimEnabled":true}""")
        assertEquals(ArtworkVisibilityMode.DIMMED, legacyTrue.artworkVisibilityMode)
    }

    @Test
    fun `artwork overlay settings block exposes organized controls and updates mode immediately`() {
        var mode by mutableStateOf(ArtworkVisibilityMode.DIMMED)
        var darkness by mutableStateOf(0.45f)
        var improveVisibility by mutableStateOf(true)

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(412.dp, 892.dp)) {
                    ArtworkOverlaySettingsBlock(
                        visibilityMode = mode,
                        darknessLevel = darkness,
                        isImproveVisibilityEnabled = improveVisibility,
                        previewTrack = sampleTrack(),
                        rawArtworkEnabled = false,
                        metrics = rememberEngineTypeMetrics(),
                        onToggleShowArtwork = { show ->
                            mode = if (show) ArtworkVisibilityMode.DIMMED else ArtworkVisibilityMode.HIDDEN
                        },
                        onDarknessLevelChange = { darkness = it },
                        onToggleImproveVisibility = { improveVisibility = it },
                        onSelectVisibilityMode = { mode = it }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_artwork_overlay_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_show_artwork_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_artwork_darkness_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_artwork_preview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_artwork_dim_switch").assertIsDisplayed()

        composeTestRule.onNodeWithTag("artwork_visibility_mode_normal").performClick()
        assertEquals(ArtworkVisibilityMode.NORMAL, mode)

        composeTestRule.onNodeWithTag("artwork_visibility_mode_hidden").performClick()
        assertEquals(ArtworkVisibilityMode.HIDDEN, mode)
    }

    @Test
    fun `now playing hides album artwork cleanly and promotes spectrum visualizer when enabled`() {
        var mode by mutableStateOf(ArtworkVisibilityMode.HIDDEN)
        var spectrumEnabled by mutableStateOf(false)

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(412.dp, 892.dp)) {
                    NowPlayingScreen(
                        currentTrack = sampleTrack(),
                        isPlaying = true,
                        positionMs = 20_000L,
                        durationMs = 210_000L,
                        signalPath = sampleSignalPath(),
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 1f,
                        analogVolumeDb = 0f,
                        isSpectrumVisualizerEnabled = spectrumEnabled,
                        artworkVisibilityMode = mode,
                        artworkDarknessLevel = 1f,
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

        // Hidden artwork + spectrum off: no artwork box, no empty visualizer stage, controls still accessible
        composeTestRule.onNodeWithTag("now_playing_album_art").assertDoesNotExist()
        composeTestRule.onNodeWithTag("now_playing_visualizer_stage").assertDoesNotExist()
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()

        // Hidden artwork + spectrum on: visualizer becomes primary visual element
        spectrumEnabled = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_album_art").assertDoesNotExist()
        composeTestRule.onNodeWithTag("now_playing_visualizer_stage").assertIsDisplayed()

        // Dimmed 100%: artwork exists with scrim overlay
        mode = ArtworkVisibilityMode.DIMMED
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_album_art").assertIsDisplayed()
        composeTestRule.onNodeWithTag("now_playing_artwork_scrim").assertIsDisplayed()

        // Normal: artwork exists without scrim overlay
        mode = ArtworkVisibilityMode.NORMAL
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_artwork_scrim").assertDoesNotExist()
    }

    @Test
    fun `onboarding preferences persist skip and dont show again independently`() {
        val store = OnboardingPreferencesStore(context)
        assertTrue(store.shouldShowOnLaunch())

        store.dontShowAgain = true
        assertFalse(store.shouldShowOnLaunch())
        assertFalse(store.hasCompletedTour)

        val reloaded = OnboardingPreferencesStore(context)
        assertTrue(reloaded.dontShowAgain)
        assertFalse(reloaded.hasCompletedTour)

        reloaded.dontShowAgain = false
        reloaded.hasCompletedTour = true
        assertFalse(reloaded.shouldShowOnLaunch())
    }

    @Test
    fun `tour steps adapt dynamically when radio streaming is excluded`() {
        val withRadio = buildOnboardingTourSteps(includeRadioStreaming = true)
        val withoutRadio = buildOnboardingTourSteps(includeRadioStreaming = false)

        assertEquals(5, withRadio.size)
        assertTrue(withRadio.any { it.id == "radio_streaming" })
        assertEquals(4, withoutRadio.size)
        assertFalse(withoutRadio.any { it.id == "radio_streaming" })
    }

    @Test
    fun `welcome and interactive tour overlays navigate steps and support skip and finish`() {
        val steps = buildOnboardingTourSteps(includeRadioStreaming = true)
        val registry = OnboardingAnchorRegistry()
        var stepIndex by mutableIntStateOf(0)
        var dontShow by mutableStateOf(false)
        var started = false
        var skipped = false
        var finished = false
        var showWelcome by mutableStateOf(true)

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(412.dp, 892.dp)) {
                    OnboardingWelcomeOverlay(
                        visible = showWelcome,
                        dontShowAgain = dontShow,
                        onToggleDontShowAgain = { dontShow = it },
                        onStartTour = {
                            started = true
                            showWelcome = false
                        },
                        onSkip = { skipped = true }
                    )
                    InteractiveNavigationTourOverlay(
                        visible = !showWelcome && !finished && !skipped,
                        steps = steps,
                        currentStepIndex = stepIndex,
                        anchorRegistry = registry,
                        dontShowAgain = dontShow,
                        onToggleDontShowAgain = { dontShow = it },
                        onPrevious = { if (stepIndex > 0) stepIndex-- },
                        onNext = { if (stepIndex < steps.lastIndex) stepIndex++ },
                        onSkipTour = { skipped = true },
                        onFinishTour = { finished = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("onboarding_welcome_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_dont_show_again_row").performClick()
        assertTrue(dontShow)
        composeTestRule.onNodeWithTag("onboarding_start_tour_button").performClick()
        assertTrue(started)

        composeTestRule.onNodeWithTag("onboarding_tour_progress").assertTextEquals("Step 1 of 5")
        composeTestRule.onNodeWithTag("onboarding_next_button").performClick()
        composeTestRule.onNodeWithTag("onboarding_tour_progress").assertTextEquals("Step 2 of 5")
        composeTestRule.onNodeWithText("Radio Streaming").assertIsDisplayed()

        composeTestRule.onNodeWithTag("onboarding_prev_button").performClick()
        composeTestRule.onNodeWithTag("onboarding_tour_progress").assertTextEquals("Step 1 of 5")

        repeat(4) {
            composeTestRule.onNodeWithTag("onboarding_next_button").performClick()
        }
        composeTestRule.onNodeWithTag("onboarding_tour_progress").assertTextEquals("Step 5 of 5")
        composeTestRule.onNodeWithTag("onboarding_finish_button").performClick()
        assertTrue(finished)
    }

    @Test
    fun `settings exposes compact engine artwork shortcut and help guidance tour replay`() {
        var tourReplayed = false

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(412.dp, 892.dp)) {
                    SettingsScreen(
                        settings = AudiophileSettings(),
                        onOutputEngineChange = {},
                        onToggleBitPerfect = {},
                        onToggleMmapExclusive = {},
                        onToggleBypassDsp = {},
                        onToggleGapless = {},
                        onLatencyProfileChange = {},
                        onToggleBypassVolume = {},
                        onStartApplicationTour = { tourReplayed = true }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("engine_artwork_overlay_shortcut")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("settings_application_tour_row")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertTrue(tourReplayed)
    }

    @Test
    fun `lyrics overlay renders cleanly with status bar hide lifecycle`() {
        var visible by mutableStateOf(true)
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                val listState = rememberLazyListState()
                SyncedLyricsOverlay(
                    visible = visible,
                    currentTrack = sampleTrack(),
                    lyricsList = listOf(LyricLine(0L, "First lyric line"), LyricLine(5000L, "Second lyric line")),
                    activeLyricIndex = 0,
                    lyricsListState = listState,
                    signalPath = sampleSignalPath(),
                    autoMmapLatencyCompMs = 0L,
                    lyricsAutoMmapSyncEnabled = true,
                    lyricsManualOffsetMs = 0L,
                    lyricsFontSizeSp = 16f,
                    onToggleLyricsAutoMmapSync = {},
                    onAdjustLyricsOffsetMs = {},
                    onResetLyricsOffset = {},
                    onAdjustLyricsFontSizeSp = {},
                    onResetLyricsFontSize = {},
                    onSeek = {},
                    onDismiss = { visible = false }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dedicated_fullscreen_lyrics_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("First lyric line").assertIsDisplayed()
    }
}
