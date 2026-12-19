package com.example

import android.content.Context
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.audio.bluetooth.BluetoothBondConnectionState
import com.example.audio.bluetooth.BluetoothDeviceCategory
import com.example.audio.bluetooth.BluetoothDiscoveryStatus
import com.example.audio.bluetooth.BluetoothPermissionState
import com.example.audio.bluetooth.NearbyBluetoothDevice
import com.example.audio.bluetooth.PairedBluetoothAudioDevice
import com.example.audio.bluetooth.PreferredBluetoothDeviceState
import com.example.audio.dsp.AudioOutputCategory
import com.example.audio.dsp.DeviceEqProfile
import com.example.audio.dsp.DeviceEqProfileStore
import com.example.audio.dsp.DeviceOutputIdentity
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.SignalPathInfo
import com.example.data.model.SmartPlaylistRule
import com.example.data.model.SmartPlaylistSort
import com.example.data.model.SmartPlaylistStore
import com.example.data.model.SmartPlaylistsDefaults
import com.example.data.model.Track
import com.example.ui.components.BluetoothConnectionSheet
import com.example.ui.components.PlaybackQueueSheet
import com.example.ui.components.SyncedLyricsOverlay
import com.example.ui.components.dsp.DeviceEqProfilesCard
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
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class DeviceProfilesAndEnhancementsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(DeviceEqProfileStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(SmartPlaylistStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun sampleTrack(
        id: Long,
        title: String,
        sampleRate: Int = 96000,
        bitDepth: Int = 24,
        format: String = "FLAC",
        isHiRes: Boolean = true,
        durationMs: Long = 240_000L,
        dr: Int? = 12,
        lyrics: String? = null
    ) = Track(
        id = id,
        uri = "demo://track_$id",
        filePath = "demo://track_$id",
        title = title,
        artist = "Artist $id",
        album = "Album $id",
        durationMs = durationMs,
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        bitrateKbps = 2304,
        format = format,
        fileSizeBytes = 12_000_000L,
        signatureHash = "sig_t_$id",
        dynamicRangeScore = dr,
        isHiRes = isHiRes,
        lyricsRaw = lyrics
    )

    @Test
    fun `device eq profile store persists profiles resolves output keys and respects auto switch toggle`() {
        val store = DeviceEqProfileStore(context)
        assertTrue(store.isAutoSwitchEnabled())

        val btIdentity = DeviceEqProfileStore.resolveActiveDeviceIdentity(
            btConnected = true,
            btAddress = "aa:bb:cc:dd:ee:ff",
            btName = "Sony WH-1000XM5",
            usbConnected = false,
            usbVendorId = null,
            usbProductId = null,
            usbName = null,
            routeLabel = "Bluetooth A2DP"
        )
        assertEquals("bt:AA:BB:CC:DD:EE:FF", btIdentity.key)
        assertEquals(AudioOutputCategory.BLUETOOTH, btIdentity.category)

        val usbIdentity = DeviceEqProfileStore.resolveActiveDeviceIdentity(
            btConnected = false,
            btAddress = null,
            btName = null,
            usbConnected = true,
            usbVendorId = 0x2972,
            usbProductId = 0x0047,
            usbName = "FiiO K7",
            routeLabel = "USB DAC"
        )
        assertEquals("usb:2972:47", usbIdentity.key)
        assertEquals(AudioOutputCategory.USB, usbIdentity.category)

        store.saveProfile(
            DeviceEqProfile(
                deviceKey = btIdentity.key,
                displayName = btIdentity.displayName,
                category = btIdentity.category,
                presetId = 10L,
                presetName = "Harman Bass"
            )
        )
        val found = store.findProfileForDevice(btIdentity.key)
        assertNotNull(found)
        assertEquals("Harman Bass", found?.presetName)

        store.setProfileAutoApply(btIdentity.key, false)
        assertFalse(store.findProfileForDevice(btIdentity.key)!!.autoApply)

        store.setAutoSwitchEnabled(false)
        assertFalse(store.isAutoSwitchEnabled())

        assertTrue(store.removeProfile(btIdentity.key).isEmpty())
    }

    @Test
    fun `device eq profiles card expands cleanly and triggers save current preset action`() {
        var saveClicked = false
        val device = DeviceOutputIdentity("bt:11:22", "Focal Bathys", AudioOutputCategory.BLUETOOTH)
        val preset = DspPresetEntity(
            id = 5L,
            name = "Reference Flat",
            category = "Studio",
            peqGainsCsv = "0,0,0",
            peqFreqsCsv = "60,1000,8000",
            peqQsCsv = "1,1,1"
        )
        composeTestRule.setContent {
            CinencciTheme {
                DeviceEqProfilesCard(
                    activeDevice = device,
                    profiles = emptyList(),
                    presets = listOf(preset),
                    activePresetId = 5L,
                    activePresetName = "Reference Flat",
                    isAutoSwitchEnabled = true,
                    onToggleAutoSwitch = {},
                    onAssignPresetToDevice = { _, _ -> },
                    onAssignCurrentPresetToActiveDevice = { saveClicked = true },
                    onToggleProfileAutoApply = { _, _ -> },
                    onRemoveProfile = {},
                    onApplyPresetByProfile = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("device_eq_profiles_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("device_eq_profiles_toggle").performClick()
        composeTestRule.onNodeWithTag("device_eq_save_current_btn").assertIsDisplayed().performClick()
        assertTrue(saveClicked)
    }

    @Test
    fun `bluetooth sheet shows active device banner and pair connect button for discovered devices`() {
        var pairedAddr: String? = null
        val pairedActive = PairedBluetoothAudioDevice(
            address = "AA:11:22:33:44:55",
            name = "Sennheiser Momentum 4",
            category = BluetoothDeviceCategory.HEADPHONES,
            bondState = 12,
            connectionState = BluetoothBondConnectionState.PAIRED_CONNECTED,
            profileSummary = "A2DP",
            isPreferred = true
        )
        val nearby = NearbyBluetoothDevice(
            address = "BB:22:33:44:55:66",
            name = "Bose QC Ultra",
            category = BluetoothDeviceCategory.HEADPHONES,
            isLikelyAudio = true,
            bondStateLabel = "Not Paired",
            rssiDbm = -58
        )
        composeTestRule.setContent {
            CinencciTheme {
                BluetoothConnectionSheet(
                    connectedDevice = null,
                    pairedDevices = listOf(pairedActive),
                    unclassifiedPairedDevices = emptyList(),
                    excludedNonAudioCount = 0,
                    nearbyDevices = listOf(nearby),
                    discoveryStatus = BluetoothDiscoveryStatus.STOPPED,
                    discoveryError = null,
                    permissionState = BluetoothPermissionState(
                        isBluetoothSupported = true,
                        isBluetoothEnabled = true,
                        hasConnectPermission = true,
                        hasScanPermission = true
                    ),
                    preferredDeviceState = PreferredBluetoothDeviceState(
                        address = pairedActive.address,
                        name = pairedActive.name,
                        category = pairedActive.category,
                        isMonitoringEnabled = true,
                        connectionState = BluetoothBondConnectionState.PAIRED_CONNECTED
                    ),
                    isPreferredMonitoringEnabled = true,
                    isAutoPauseOnInterruptionEnabled = true,
                    lastInterruptionNote = null,
                    onConnectPermissionResult = {},
                    onScanPermissionResult = {},
                    onSelectPreferred = {},
                    onClearPreferred = {},
                    onTogglePreferredMonitoring = {},
                    onDismissLegacyMigrationNotice = {},
                    onToggleAutoPauseOnInterruption = {},
                    onStartScan = {},
                    onStopScan = {},
                    onRefreshScan = {},
                    onPairDevice = { pairedAddr = it },
                    onRefresh = {},
                    onSheetClosed = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("bt_tab_paired").performClick()
        composeTestRule.onNodeWithTag("bt_active_summary_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("ACTIVE").assertIsDisplayed()

        composeTestRule.onNodeWithTag("bt_tab_nearby").performClick()
        composeTestRule.onNodeWithTag("bt_pair_device_${nearby.address}").assertIsDisplayed().performClick()
        assertEquals(nearby.address, pairedAddr)
    }

    @Test
    fun `lyrics overlay exposes expandable offset slider and typography controls`() {
        var lastOffsetDelta = 0L
        var lastAlign = ""
        var lastWeight = 0
        val track = sampleTrack(1L, "Test Song", lyrics = "[00:01.00]Hello\n[00:05.00]World")
        val path = SignalPathInfo(
            sourceFormat = "FLAC",
            sourceSpec = "24/96",
            engineMode = "Direct",
            isBitPerfect = false,
            dspBypassed = true,
            audioFlingerBypassed = false,
            outputTarget = "Speaker",
            outputSpec = "48 kHz",
            bufferLatencyMs = 10f
        )
        composeTestRule.setContent {
            CinencciTheme {
                SyncedLyricsOverlay(
                    visible = true,
                    currentTrack = track,
                    lyricsList = track.parseLyrics(),
                    activeLyricIndex = 0,
                    lyricsListState = rememberLazyListState(),
                    signalPath = path,
                    autoMmapLatencyCompMs = 12L,
                    lyricsAutoMmapSyncEnabled = true,
                    lyricsManualOffsetMs = 0L,
                    lyricsFontSizeSp = 16f,
                    onToggleLyricsAutoMmapSync = {},
                    onAdjustLyricsOffsetMs = { lastOffsetDelta = it },
                    onResetLyricsOffset = {},
                    onAdjustLyricsFontSizeSp = {},
                    onResetLyricsFontSize = {},
                    onSetLyricsTextAlign = { lastAlign = it },
                    onSetLyricsFontWeight = { lastWeight = it },
                    onSeek = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("lyrics_sync_toggle_button").performClick()
        composeTestRule.onNodeWithTag("lyrics_offset_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("lyrics_delay_step_500").performClick()
        assertEquals(500L, lastOffsetDelta)
        composeTestRule.onNodeWithTag("lyrics_drawer_tab_style").performClick()
        composeTestRule.onNodeWithTag("lyrics_align_left").performClick()
        assertEquals("LEFT", lastAlign)
        composeTestRule.onNodeWithTag("lyrics_weight_bold").performClick()
        assertEquals(700, lastWeight)
    }

    @Test
    fun `smart playlists evaluate rules accurately and persist custom rules`() {
        val tracks = listOf(
            sampleTrack(1L, "Alpha HiRes", sampleRate = 192000, bitDepth = 24, format = "FLAC", isHiRes = true, durationMs = 420_000L, dr = 14, lyrics = "[00:01.00]Line"),
            sampleTrack(2L, "Beta CD", sampleRate = 44100, bitDepth = 16, format = "MP3", isHiRes = false, durationMs = 180_000L, dr = 7),
            sampleTrack(3L, "Gamma DSD", sampleRate = 2_822_400, bitDepth = 1, format = "DSF", isHiRes = true, durationMs = 300_000L, dr = 12)
        )
        val builtIns = SmartPlaylistsDefaults.builtInRules().associateBy { it.id }
        assertEquals(listOf(3L, 1L), builtIns["smart_hi_res"]!!.evaluate(tracks).map { it.id })
        assertEquals(listOf(3L), builtIns["smart_dsd"]!!.evaluate(tracks).map { it.id })
        assertEquals(listOf(1L), builtIns["smart_lyrics"]!!.evaluate(tracks).map { it.id })
        assertEquals(listOf(1L), builtIns["smart_long_sessions"]!!.evaluate(tracks).map { it.id })

        val store = SmartPlaylistStore(context)
        val custom = SmartPlaylistRule(
            id = "custom_flac",
            name = "FLAC Only",
            description = "FLAC format",
            formatContains = "FLAC",
            sort = SmartPlaylistSort.TITLE
        )
        store.saveCustomRule(custom)
        val reloaded = store.loadCustomRules()
        assertEquals(1, reloaded.size)
        assertEquals(listOf(1L), reloaded.first().evaluate(tracks).map { it.id })
        assertTrue(store.deleteCustomRule("custom_flac").isEmpty())
    }

    @Test
    fun `playback queue sheet supports multi select bulk play next and remove`() {
        val queue = listOf(
            sampleTrack(1L, "Track One"),
            sampleTrack(2L, "Track Two"),
            sampleTrack(3L, "Track Three")
        )
        var removedIndices: Set<Int> = emptySet()
        composeTestRule.setContent {
            CinencciTheme {
                PlaybackQueueSheet(
                    queue = queue,
                    currentTrack = queue.first(),
                    isPlaying = true,
                    onTrackClick = { _, _ -> },
                    onRemoveFromQueue = {},
                    onRemoveQueueIndices = { removedIndices = it },
                    onClearQueue = {},
                    onDismiss = {}
                )
            }
        }
        composeTestRule.onNodeWithTag("queue_multi_select_toggle").performClick()
        composeTestRule.onNodeWithTag("queue_bulk_action_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("queue_item_1").performClick()
        composeTestRule.onNodeWithTag("queue_item_2").performClick()
        composeTestRule.onNodeWithTag("queue_bulk_remove_btn").performClick()
        assertEquals(setOf(1, 2), removedIndices)
    }
}
