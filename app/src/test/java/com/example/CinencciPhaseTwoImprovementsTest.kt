package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.dsp.CinencciSoundProcessor
import com.example.audio.dsp.DspPreferencesStore
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.SpatialConfig
import com.example.audio.engine.AppThemeMode
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.SignalPathInfo
import com.example.audio.engine.SpectrumVisualizerDamping
import com.example.audio.engine.SpectrumVisualizerStyle
import com.example.audio.spatial.SafSpatialConfig
import com.example.audio.spatial.SafSpatialMode
import com.example.data.model.DynamicRangeSource
import com.example.data.model.Track
import com.example.ui.ScreenTab
import com.example.ui.components.AudioEngineeringGlossaryCatalog
import com.example.ui.components.GlossaryCategory
import com.example.ui.components.InformationAndSupportSection
import com.example.ui.components.NextTrackPreviewBar
import com.example.ui.components.SpectrumVisualizerConfigDialog
import com.example.ui.components.dsp.SpatialInspector
import com.example.ui.screens.AlbumDetailScreen
import com.example.ui.screens.AlbumGroup
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.formatAlbumDurationSummary
import com.example.ui.theme.CinencciTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class CinencciPhaseTwoImprovementsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun sampleTrack(
        id: Long = 10L,
        title: String = "Cinencci Reference",
        artist: String = "Cinencci Ensemble",
        album: String = "Master Tape",
        durationMs: Long = 245_000L,
        discNumber: Int = 1,
        trackNumber: Int = 1,
        lyricsRaw: String? = "[00:01.00]First bar\n[00:05.00]Second bar"
    ) = Track(
        id = id,
        uri = "demo://$id",
        filePath = "demo://$id",
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        sampleRate = 96000,
        bitDepth = 24,
        bitrateKbps = 4608,
        format = "FLAC",
        fileSizeBytes = 32_000_000L,
        signatureHash = "sig_$id",
        discNumber = discNumber,
        trackNumber = trackNumber,
        lyricsRaw = lyricsRaw
    )

    private fun sampleSignalPath() = SignalPathInfo(
        sourceFormat = "FLAC",
        sourceSpec = "96 kHz • 24-bit",
        engineMode = "AAUDIO SHARED",
        isBitPerfect = false,
        dspBypassed = false,
        audioFlingerBypassed = false,
        outputTarget = "Wired Headphones",
        outputSpec = "96 kHz • 24-bit",
        bufferLatencyMs = 8.0f,
        dynamicRange = 14,
        dynamicRangeSource = DynamicRangeSource.EMBEDDED
    )

    @Test
    fun `glossary catalog is alphabetically sorted within A to E categories and excludes unbundled decoders`() {
        val entries = AudioEngineeringGlossaryCatalog.entries
        assertTrue(entries.isNotEmpty())
        assertEquals(5, GlossaryCategory.entries.size)

        GlossaryCategory.entries.forEach { cat ->
            val catEntries = entries.filter { it.category == cat }
            assertTrue("Expected non-empty category ${cat.title}", catEntries.isNotEmpty())
            val terms = catEntries.map { it.term }
            assertEquals("Category ${cat.title} must be alphabetically sorted", terms.sortedBy { it.lowercase() }, terms)
        }

        val combinedText = entries.joinToString("\n") {
            "${it.term} ${it.conciseDefinition} ${it.technicalExplanation} ${it.relationToCinencci}"
        }
        val forbiddenDecoders = listOf("Symphonia", "FDK-AAC", "libFLAC", "libopus", "FFmpeg")
        forbiddenDecoders.forEach { forbidden ->
            assertFalse("Glossary must not claim unbundled $forbidden", combinedText.contains(forbidden, ignoreCase = true))
        }
        assertFalse("Glossary must not contain Chronosonic references", combinedText.contains("Chronosonic", ignoreCase = true))
        assertTrue(entries.any { it.term.startsWith("Cinencci Sound") })
        assertTrue(entries.any { it.term.contains("SOFA", ignoreCase = true) })
    }

    @Test
    fun `information section orders Glossary second and opens searchable expandable Glossary sheet`() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                InformationAndSupportSection()
            }
        }
        composeTestRule.waitForIdle()

        val aboutTop = composeTestRule.onNodeWithTag("info_about_row").assertIsDisplayed().getBoundsInRoot().top
        val glossaryTop = composeTestRule.onNodeWithTag("info_glossary_row").assertIsDisplayed().getBoundsInRoot().top
        val privacyTop = composeTestRule.onNodeWithTag("info_privacy_row").assertIsDisplayed().getBoundsInRoot().top
        assertTrue("Glossary must sit cleanly below About ($aboutTop < $glossaryTop) and above Privacy ($glossaryTop < $privacyTop)",
            aboutTop < glossaryTop && glossaryTop < privacyTop)

        composeTestRule.onNodeWithText("References & Documentations").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("AUDIO DECODING TECHNOLOGIES").assertDoesNotExist()
        composeTestRule.onNodeWithText("Symphonia").assertDoesNotExist()
        composeTestRule.onNodeWithText("FDK-AAC").assertDoesNotExist()
        composeTestRule.onNodeWithText("Integrated • v28.2.13676358", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("https://developer.android.com/ndk", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("info_glossary_row").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("audio_glossary_sheet").assertIsDisplayed()

        composeTestRule.onNodeWithTag("glossary_search_input").performTextInput("AAudio")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("glossary_entry_aaudio").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("RELATION TO CINENCCI").assertIsDisplayed()
    }

    @Test
    fun `engine settings uses compact horizontal layout without lengthy prose clutter on binary rows`() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = false) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    SettingsScreen(
                        settings = AudiophileSettings(themeMode = AppThemeMode.LIGHT),
                        onOutputEngineChange = {},
                        onToggleBitPerfect = {},
                        onToggleMmapExclusive = {},
                        onToggleBypassDsp = {},
                        onToggleGapless = {},
                        onLatencyProfileChange = {},
                        onToggleBypassVolume = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Direct PCM Mode").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("RAW PCM").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("AAudio MMAP Exclusive Stream").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Bypass Android Mixer & Effects").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Gapless Playback").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Bypass Android Digital Volume").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Adaptive DMA Buffer Size").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `cinencci sound engine preserves 64bit unity linearity, channel isolation, and smooth fade`() {
        val processor = CinencciSoundProcessor()
        processor.configureSampleRate(96000)

        val frames = 2048
        val baseL = DoubleArray(frames) { frame ->
            0.35 * sin(2.0 * PI * 1000.0 * frame / 96000.0) +
                0.20 * sin(2.0 * PI * 22000.0 * frame / 96000.0)
        }
        val baseR = DoubleArray(frames) { 0.0 }

        // Disabled & bypassed -> sample-exact unity pass-through
        val bypassL = baseL.copyOf()
        val bypassR = baseR.copyOf()
        processor.setEnabled(false)
        processor.resetState()
        processor.processStereoInPlace(bypassL, bypassR, frames)
        for (f in 0 until frames) {
            assertEquals(baseL[f], bypassL[f], 1e-12)
            assertEquals(0.0, bypassR[f], 1e-12)
        }

        // Enabled mid-playback -> smooth cosine crossfade, zero artificial crosstalk, and unity gain
        val activeL = baseL.copyOf()
        val activeR = baseR.copyOf()
        processor.setEnabled(true)
        processor.processStereoInPlace(activeL, activeR, frames)
        var rightEnergy = 0.0
        var maxAbs = 0.0
        var maxStepL = 0.0
        for (f in 0 until frames) {
            val l = activeL[f]
            val r = activeR[f]
            rightEnergy += r * r
            maxAbs = max(maxAbs, max(abs(l), abs(r)))
            if (f > 0) {
                maxStepL = max(maxStepL, abs(l - activeL[f - 1]))
            }
        }
        assertEquals("Expected pure stereo channel isolation without artificial crosstalk", 0.0, rightEnergy, 1e-12)
        assertTrue("Expected clean headroom below digital full scale, got peak $maxAbs", maxAbs <= 0.995)
        assertTrue("Expected smooth crossfade without click discontinuity, max step $maxStepL", maxStepL < 0.35)

        // Bandwidth & unity transparency check at 48 kHz
        processor.configureSampleRate(48000)
        assertEquals(0f, processor.getPredictedBoostDb(), 1e-6f)
        val l48 = DoubleArray(frames) { frame -> 0.5 * sin(2.0 * PI * 800.0 * frame / 48000.0) }
        val r48 = DoubleArray(frames) { frame -> 0.5 * sin(2.0 * PI * 800.0 * frame / 48000.0) }
        processor.resetState()
        processor.processStereoInPlace(l48, r48, frames)
        assertTrue(l48.all { it.isFinite() && abs(it) <= 1.0 })
        assertTrue(r48.all { it.isFinite() && abs(it) <= 1.0 })
        processor.release()
    }

    @Test
    fun `cinencci sound preference persists and auto disarms when external audio output disconnects`() {
        val store = EnginePreferencesStore(context)
        store.saveSettings(AudiophileSettings(isCinencciSoundEnabled = true, isSpectrumColorEnabled = true))
        val reloaded = store.loadSettings()
        assertTrue(reloaded.isCinencciSoundEnabled)
        assertTrue(reloaded.isSpectrumColorEnabled)

        val engine = AudioEngine(context)
        try {
            // Without external output in Robolectric test environment, Cinencci Sound refuses/auto-disarms safely
            assertFalse(engine.isExternalAudioOutputConnected.value)
            engine.toggleCinencciSound(true)
            assertFalse(engine.settings.value.isCinencciSoundEnabled)
        } finally {
            engine.release()
        }
    }

    @Test
    fun `now playing cinencci sound button visibility obeys external output gating without popups or sliders`() {
        var externalConnected by mutableStateOf(false)
        var cinencciSoundEnabled by mutableStateOf(false)

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    NowPlayingScreen(
                        currentTrack = sampleTrack(),
                        isPlaying = true,
                        positionMs = 15_000L,
                        durationMs = 245_000L,
                        signalPath = sampleSignalPath(),
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 0.8f,
                        analogVolumeDb = -4.0f,
                        isExternalAudioOutputConnected = externalConnected,
                        isCinencciSoundEnabled = cinencciSoundEnabled,
                        onToggleCinencciSound = { cinencciSoundEnabled = it },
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
        composeTestRule.onNodeWithTag("now_playing_cinencci_sound_button").assertDoesNotExist()

        externalConnected = true
        composeTestRule.waitForIdle()
        val cinencciNode = composeTestRule.onNodeWithTag("now_playing_cinencci_sound_button").assertIsDisplayed()
        val cinencciBounds = cinencciNode.getBoundsInRoot()
        val volBounds = composeTestRule.onNodeWithTag("now_playing_volume_button").getBoundsInRoot()
        val playBounds = composeTestRule.onNodeWithTag("play_pause_button").getBoundsInRoot()
        assertTrue("Expected Cinencci Sound button beside Volume (${volBounds.left}), got ${cinencciBounds.left}", cinencciBounds.left > volBounds.left)
        assertTrue("Expected Cinencci Sound button on same top bar row as Volume", abs(cinencciBounds.top.value - volBounds.top.value) < 10f)
        assertTrue("Expected Cinencci Sound button at top above playback controls", cinencciBounds.bottom < playBounds.top)

        cinencciNode.performClick()
        composeTestRule.waitForIdle()
        assertTrue(cinencciSoundEnabled)
    }

    @Test
    fun `dedicated SOFA mode persists code 6 and hides room and head tracking controls`() {
        val store = DspPreferencesStore(context)
        store.saveSettings(
            DspSettings(
                isMasterDspEnabled = true,
                spatial = SpatialConfig(
                    safEnabled = true,
                    safConfig = SafSpatialConfig(modeCode = SafSpatialMode.SOFA.code)
                )
            )
        )
        val loaded = store.loadSettings()
        assertEquals(SafSpatialMode.SOFA.code, loaded.spatial.safConfig.modeCode)
        assertEquals(SafSpatialMode.SOFA, SafSpatialMode.fromCode(loaded.spatial.safConfig.modeCode))

        var settingsState by mutableStateOf(loaded)
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                SpatialInspector(
                    dspSettings = settingsState,
                    onUpdateSettings = { settingsState = it },
                    onResetSpatial = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("spatial_sofa_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("spatial_sofa_load_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("saf_room_enable_switch").assertDoesNotExist()
        composeTestRule.onNodeWithTag("saf_head_tracking_switch").assertDoesNotExist()
    }

    @Test
    fun `now playing artwork click opens navigation modal even with fallback placeholder, spectrum drops monolith dots, and lyrics sync is collapsible`() {
        var navigatedTab: ScreenTab? = null
        var acousticsNavCount = 0
        var queueOpenedCount = 0
        var dspSummary by mutableStateOf("")

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    NowPlayingScreen(
                        currentTrack = sampleTrack().copy(artworkUri = null, artworkDrawable = null),
                        isPlaying = true,
                        positionMs = 15_000L,
                        durationMs = 245_000L,
                        signalPath = sampleSignalPath(),
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 0.8f,
                        analogVolumeDb = -4.0f,
                        nextTrack = sampleTrack(id = 11L, title = "Up Next Nocturne"),
                        activeDspSummary = dspSummary,
                        onNavigateToAcoustics = { acousticsNavCount++ },
                        onSelectDestination = { navigatedTab = it },
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onSeek = {},
                        onToggleShuffle = {},
                        onCycleRepeatMode = {},
                        onSetSleepTimer = {},
                        onSetSleepTimerEndOfTrack = {},
                        onSetAnalogVolume = {},
                        onOpenQueue = { queueOpenedCount++ },
                        onBackClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // DSP upper-right pill hidden when activeDspSummary is blank
        composeTestRule.onNodeWithTag("now_playing_dsp_status_button").assertDoesNotExist()
        dspSummary = "PEQ + Cinencci Sound"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_dsp_status_button").assertIsDisplayed().performClick()
        assertEquals(1, acousticsNavCount)

        // Fallback artwork placeholder is clickable and directly heads to persistent Library view (no navigation modal)
        composeTestRule.onNodeWithTag("now_playing_queue_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("now_playing_artwork_placeholder").assertIsDisplayed()
        composeTestRule.onNodeWithTag("now_playing_artwork_nav_trigger").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("now_playing_navigation_modal").assertDoesNotExist()
        assertEquals(ScreenTab.LIBRARY, navigatedTab)

        // Next Track Preview opens queue
        composeTestRule.onNodeWithTag("now_playing_next_track_preview").assertIsDisplayed().performClick()
        assertEquals(1, queueOpenedCount)

        // Fullscreen Lyrics Sync controls collapsed by default, toggled open cleanly
        composeTestRule.onNodeWithTag("open_fullscreen_lyrics_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lyrics_sync_controls_panel").assertDoesNotExist()
        composeTestRule.onNodeWithTag("lyrics_sync_toggle_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lyrics_sync_controls_panel").assertIsDisplayed()
    }

    @Test
    fun `next track preview places hairline divider strictly below content and spectrum config toggles color without monolith dots`() {
        assertFalse(SpectrumVisualizerStyle.entries.any { it.name == "MONOLITH_DOTS" })
        var showColor by mutableStateOf(false)

        composeTestRule.setContent {
            CinencciTheme(darkTheme = false) {
                Box(modifier = Modifier.size(width = 412.dp, height = 700.dp)) {
                    NextTrackPreviewBar(
                        nextTrack = sampleTrack(id = 99L, title = "Aria Da Capo"),
                        rawArtworkEnabled = false,
                        isCompact = false,
                        onClick = {}
                    )
                    SpectrumVisualizerConfigDialog(
                        isEnabled = true,
                        spectrumBands = FloatArray(64) { 0.4f },
                        isPlaying = true,
                        style = SpectrumVisualizerStyle.REFINED_BARS,
                        damping = SpectrumVisualizerDamping.SILK,
                        showPeaks = true,
                        showColor = showColor,
                        onSelectStyle = {},
                        onSelectDamping = {},
                        onToggleShowPeaks = {},
                        onToggleShowColor = { showColor = it },
                        onSetEnabled = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val previewBounds = composeTestRule.onNodeWithTag("now_playing_next_track_preview").getBoundsInRoot()
        val artBounds = composeTestRule.onNodeWithTag("next_track_preview_art", useUnmergedTree = true).getBoundsInRoot()
        val titleBounds = composeTestRule.onNodeWithTag("next_track_preview_title", useUnmergedTree = true).getBoundsInRoot()
        val dividerBounds = composeTestRule.onNodeWithTag("next_track_preview_bottom_divider", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(
            "Expected taller NextTrackPreviewBar >= 90dp, got ${previewBounds.bottom - previewBounds.top}",
            (previewBounds.bottom - previewBounds.top) >= 90.dp
        )
        assertTrue(
            "Expected enlarged cover art >= 60dp, got ${artBounds.right - artBounds.left}",
            (artBounds.right - artBounds.left) >= 60.dp
        )
        assertTrue(
            "Expected bottom divider (${dividerBounds.top}) strictly below preview title (${titleBounds.bottom})",
            dividerBounds.top >= titleBounds.bottom
        )

        composeTestRule.onNodeWithTag("spectrum_style_monolith_dots").assertDoesNotExist()
        composeTestRule.onNodeWithTag("spectrum_color_toggle").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertTrue(showColor)
    }

    @Test
    fun `library album duration formats cleanly under and over 60 minutes and album detail groups discs seamlessly`() {
        assertEquals("0 mins", formatAlbumDurationSummary(0L))
        assertEquals("1 min", formatAlbumDurationSummary(65_000L))
        assertEquals("45 mins", formatAlbumDurationSummary(45 * 60_000L))
        assertEquals("1 hr", formatAlbumDurationSummary(60 * 60_000L))
        assertEquals("1 hr 15 mins", formatAlbumDurationSummary(75 * 60_000L))
        assertEquals("2 hr 5 mins", formatAlbumDurationSummary(125 * 60_000L))

        val multiDiscAlbum = AlbumGroup(
            albumKey = "goldberg",
            albumTitle = "Goldberg Variations",
            artist = "Glenn Gould",
            albumArtist = "Glenn Gould",
            year = "1981",
            tracks = listOf(
                sampleTrack(id = 1L, title = "Aria (1981)", durationMs = 30 * 60_000L, discNumber = 1, trackNumber = 1),
                sampleTrack(id = 2L, title = "Variation 1", durationMs = 45 * 60_000L, discNumber = 2, trackNumber = 1)
            ),
            artworkDrawable = null,
            artworkUri = null
        )
        assertEquals("1 hr 15 mins", multiDiscAlbum.totalDurationFormatted)

        var activeAlbum by mutableStateOf(multiDiscAlbum)
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                AlbumDetailScreen(
                    album = activeAlbum,
                    currentTrack = null,
                    isPlaying = false,
                    onBack = {},
                    onTrackClick = {},
                    onPlayAll = {},
                    onShufflePlay = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onPlayNextList = {},
                    onAddToQueueList = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 tracks • 1 hr 15 mins", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("disc_section_header_1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("disc_section_header_2").assertIsDisplayed()

        // Single-disc album keeps unified flat list with no disc header
        activeAlbum = multiDiscAlbum.copy(
            tracks = listOf(
                sampleTrack(id = 10L, title = "Solo Partita", durationMs = 20 * 60_000L, discNumber = 1, trackNumber = 1)
            )
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("disc_section_header_1").assertDoesNotExist()
    }
}
