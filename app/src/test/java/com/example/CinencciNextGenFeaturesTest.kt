package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.dsp.DspSettings
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.SignalPathInfo
import com.example.audio.radio.RadioCacheStore
import com.example.audio.radio.RadioPlaybackManager
import com.example.audio.radio.RadioStation
import com.example.audio.stems.StemSettings
import com.example.data.backup.BackupOperationResult
import com.example.data.backup.CinencciBackupManager
import com.example.data.db.AppDatabase
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrack
import com.example.data.model.Track
import com.example.ui.components.AudiophileHeader
import com.example.ui.screens.AcousticsScreen
import com.example.ui.theme.CinencciTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CinencciNextGenFeaturesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefsStore: EnginePreferencesStore
    private lateinit var radioCacheStore: RadioCacheStore
    private lateinit var backupManager: CinencciBackupManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("cinencci_engine_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("cinencci_radio_cache_v1", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsStore = EnginePreferencesStore(context)
        radioCacheStore = RadioCacheStore(context)
        backupManager = CinencciBackupManager(
            context = context,
            prefsStore = prefsStore,
            dspPresetDao = db.dspPresetDao(),
            playlistDao = db.playlistDao(),
            trackDao = db.trackDao(),
            radioCacheStore = radioCacheStore
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `simple mode defaults false and persists enabled state`() {
        val initial = prefsStore.loadSettings()
        assertFalse(initial.isSimpleModeEnabled)

        prefsStore.saveSettings(initial.copy(isSimpleModeEnabled = true))
        val reloaded = prefsStore.loadSettings()
        assertTrue(reloaded.isSimpleModeEnabled)
    }

    @Test
    fun `audiophile header hides signal path pill in simple mode`() {
        val sampleSignalPath = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "96kHz/24-bit",
            engineMode = "AAudio",
            isBitPerfect = true,
            dspBypassed = true,
            audioFlingerBypassed = true,
            outputTarget = "USB DAC",
            outputSpec = "96kHz/24-bit",
            bufferLatencyMs = 6.5f
        )

        composeTestRule.setContent {
            CinencciTheme {
                AudiophileHeader(
                    signalPath = sampleSignalPath,
                    isScanning = false,
                    queueCount = 3,
                    onScanClick = {},
                    onQueueClick = {},
                    onSignalPathClick = {},
                    isSimpleMode = true
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("signal_path_pill").assertDoesNotExist()
        composeTestRule.onNodeWithTag("header_media_scanner_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("header_queue_button").assertIsDisplayed()
    }

    @Test
    fun `audiophile header shows signal path pill in studio mode`() {
        val sampleSignalPath = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "96kHz/24-bit",
            engineMode = "AAudio",
            isBitPerfect = true,
            dspBypassed = true,
            audioFlingerBypassed = true,
            outputTarget = "USB DAC",
            outputSpec = "96kHz/24-bit",
            bufferLatencyMs = 6.5f
        )

        composeTestRule.setContent {
            CinencciTheme {
                AudiophileHeader(
                    signalPath = sampleSignalPath,
                    isScanning = false,
                    queueCount = 1,
                    onScanClick = {},
                    onQueueClick = {},
                    onSignalPathClick = {},
                    isSimpleMode = false
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("signal_path_pill").assertIsDisplayed()
    }

    @Test
    fun `acoustics screen in simple mode shows calm card and switches to studio mode`() {
        var switchedToStudio = false
        var cinencciSoundToggledTo: Boolean? = null

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = DspSettings(),
                    presets = emptyList(),
                    stemSettings = StemSettings(),
                    onUpdateDspSettings = {},
                    onSaveCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    onApplyDspPreset = {},
                    onUpdateStemSettings = {},
                    onResetStemNeutral = {},
                    isSimpleMode = true,
                    isCinencciSoundEnabled = false,
                    onToggleCinencciSound = { cinencciSoundToggledTo = it },
                    onSwitchToStudioMode = { switchedToStudio = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("acoustics_simple_mode_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("simple_mode_cinencci_sound_switch").performScrollTo().performClick()
        assertEquals(true, cinencciSoundToggledTo)

        composeTestRule.onNodeWithTag("switch_to_studio_mode_btn").performScrollTo().performClick()
        assertTrue(switchedToStudio)
    }

    @Test
    fun `backup and restore round trip preserves settings presets playlists and radio favorites`() = runBlocking {
        // Seed built-in & custom preset
        db.dspPresetDao().insertPreset(samplePreset(name = "Factory Flat", isBuiltIn = true))
        db.dspPresetDao().insertPreset(samplePreset(name = "Night Listening", isBuiltIn = false))

        // Seed tracks and playlist
        val track1Id = db.trackDao().insertTrack(
            Track(
                uri = "content://media/1",
                filePath = "/music/song1.flac",
                title = "Nocturne",
                artist = "Chopin",
                album = "Complete",
                durationMs = 240_000L,
                sampleRate = 96_000,
                bitDepth = 24,
                bitrateKbps = 2100,
                format = "FLAC",
                fileSizeBytes = 10_000_000L,
                signatureHash = "hash-1"
            )
        )
        val track2Id = db.trackDao().insertTrack(
            Track(
                uri = "content://media/2",
                filePath = "/music/song2.flac",
                title = "Clair de Lune",
                artist = "Debussy",
                album = "Suite",
                durationMs = 300_000L,
                sampleRate = 48_000,
                bitDepth = 24,
                bitrateKbps = 1500,
                format = "FLAC",
                fileSizeBytes = 8_000_000L,
                signatureHash = "hash-2"
            )
        )
        val track3Id = db.trackDao().insertTrack(
            Track(
                uri = "content://media/3",
                filePath = "/music/song3.flac",
                title = "Gymnopedie No. 1",
                artist = "Erik Satie",
                album = "Piano Works",
                durationMs = 210_000L,
                sampleRate = 44_100,
                bitDepth = 16,
                bitrateKbps = 900,
                format = "FLAC",
                fileSizeBytes = 5_000_000L,
                signatureHash = "hash-3"
            )
        )
        val playlistId = db.playlistDao().insertPlaylist(Playlist(name = "Late Evening", createdAt = 123456L))
        db.playlistDao().addTrackToPlaylist(PlaylistTrack(playlistId = playlistId, trackId = track1Id, position = 0))
        db.playlistDao().addTrackToPlaylist(PlaylistTrack(playlistId = playlistId, trackId = track2Id, position = 1))
        db.playlistDao().addTrackToPlaylist(PlaylistTrack(playlistId = playlistId, trackId = track3Id, position = 2))

        // Seed radio favorite
        radioCacheStore.toggleFavorite(
            RadioStation(
                stationUuid = "uuid-jazz-1",
                name = "Cinencci Jazz FM",
                streamUrl = "https://example.com/jazz.mp3"
            )
        )

        val settings = AudiophileSettings(isSimpleModeEnabled = true)
        val (json, summary) = backupManager.buildBackupJson(settings)

        assertTrue(summary.includesEngineSettings)
        assertEquals(1, summary.customPresetsCount) // built-in excluded
        assertEquals(1, summary.playlistsCount)
        assertEquals(1, summary.radioFavoritesCount)

        // Mutate JSON playlist track refs to verify all 3 matching tiers + missing count
        val root = JSONObject(json)
        val playlistArr = root.getJSONArray("playlists")
        val tracksArr = JSONArray().apply {
            // Match by signatureHash
            put(JSONObject().apply {
                put("signatureHash", "hash-1")
                put("filePath", "/other/path.flac")
                put("title", "Different")
                put("artist", "Different")
            })
            // Match by filePath
            put(JSONObject().apply {
                put("signatureHash", "nonexistent-hash")
                put("filePath", "/music/song2.flac")
                put("title", "Different")
                put("artist", "Different")
            })
            // Match by title + artist
            put(JSONObject().apply {
                put("signatureHash", "")
                put("filePath", "/moved/song3.flac")
                put("title", "gymnopedie no. 1")
                put("artist", "erik satie")
            })
            // Missing locally
            put(JSONObject().apply {
                put("signatureHash", "missing-hash")
                put("filePath", "/gone/missing.flac")
                put("title", "Ghost Track")
                put("artist", "Nobody")
            })
        }
        playlistArr.getJSONObject(0).put("tracks", tracksArr)

        var restoredSettings: AudiophileSettings? = null
        val reimportResult = backupManager.restoreFromJson(root.toString()) { restoredSettings = it }
        assertTrue(reimportResult is BackupOperationResult.Success)
        val reimportSummary = (reimportResult as BackupOperationResult.Success).data

        assertTrue(reimportSummary.restoredEngineSettings)
        assertEquals(true, restoredSettings?.isSimpleModeEnabled)
        assertEquals(0, reimportSummary.presetsAdded)
        assertEquals(1, reimportSummary.presetsSkippedDuplicates) // duplicate skipped
        assertEquals(1, reimportSummary.playlistsRestored)
        assertEquals(3, reimportSummary.playlistTracksMatched)
        assertEquals(1, reimportSummary.playlistTracksMissing)
        assertEquals(0, reimportSummary.radioFavoritesAdded) // already present

        val allPlaylists = db.playlistDao().getAllPlaylistsOnce()
        assertEquals(2, allPlaylists.size)
        assertTrue(allPlaylists.any { it.name == "Late Evening (2)" })
    }

    @Test
    fun `restore rejects invalid json wrong format and unsupported version without wiping data`() = runBlocking {
        prefsStore.saveSettings(AudiophileSettings(isSimpleModeEnabled = true))
        db.dspPresetDao().insertPreset(samplePreset(name = "Studio Warmth", isBuiltIn = false))
        radioCacheStore.toggleFavorite(
            RadioStation(stationUuid = "uuid-keep", name = "Keep Station", streamUrl = "https://example.com/keep.mp3")
        )

        val badJson = backupManager.restoreFromJson("{not valid json") {}
        assertTrue(badJson is BackupOperationResult.Error)

        val wrongFormat = backupManager.restoreFromJson("""{"format":"other_app","version":1}""") {}
        assertTrue(wrongFormat is BackupOperationResult.Error)

        val futureVersion = backupManager.restoreFromJson("""{"format":"cinencci_backup","version":99}""") {}
        assertTrue(futureVersion is BackupOperationResult.Error)

        assertTrue(prefsStore.loadSettings().isSimpleModeEnabled)
        assertEquals(1, db.dspPresetDao().getAllPresetsOnce().count { !it.isBuiltIn })
        assertEquals(1, radioCacheStore.loadFavoriteStations().size)
    }

    @Test
    fun `radio retry backoff is bounded exponential and favorites merge deduplicates`() {
        assertEquals(3, RadioPlaybackManager.MAX_RECONNECT_ATTEMPTS)
        assertEquals(2000L, RadioPlaybackManager.retryDelayMsForAttempt(1))
        assertEquals(4000L, RadioPlaybackManager.retryDelayMsForAttempt(2))
        assertEquals(8000L, RadioPlaybackManager.retryDelayMsForAttempt(3))
        assertEquals(8000L, RadioPlaybackManager.retryDelayMsForAttempt(10))

        radioCacheStore.toggleFavorite(
            RadioStation(stationUuid = "st-1", name = "One", streamUrl = "https://example.com/1.mp3")
        )
        val exported = radioCacheStore.exportFavoritesJsonArray()
        assertEquals(1, exported.length())

        val mergePayload = JSONArray().apply {
            put(exported.getJSONObject(0)) // duplicate
            put(JSONObject().apply {
                put("stationUuid", "st-2")
                put("name", "Two")
                put("streamUrl", "https://example.com/2.mp3")
            })
        }
        val added = radioCacheStore.mergeFavoriteStationsFromJson(mergePayload)
        assertEquals(1, added)
        assertEquals(2, radioCacheStore.loadFavoriteStations().size)
    }

    private fun samplePreset(name: String, isBuiltIn: Boolean) = DspPresetEntity(
        name = name,
        category = if (isBuiltIn) "Reference" else "Custom",
        isBuiltIn = isBuiltIn,
        is64Bit = true,
        peqGainsCsv = "0,0,0,0,0,0,0,0,0,0",
        peqFreqsCsv = "31,62,125,250,500,1000,2000,4000,8000,16000",
        peqQsCsv = "1,1,1,1,1,1,1,1,1,1",
        convolutionProfile = "Flat Reference",
        crossfeedEnabled = false,
        crossfeedLevelDb = -6f,
        balanceTrimDb = 0f,
        replayGainPreampDb = 0f
    )
}
