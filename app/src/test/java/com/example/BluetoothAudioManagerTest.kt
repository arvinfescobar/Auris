package com.example

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.audio.bluetooth.BluetoothAudioDevice
import com.example.audio.bluetooth.BluetoothBitrateProvenance
import com.example.audio.bluetooth.BluetoothBondConnectionState
import com.example.audio.bluetooth.BluetoothDeviceCategory
import com.example.audio.bluetooth.BluetoothDeviceClassifier
import com.example.audio.bluetooth.BluetoothDeviceInventoryProvider
import com.example.audio.bluetooth.BluetoothDiscoveryStatus
import com.example.audio.bluetooth.BluetoothPermissionState
import com.example.audio.bluetooth.BluetoothPreferencesStore
import com.example.audio.bluetooth.PairedBluetoothAudioDevice
import com.example.audio.bluetooth.PreferredBluetoothDeviceState
import com.example.ui.components.BluetoothConnectionSheet
import com.example.ui.theme.CinencciTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BluetoothAudioManagerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(BluetoothPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `classifier separates audio categories excludes non audio and preserves unknown`() {
        assertEquals(
            BluetoothDeviceCategory.HEADPHONES,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = BluetoothDeviceClassifier.MAJOR_AUDIO_VIDEO,
                deviceClass = BluetoothDeviceClassifier.AV_HEADPHONES,
                rawDeviceName = "Studio Over-Ear"
            )
        )
        assertEquals(
            BluetoothDeviceCategory.HEADSET,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = BluetoothDeviceClassifier.MAJOR_AUDIO_VIDEO,
                deviceClass = BluetoothDeviceClassifier.AV_WEARABLE_HEADSET,
                rawDeviceName = "Comm Unit"
            )
        )
        assertEquals(
            BluetoothDeviceCategory.SPEAKER,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = BluetoothDeviceClassifier.MAJOR_AUDIO_VIDEO,
                deviceClass = BluetoothDeviceClassifier.AV_LOUDSPEAKER,
                rawDeviceName = "Living Room Box"
            )
        )
        assertEquals(
            BluetoothDeviceCategory.SOUNDBAR,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = BluetoothDeviceClassifier.MAJOR_AUDIO_VIDEO,
                deviceClass = BluetoothDeviceClassifier.AV_LOUDSPEAKER,
                rawDeviceName = "ARC Soundbar"
            )
        )
        assertEquals(
            BluetoothDeviceCategory.EARPHONES,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = BluetoothDeviceClassifier.MAJOR_AUDIO_VIDEO,
                deviceClass = BluetoothDeviceClassifier.AV_PORTABLE_AUDIO,
                rawDeviceName = "True Wireless Earbuds"
            )
        )
        assertEquals(
            BluetoothDeviceCategory.CAR_AUDIO,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = BluetoothDeviceClassifier.MAJOR_AUDIO_VIDEO,
                deviceClass = BluetoothDeviceClassifier.AV_CAR_AUDIO,
                rawDeviceName = "Sedan Multimedia"
            )
        )
        assertEquals(
            BluetoothDeviceCategory.RECEIVER,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = BluetoothDeviceClassifier.MAJOR_AUDIO_VIDEO,
                deviceClass = BluetoothDeviceClassifier.AV_HIFI_AUDIO,
                rawDeviceName = "Desktop DAC"
            )
        )
        assertEquals(
            BluetoothDeviceCategory.HEARING_AID,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = null,
                deviceClass = null,
                serviceUuids = listOf("0000fdf0-0000-1000-8000-00805f9b34fb")
            )
        )
        assertEquals(
            BluetoothDeviceCategory.HEARING_AID,
            BluetoothDeviceClassifier.classify(
                majorDeviceClass = null,
                deviceClass = null,
                audioDeviceInfoType = AudioDeviceInfo.TYPE_HEARING_AID
            )
        )

        // Strict non-audio exclusions
        listOf(
            BluetoothDeviceClassifier.MAJOR_PHONE,
            BluetoothDeviceClassifier.MAJOR_COMPUTER,
            BluetoothDeviceClassifier.MAJOR_WEARABLE,
            BluetoothDeviceClassifier.MAJOR_PERIPHERAL,
            BluetoothDeviceClassifier.MAJOR_IMAGING,
            BluetoothDeviceClassifier.MAJOR_TOY,
            BluetoothDeviceClassifier.MAJOR_HEALTH
        ).forEach { major ->
            assertEquals(
                BluetoothDeviceCategory.NON_AUDIO,
                BluetoothDeviceClassifier.classify(majorDeviceClass = major, deviceClass = null)
            )
        }

        // Unknown / Other preserved for transparency
        val unknownAudio = BluetoothDeviceClassifier.classify(
            majorDeviceClass = BluetoothDeviceClassifier.MAJOR_AUDIO_VIDEO,
            deviceClass = BluetoothDeviceClassifier.AV_UNCATEGORIZED,
            serviceUuids = listOf("0000110b-0000-1000-8000-00805f9b34fb"),
            rawDeviceName = "Mystery Unit"
        )
        assertEquals(BluetoothDeviceCategory.UNKNOWN_AUDIO, unknownAudio)
        assertTrue(unknownAudio.isUncertainOrOther)

        val other = BluetoothDeviceClassifier.classify(
            majorDeviceClass = null,
            deviceClass = null,
            rawDeviceName = "Unlabeled Device"
        )
        assertEquals(BluetoothDeviceCategory.OTHER, other)
        assertTrue(other.isUncertainOrOther)
    }

    @Test
    fun `classifier formats profiles pcm encodings and channel configurations truthfully`() {
        val summary = BluetoothDeviceClassifier.buildProfileSummary(
            serviceUuids = listOf(
                "0000110b-0000-1000-8000-00805f9b34fb",
                "0000110e-0000-1000-8000-00805f9b34fb",
                "0000111e-0000-1000-8000-00805f9b34fb"
            ),
            isA2dpConnected = false
        )
        assertEquals("A2DP · AVRCP · HFP", summary)
        assertEquals(
            "Profile Not Exposed",
            BluetoothDeviceClassifier.buildProfileSummary(emptyList(), isA2dpConnected = false)
        )

        val encodings = BluetoothDeviceClassifier.formatPcmEncodings(
            intArrayOf(
                AudioFormat.ENCODING_PCM_16BIT,
                AudioFormat.ENCODING_PCM_24BIT_PACKED,
                AudioFormat.ENCODING_PCM_FLOAT
            )
        )
        assertEquals(listOf("PCM 16-bit", "PCM 24-bit", "PCM Float32"), encodings)
        assertEquals(
            "Mono (1 ch), Stereo (2 ch)",
            BluetoothDeviceClassifier.formatChannelConfiguration(intArrayOf(2, 1, 2))
        )
        assertEquals(
            "Not Exposed",
            BluetoothDeviceClassifier.formatChannelConfiguration(intArrayOf())
        )
    }

    @Test
    fun `resolveBondConnectionState never assumes paired equals connected`() {
        assertEquals(
            BluetoothBondConnectionState.PAIRED_DISCONNECTED,
            BluetoothDeviceInventoryProvider.resolveBondConnectionState(
                bondState = BluetoothDevice.BOND_BONDED,
                a2dpProfileState = BluetoothProfile.STATE_DISCONNECTED,
                isActiveAudioRoute = false,
                isAclConnected = true
            )
        )
        assertEquals(
            BluetoothBondConnectionState.PAIRED_DISCONNECTED,
            BluetoothDeviceInventoryProvider.resolveBondConnectionState(
                bondState = BluetoothDevice.BOND_BONDED,
                a2dpProfileState = -1,
                isActiveAudioRoute = false
            )
        )
        assertEquals(
            BluetoothBondConnectionState.PAIRED_CONNECTING,
            BluetoothDeviceInventoryProvider.resolveBondConnectionState(
                bondState = BluetoothDevice.BOND_BONDED,
                a2dpProfileState = BluetoothProfile.STATE_CONNECTING,
                isActiveAudioRoute = false
            )
        )
        assertEquals(
            BluetoothBondConnectionState.PAIRED_CONNECTED,
            BluetoothDeviceInventoryProvider.resolveBondConnectionState(
                bondState = BluetoothDevice.BOND_BONDED,
                a2dpProfileState = BluetoothProfile.STATE_CONNECTED,
                isActiveAudioRoute = false
            )
        )
        assertEquals(
            BluetoothBondConnectionState.PAIRED_CONNECTED,
            BluetoothDeviceInventoryProvider.resolveBondConnectionState(
                bondState = BluetoothDevice.BOND_BONDED,
                a2dpProfileState = BluetoothProfile.STATE_DISCONNECTED,
                isActiveAudioRoute = true
            )
        )
        assertEquals(
            BluetoothBondConnectionState.PAIRING,
            BluetoothDeviceInventoryProvider.resolveBondConnectionState(
                bondState = BluetoothDevice.BOND_BONDING,
                a2dpProfileState = -1,
                isActiveAudioRoute = false
            )
        )
        assertEquals(
            BluetoothBondConnectionState.UNPAIRED,
            BluetoothDeviceInventoryProvider.resolveBondConnectionState(
                bondState = BluetoothDevice.BOND_NONE,
                a2dpProfileState = -1,
                isActiveAudioRoute = false
            )
        )
    }

    @Test
    fun `preferences store migrates legacy auto reconnect safely and persists single preferred device`() {
        // Simulate legacy user having Automatic Reconnection enabled
        context.getSharedPreferences(BluetoothPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(BluetoothPreferencesStore.KEY_LEGACY_AUTO_RECONNECT, true)
            .commit()

        val store = BluetoothPreferencesStore(context)
        assertFalse(store.loadPreferredDeviceMonitoringEnabled())
        assertTrue(store.didMigrateLegacyReconnect())
        assertTrue(store.loadAutoPauseOnInterruptionEnabled())

        store.clearLegacyReconnectMigrationNotice()
        assertFalse(store.didMigrateLegacyReconnect())

        // Toggling monitoring and auto-pause remain completely independent
        store.savePreferredDeviceMonitoringEnabled(true)
        store.saveAutoPauseOnInterruptionEnabled(false)
        assertTrue(store.loadPreferredDeviceMonitoringEnabled())
        assertFalse(store.loadAutoPauseOnInterruptionEnabled())

        // Single preferred device save / replace / clear
        store.savePreferredDevice("AA:BB:CC:DD:EE:01", "Reference Cans", BluetoothDeviceCategory.HEADPHONES)
        assertEquals("AA:BB:CC:DD:EE:01", store.loadPreferredDeviceAddress())
        assertEquals("Reference Cans", store.loadPreferredDeviceName())
        assertEquals(BluetoothDeviceCategory.HEADPHONES, store.loadPreferredDeviceCategory())

        store.savePreferredDevice("AA:BB:CC:DD:EE:02", "Desk Speaker", BluetoothDeviceCategory.SPEAKER)
        assertEquals("AA:BB:CC:DD:EE:02", store.loadPreferredDeviceAddress())
        assertEquals("Desk Speaker", store.loadPreferredDeviceName())
        assertEquals(BluetoothDeviceCategory.SPEAKER, store.loadPreferredDeviceCategory())

        store.clearPreferredDevice()
        assertNull(store.loadPreferredDeviceAddress())
        assertNull(store.loadPreferredDeviceName())

        // History bounded to 64 entries
        for (i in 1..80) {
            store.recordDeviceConnected(String.format("00:11:22:33:44:%02X", i), timestampMs = 1000L + i)
        }
        val history = store.loadConnectionHistory()
        assertEquals(64, history.size)
        assertTrue(history.containsKey("00:11:22:33:44:50"))
        assertFalse(history.containsKey("00:11:22:33:44:01"))
    }

    @Test
    fun `bluetooth sheet renders all tabs honestly reports not exposed and isolates paired permission gate`() {
        var clearedPreferred = false
        var dismissedNotice = false
        var monitoringToggledTo: Boolean? = null
        var autoPauseToggledTo: Boolean? = null

        val activeDevice = BluetoothAudioDevice(
            name = "Reference BT Cans",
            address = "AA:BB:CC:DD:EE:10",
            isConnected = true,
            isA2dpActive = true,
            negotiatedCodec = "Not Exposed",
            sampleRateHz = 48000,
            bitDepth = 0,
            bitrateKbps = 0,
            latencyMs = 0,
            connectionStatus = "Connected via A2DP audio route",
            isCodecVerifiedByStack = false,
            bitrateProvenance = BluetoothBitrateProvenance.NOT_EXPOSED,
            category = BluetoothDeviceCategory.HEADPHONES,
            profileLabel = "A2DP",
            activeRouteLabel = "Bluetooth A2DP Output",
            supportedSampleRatesHz = listOf(44100, 48000),
            availablePcmEncodings = listOf("PCM 16-bit"),
            channelConfigLabel = "Stereo (2 ch)",
            connectedLinkRssiDbm = null,
            bluetoothPhyLabel = "Not Exposed",
            packetRetransmissionStats = "Not Exposed"
        )

        composeTestRule.setContent {
            CinencciTheme {
                BluetoothConnectionSheet(
                    connectedDevice = activeDevice,
                    pairedDevices = listOf(
                        PairedBluetoothAudioDevice(
                            address = "AA:BB:CC:DD:EE:10",
                            name = "Reference BT Cans",
                            category = BluetoothDeviceCategory.HEADPHONES,
                            bondState = BluetoothDevice.BOND_BONDED,
                            connectionState = BluetoothBondConnectionState.PAIRED_CONNECTED,
                            profileSummary = "A2DP · AVRCP",
                            isPreferred = true
                        )
                    ),
                    unclassifiedPairedDevices = emptyList(),
                    excludedNonAudioCount = 1,
                    nearbyDevices = emptyList(),
                    discoveryStatus = BluetoothDiscoveryStatus.IDLE,
                    discoveryError = null,
                    permissionState = BluetoothPermissionState(
                        isBluetoothSupported = true,
                        isBluetoothEnabled = true,
                        hasConnectPermission = false,
                        hasScanPermission = false
                    ),
                    preferredDeviceState = PreferredBluetoothDeviceState(
                        address = "AA:BB:CC:DD:EE:10",
                        name = "Reference BT Cans",
                        category = BluetoothDeviceCategory.HEADPHONES,
                        isMonitoringEnabled = false,
                        connectionState = BluetoothBondConnectionState.PAIRED_CONNECTED,
                        didMigrateLegacyReconnect = true
                    ),
                    isPreferredMonitoringEnabled = false,
                    isAutoPauseOnInterruptionEnabled = true,
                    lastInterruptionNote = null,
                    onConnectPermissionResult = {},
                    onScanPermissionResult = {},
                    onSelectPreferred = {},
                    onClearPreferred = { clearedPreferred = true },
                    onTogglePreferredMonitoring = { monitoringToggledTo = it },
                    onDismissLegacyMigrationNotice = { dismissedNotice = true },
                    onToggleAutoPauseOnInterruption = { autoPauseToggledTo = it },
                    onStartScan = {},
                    onStopScan = {},
                    onRefreshScan = {},
                    onRefresh = {},
                    onSheetClosed = {},
                    onDismiss = {}
                )
            }
        }

        // Active tab works even when BLUETOOTH_CONNECT is not granted
        composeTestRule.onNodeWithTag("bt_tab_active").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bt_active_device_card").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("Not Exposed", substring = true)
                .fetchSemanticsNodes().size >= 3
        )

        // Paired tab shows contextual permission card without blocking Active tab
        composeTestRule.onNodeWithTag("bt_tab_paired").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("bt_request_connect_permission_btn").assertIsDisplayed()

        // Preferred tab shows selected device and Clear action
        composeTestRule.onNodeWithTag("bt_tab_preferred").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("bt_preferred_device_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bt_preferred_clear_btn").performScrollTo().performClick()
        assertTrue(clearedPreferred)

        // Safety tab shows migration banner, renamed Preferred Device Monitoring, and independent Auto-Pause switch
        composeTestRule.onNodeWithTag("bt_tab_safety").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("bt_legacy_migration_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Preferred Device Monitoring").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Connection Interruption Auto-Pause").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Dismiss").performScrollTo().performClick()
        assertTrue(dismissedNotice)

        composeTestRule.onNodeWithTag("bt_preferred_monitoring_switch").performScrollTo().performClick()
        assertEquals(true, monitoringToggledTo)
        composeTestRule.onNodeWithTag("bt_auto_pause_switch").performScrollTo().performClick()
        assertEquals(false, autoPauseToggledTo)
    }
}
