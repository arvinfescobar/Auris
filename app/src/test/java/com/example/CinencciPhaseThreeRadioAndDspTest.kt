package com.example

import android.app.Application
import android.content.Context
import android.media.AudioFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.dsp.CinencciSoundProcessor
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.DsdPlaybackMode
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.SignalPathInfo
import com.example.audio.hal.DirectHalManager
import com.example.audio.radio.InternetRadioAvailability
import com.example.audio.radio.RadioBrowserStationDto
import com.example.audio.radio.RadioCacheStore
import com.example.audio.radio.RadioCategory
import com.example.audio.radio.RadioDspStatus
import com.example.audio.radio.RadioPlaybackState
import com.example.audio.radio.RadioPlaylistResolver
import com.example.audio.radio.RadioStation
import com.example.data.model.Track
import com.example.ui.MainViewModel
import com.example.ui.ScreenTab
import com.example.ui.components.BottomNavBar
import com.example.ui.components.InformationAndSupportSection
import com.example.ui.components.MiniPlayerBar
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CinencciTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h980dp")
class CinencciPhaseThreeRadioAndDspTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("cinencci_radio_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun sampleTrack(): Track = Track(
        id = 101L,
        uri = "content://media/external/audio/media/101",
        filePath = "/storage/emulated/0/Music/Reference.flac",
        title = "Reference Master",
        artist = "Studio Trio",
        album = "Precision Sessions",
        durationMs = 240_000L,
        sampleRate = 96000,
        bitDepth = 24,
        bitrateKbps = 4608,
        format = "FLAC",
        fileSizeBytes = 64_000_000L,
        signatureHash = "ref_101",
        lyricsRaw = "[00:05.00]Sample synced lyric"
    )

    private fun sampleSignalPath(): SignalPathInfo = SignalPathInfo(
        sourceFormat = "FLAC",
        sourceSpec = "96 kHz • 24-bit",
        engineMode = "AAUDIO SHARED",
        isBitPerfect = false,
        dspBypassed = false,
        audioFlingerBypassed = false,
        outputTarget = "Wired Headphones",
        outputSpec = "96 kHz • 24-bit",
        bufferLatencyMs = 8.0f
    )

    private fun sampleStations(): List<RadioStation> = listOf(
        RadioStation(
            stationUuid = "ph-wish-1075",
            name = "Wish 107.5",
            streamUrl = "https://stream.example.ph/wish1075",
            country = "Philippines",
            countryCode = "PH",
            stateOrRegion = "Metro Manila",
            tags = "music,pop,opm",
            codec = "AAC",
            bitrateKbps = 128
        ),
        RadioStation(
            stationUuid = "intl-swiss-jazz",
            name = "Radio Swiss Jazz",
            streamUrl = "https://stream.example.ch/swissjazz",
            country = "Switzerland",
            countryCode = "CH",
            stateOrRegion = "Basel",
            tags = "jazz,classic jazz",
            codec = "MP3",
            bitrateKbps = 128
        ),
        RadioStation(
            stationUuid = "bbc-world-news",
            name = "World News Service",
            streamUrl = "https://stream.example.uk/news",
            country = "United Kingdom",
            countryCode = "GB",
            tags = "news,talk",
            codec = "AAC",
            bitrateKbps = 96
        )
    )

    @Test
    fun dsdResolutionAwarePlannerPicksOptimalDecimationRateWithoutDownsamplingBelowDeviceCap() {
        // DSD64 -> 176.4 kHz when USB DAC supports 176.4 kHz
        val dsd64Usb = DirectHalManager.planDsdOutput(
            dsdSampleRateHz = 2_822_400,
            dsdMultiplier = 64,
            preferredMode = DsdPlaybackMode.PCM_DECIMATION,
            outputEngine = OutputEngineType.USB_DAC_NATIVE,
            isProcessingActive = false,
            isSoftwareVolumeUnity = true,
            usbSupportsRawDsd = false,
            usbRawDsdRatesHz = intArrayOf(),
            usbPcmRatesHz = intArrayOf(44100, 48000, 88200, 96000, 176400, 352800),
            usbMaxPcmBitDepth = 32,
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_32BIT),
            deviceSampleRatesHz = intArrayOf(44100, 48000, 88200, 96000, 176400, 352800),
            isBluetoothRoute = false,
            isUsbRoute = true
        )
        assertEquals(176400, dsd64Usb.targetSampleRateHz)

        // DSD256 -> 352.8 kHz or 705.6 kHz when USB DAC supports DXD / 705.6k
        val dsd256Usb = DirectHalManager.planDsdOutput(
            dsdSampleRateHz = 11_289_600,
            dsdMultiplier = 256,
            preferredMode = DsdPlaybackMode.PCM_DECIMATION,
            outputEngine = OutputEngineType.USB_GENERIC_LIBUSB,
            isProcessingActive = true,
            isSoftwareVolumeUnity = true,
            usbSupportsRawDsd = false,
            usbRawDsdRatesHz = intArrayOf(),
            usbPcmRatesHz = intArrayOf(44100, 48000, 176400, 352800, 705600),
            usbMaxPcmBitDepth = 32,
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_32BIT),
            deviceSampleRatesHz = intArrayOf(44100, 48000, 176400, 352800, 705600),
            isBluetoothRoute = false,
            isUsbRoute = true
        )
        assertEquals(705600, dsd256Usb.targetSampleRateHz)

        // Bluetooth caps safely <= 96 kHz
        val dsdBt = DirectHalManager.planDsdOutput(
            dsdSampleRateHz = 5_644_800,
            dsdMultiplier = 128,
            preferredMode = DsdPlaybackMode.PCM_DECIMATION,
            outputEngine = OutputEngineType.BLUETOOTH_A2DP,
            isProcessingActive = false,
            isSoftwareVolumeUnity = true,
            usbSupportsRawDsd = false,
            usbRawDsdRatesHz = intArrayOf(),
            usbPcmRatesHz = intArrayOf(),
            usbMaxPcmBitDepth = 24,
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_16BIT),
            deviceSampleRatesHz = intArrayOf(44100, 48000, 88200, 96000),
            isBluetoothRoute = true,
            isUsbRoute = false
        )
        assertTrue(dsdBt.targetSampleRateHz <= 96000)
    }

    @Test
    fun cinencciSound64BitCoherentThdPlusNSurpassesAfeAt44kThrough192k() {
        for (sr in listOf(44100, 48000, 96000, 192000)) {
            val result = CinencciSoundProcessor.measureThdPlusN(sampleRateHz = sr)
            assertTrue(
                "Expected <= 0.00010% THD+N at $sr Hz (AFE reference 0.00025%), got ${result.thdPlusNPercent}%",
                result.thdPlusNPercent <= 0.00010
            )
            assertTrue(
                "Expected THD+N dB <= -120 dB at $sr Hz, got ${result.thdPlusNDb}",
                result.thdPlusNDb <= -120.0
            )
            val proc = CinencciSoundProcessor().apply { configureSampleRate(sr) }
            assertEquals(0.0, proc.getPredictedBoostDb().toDouble(), 1e-6)
            proc.release()
        }
    }

    @Test
    fun radioPlaylistResolverParsesPlsAndM3uFormatsAccurately() {
        val plsBody = """
            [playlist]
            NumberOfEntries=2
            File1=https://icecast.example.org:8443/live.aac
            Title1=Main Feed
            File2=http://backup.example.org/stream
        """.trimIndent()
        val plsUrls = RadioPlaylistResolver.extractStreamUrlsFromPlaylist(plsBody)
        assertEquals(
            listOf(
                "https://icecast.example.org:8443/live.aac",
                "http://backup.example.org/stream"
            ),
            plsUrls
        )

        val m3uBody = """
            #EXTM3U
            #EXTINF:-1,Chill Stream
            sub/live128.aac
            #EXTINF:-1,Backup
            https://cdn.example.net/stream.mp3
        """.trimIndent()
        val m3uUrls = RadioPlaylistResolver.extractStreamUrlsFromPlaylist(
            bodyText = m3uBody,
            baseUrl = "https://radio.example.net/playlists/main.m3u8"
        )
        assertEquals(
            listOf(
                "https://radio.example.net/playlists/sub/live128.aac",
                "https://cdn.example.net/stream.mp3"
            ),
            m3uUrls
        )
    }

    @Test
    fun radioCacheStoreAndCategoryFilteringWorkOfflineAndPreserveFavorites() {
        val store = RadioCacheStore(context)
        val stations = sampleStations()
        store.saveCachedStations(stations, syncedEpochMs = 1_700_000_000_000L)

        val nowFav = store.toggleFavorite(stations[0])
        assertTrue(nowFav)
        store.recordRecentlyPlayed(stations[1], timestampMs = 1_700_000_005_000L)

        val cached = store.loadCachedStations()
        assertEquals(3, cached.stations.size)
        val reloadedWish = cached.stations.first { it.stationUuid == "ph-wish-1075" }
        assertTrue(reloadedWish.isFavorite)
        assertTrue(reloadedWish.matchesCategory(RadioCategory.PHILIPPINES))
        assertTrue(reloadedWish.matchesCategory(RadioCategory.FAVORITES))
        assertTrue(reloadedWish.matchesCategory(RadioCategory.POP))

        val reloadedJazz = cached.stations.first { it.stationUuid == "intl-swiss-jazz" }
        assertTrue(reloadedJazz.matchesCategory(RadioCategory.INTERNATIONAL))
        assertTrue(reloadedJazz.matchesCategory(RadioCategory.JAZZ))
        assertTrue(reloadedJazz.matchesCategory(RadioCategory.RECENT))
        assertTrue(reloadedJazz.matchesQuery("Basel"))

        // DTO mapping rejects non-HTTP schemes safely
        val validDto = RadioBrowserStationDto(
            stationUuid = "dto-1",
            name = "DZMM",
            urlResolved = "https://dzmm.example.ph/audio.aac",
            countryCode = "ph",
            codec = "aac",
            bitrate = 128
        )
        val invalidDto = RadioBrowserStationDto(
            stationUuid = "dto-bad",
            name = "Bad",
            urlResolved = "file:///tmp/evil.mp3"
        )
        assertNotNull(validDto.toDomain())
        assertEquals("PH", validDto.toDomain()?.countryCode)
        assertEquals(null, invalidDto.toDomain())
    }

    @Test
    fun mainViewModelMutualExclusionBetweenRadioDeckAndLocalPlayback() {
        val vm = MainViewModel(context as Application)
        assertEquals(ScreenTab.LIBRARY, vm.currentTab.value)
        assertTrue(vm.isRadioDeckSelected.value)

        val track = sampleTrack()
        vm.playTrack(track)
        assertFalse(vm.isRadioDeckSelected.value)
        assertFalse(vm.radioState.value.isRadioModeActive)

        vm.openRadioDeckFromNav()
        assertEquals(ScreenTab.NOW_PLAYING, vm.currentTab.value)
        assertTrue(vm.isRadioDeckSelected.value)
    }

    @Test
    fun primaryBottomNavStartsWithRadioStreamingAndPreservesOrder() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                BottomNavBar(
                    currentTab = ScreenTab.NOW_PLAYING,
                    onTabSelected = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("nav_now_playing").assertIsDisplayed()
        composeTestRule.onNodeWithText("Radio Streaming").assertIsDisplayed()
        composeTestRule.onNodeWithText("Library").assertIsDisplayed()
        composeTestRule.onNodeWithText("Acoustics").assertIsDisplayed()
        composeTestRule.onNodeWithText("Engine").assertIsDisplayed()
    }

    @Test
    fun nowPlayingRadioViewHidesLocalOnlyControlsAndKeepsUniversalAudioTools() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    NowPlayingScreen(
                        currentTrack = sampleTrack(),
                        isPlaying = true,
                        positionMs = 12_000L,
                        durationMs = 240_000L,
                        signalPath = sampleSignalPath(),
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 1f,
                        analogVolumeDb = 0f,
                        isExternalAudioOutputConnected = true,
                        isCinencciSoundEnabled = false,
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
                        onBackClick = {},
                        isRadioView = true,
                        radioState = RadioPlaybackState(
                            isRadioModeActive = true,
                            internetAvailability = InternetRadioAvailability.AVAILABLE,
                            dspStatus = RadioDspStatus.DSP_VERIFIED,
                            isPlaying = true,
                            activeStation = sampleStations().first(),
                            compatibleStationCount = sampleStations().size
                        ),
                        radioStations = sampleStations(),
                        radioCategory = RadioCategory.ALL
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Local-only controls are contextually hidden in Radio view
        assertEquals(0, composeTestRule.onAllNodesWithTag("open_fullscreen_lyrics_button").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("ab_loop_button").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("speed_button").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("bookmarks_button").fetchSemanticsNodes().size)

        // Universal tools stay available
        composeTestRule.onNodeWithTag("now_playing_spectrum_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sleep_timer_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("now_playing_volume_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("now_playing_cinencci_sound_button").assertIsDisplayed()

        // Truthful Radio badges & directory search
        assertEquals(0, composeTestRule.onAllNodesWithTag("radio_fm_badge").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("radio_internet_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("radio_compatibility_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("INTERNET RADIO AVAILABLE").assertIsDisplayed()
        composeTestRule.onNodeWithText("DSP VERIFIED").assertIsDisplayed()
        composeTestRule.onNodeWithTag("radio_search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("radio_station_ph-wish-1075").assertIsDisplayed()
    }

    @Test
    fun nowPlayingLocalViewUsesSleekSeekBarWithLoopPinsAndRadioMiniPlayerWorks() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.size(width = 412.dp, height = 980.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        NowPlayingScreen(
                            currentTrack = sampleTrack(),
                            isPlaying = true,
                            positionMs = 45_000L,
                            durationMs = 240_000L,
                            signalPath = sampleSignalPath(),
                            repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                            isShuffle = false,
                            sleepTimerRemainingSec = null,
                            analogVolumeFraction = 1f,
                            analogVolumeDb = 0f,
                            isLoopActive = true,
                            loopStartMs = 30_000L,
                            loopEndMs = 90_000L,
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
                            onBackClick = {},
                            isRadioView = false
                        )
                    }
                    MiniPlayerBar(
                        track = null,
                        isPlaying = true,
                        radioState = RadioPlaybackState(
                            isRadioModeActive = true,
                            isPlaying = true,
                            activeStation = sampleStations().first(),
                            liveIcyTitle = "Live OPM Session"
                        ),
                        onBarClick = {},
                        onTogglePlayPause = {},
                        onSkipNext = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("playback_scrubber").assertIsDisplayed()
        composeTestRule.onNodeWithTag("seek_marker_pin_a").assertIsDisplayed()
        composeTestRule.onNodeWithTag("seek_marker_pin_b").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wish 107.5").assertIsDisplayed()
        composeTestRule.onNodeWithText("Live OPM Session").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mini_next_button").assertIsDisplayed()
    }

    @Test
    fun settingsScreenOmits1080pWidgetsAndPrivacySheetDisclosesRadioConnections() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.size(width = 412.dp, height = 892.dp)
                ) {
                    SettingsScreen(
                        settings = AudiophileSettings(themeMode = com.example.audio.engine.AppThemeMode.MATERIAL_YOU),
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
        assertEquals(0, composeTestRule.onAllNodesWithText("1080p", substring = true).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("info_privacy_row").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("PRIVACY POLICY").assertIsDisplayed()
        composeTestRule.onNodeWithText("Radio Browser", substring = true).assertIsDisplayed()
    }

    @Test
    fun radioViewAllowsSwitchingToLocalAudioAndNavigatingDirectlyToLibrary() {
        var switchedToLocal = false
        var selectedDestination: ScreenTab? = null
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    NowPlayingScreen(
                        currentTrack = null,
                        isPlaying = false,
                        positionMs = 0L,
                        durationMs = 0L,
                        signalPath = sampleSignalPath(),
                        repeatMode = PlaybackRepeatMode.REPEAT_OFF,
                        isShuffle = false,
                        sleepTimerRemainingSec = null,
                        analogVolumeFraction = 1f,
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
                        onBackClick = {},
                        onSelectDestination = { selectedDestination = it },
                        onSwitchViewMode = { if (!it) switchedToLocal = true },
                        isRadioView = true,
                        radioState = RadioPlaybackState(
                            isRadioModeActive = true,
                            internetAvailability = InternetRadioAvailability.AVAILABLE,
                            dspStatus = RadioDspStatus.DSP_VERIFIED
                        ),
                        radioStations = sampleStations(),
                        radioCategory = RadioCategory.ALL
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        // When no local track is loaded, tapping Local Audio navigates to Library
        composeTestRule.onNodeWithTag("radio_deck_mode_local").assertIsDisplayed().performClick()
        assertEquals(ScreenTab.LIBRARY, selectedDestination)
        assertFalse(switchedToLocal)

        // Direct Library pill also routes cleanly to Library
        selectedDestination = null
        composeTestRule.onNodeWithTag("radio_deck_open_library_pill").assertIsDisplayed().performClick()
        assertEquals(ScreenTab.LIBRARY, selectedDestination)
    }
}
