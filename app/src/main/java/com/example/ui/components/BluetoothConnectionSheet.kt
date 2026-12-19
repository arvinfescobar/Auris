package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.bluetooth.BluetoothAudioDevice
import com.example.audio.bluetooth.BluetoothDiscoveryStatus
import com.example.audio.bluetooth.BluetoothManagerTab
import com.example.audio.bluetooth.BluetoothPermissionState
import com.example.audio.bluetooth.NearbyBluetoothDevice
import com.example.audio.bluetooth.PairedBluetoothAudioDevice
import com.example.audio.bluetooth.PreferredBluetoothDeviceState
import com.example.audio.capabilities.BluetoothCapabilityDiagnostics
import com.example.ui.components.bluetooth.ActiveConnectionSection
import com.example.ui.components.bluetooth.ConnectionBehaviorAndSafetySection
import com.example.ui.components.bluetooth.NearbyDevicesSection
import com.example.ui.components.bluetooth.PairedDevicesSection
import com.example.ui.components.bluetooth.PreferredDeviceSection
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BluetoothConnectionSheet(
    connectedDevice: BluetoothAudioDevice?,
    pairedDevices: List<PairedBluetoothAudioDevice>,
    unclassifiedPairedDevices: List<PairedBluetoothAudioDevice>,
    excludedNonAudioCount: Int,
    nearbyDevices: List<NearbyBluetoothDevice>,
    discoveryStatus: BluetoothDiscoveryStatus,
    discoveryError: String?,
    bondingAddresses: Set<String> = emptySet(),
    actionNotice: String? = null,
    permissionState: BluetoothPermissionState,
    preferredDeviceState: PreferredBluetoothDeviceState,
    isPreferredMonitoringEnabled: Boolean,
    isAutoPauseOnInterruptionEnabled: Boolean,
    lastInterruptionNote: String?,
    btDiagnostics: BluetoothCapabilityDiagnostics? = null,
    onConnectPermissionResult: (Boolean) -> Unit,
    onScanPermissionResult: (Boolean) -> Unit,
    onSelectPreferred: (PairedBluetoothAudioDevice) -> Unit,
    onClearPreferred: () -> Unit,
    onTogglePreferredMonitoring: (Boolean) -> Unit,
    onDismissLegacyMigrationNotice: () -> Unit,
    onToggleAutoPauseOnInterruption: (Boolean) -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onRefreshScan: () -> Unit,
    onPairDevice: (String) -> Unit = {},
    onOpenSystemBluetoothSettings: () -> Unit = {},
    onRefresh: () -> Unit,
    onSheetClosed: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableStateOf(BluetoothManagerTab.ACTIVE_CONNECTION) }
    var pendingScanAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val connectPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onConnectPermissionResult(granted)
        if (granted) onRefresh()
    }

    val scanPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onScanPermissionResult(granted)
        val pending = pendingScanAction
        pendingScanAction = null
        if (granted) {
            pending?.invoke()
        }
    }

    val requestConnectPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            connectPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            onConnectPermissionResult(true)
            onRefresh()
        }
    }

    val requestScanPermissionAndRun: ((() -> Unit)?) -> Unit = { afterGrant ->
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Manifest.permission.BLUETOOTH_SCAN
        } else {
            Manifest.permission.ACCESS_COARSE_LOCATION
        }
        pendingScanAction = afterGrant
        scanPermissionLauncher.launch(permission)
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != BluetoothManagerTab.NEARBY_DEVICES &&
            discoveryStatus == BluetoothDiscoveryStatus.SCANNING
        ) {
            onStopScan()
        }
        if (selectedTab == BluetoothManagerTab.PAIRED_DEVICES) {
            onRefresh()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onSheetClosed()
        }
    }

    val closeSheet = {
        onSheetClosed()
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = closeSheet,
        sheetState = sheetState,
        containerColor = palette.pitchBlack,
        contentColor = palette.textPrimary,
        dragHandle = null,
        modifier = Modifier
            .windowInsetsPadding(
                WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top)
            )
            .testTag("bluetooth_connection_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 18.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.electricCyan.copy(alpha = 0.15f))
                            .border(1.dp, palette.electricCyan.copy(alpha = 0.4f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.BluetoothAudio,
                            contentDescription = "Bluetooth Engine",
                            tint = palette.electricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "BLUETOOTH CONNECTION",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Audio Device Manager & Analyzer",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("bt_refresh_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Bluetooth state",
                            tint = palette.electricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = closeSheet,
                        modifier = Modifier.testTag("bt_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Tab Strip (scrollable pill tabs with 48.dp touch targets)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BluetoothManagerTab.entries.forEach { tab ->
                    val isSelected = selectedTab == tab
                    val shape = RoundedCornerShape(100.dp)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .clip(shape)
                            .clickable { selectedTab = tab }
                            .semantics { selected = isSelected }
                            .testTag(tab.testTag),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(shape)
                                .background(
                                    if (isSelected) palette.electricCyan.copy(alpha = 0.16f)
                                    else palette.interactiveSurface.copy(alpha = 0.55f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) palette.electricCyan.copy(alpha = 0.65f)
                                    else palette.glassBorder,
                                    shape = shape
                                )
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                color = if (isSelected) palette.electricCyan else palette.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = PlusJakartaSans,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                color = palette.glassBorder,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            // Active Tab Content
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (selectedTab) {
                    BluetoothManagerTab.ACTIVE_CONNECTION -> {
                        ActiveConnectionSection(
                            connectedDevice = connectedDevice,
                            btDiagnostics = btDiagnostics
                        )
                    }

                    BluetoothManagerTab.PAIRED_DEVICES -> {
                        PairedDevicesSection(
                            permissionState = permissionState,
                            pairedDevices = pairedDevices,
                            unclassifiedDevices = unclassifiedPairedDevices,
                            excludedNonAudioCount = excludedNonAudioCount,
                            onRequestConnectPermission = requestConnectPermission,
                            onSelectPreferred = onSelectPreferred,
                            onClearPreferred = onClearPreferred,
                            onOpenSystemBluetoothSettings = onOpenSystemBluetoothSettings
                        )
                    }

                    BluetoothManagerTab.NEARBY_DEVICES -> {
                        NearbyDevicesSection(
                            permissionState = permissionState,
                            nearbyDevices = nearbyDevices,
                            discoveryStatus = discoveryStatus,
                            discoveryError = discoveryError,
                            bondingAddresses = bondingAddresses,
                            actionNotice = actionNotice,
                            onRequestScanPermission = { requestScanPermissionAndRun(null) },
                            onStartScan = {
                                if (permissionState.hasScanPermission) {
                                    onStartScan()
                                } else {
                                    requestScanPermissionAndRun(onStartScan)
                                }
                            },
                            onStopScan = onStopScan,
                            onRefreshScan = {
                                if (permissionState.hasScanPermission) {
                                    onRefreshScan()
                                } else {
                                    requestScanPermissionAndRun(onRefreshScan)
                                }
                            },
                            onPairDevice = onPairDevice,
                            onOpenSystemBluetoothSettings = onOpenSystemBluetoothSettings
                        )
                    }

                    BluetoothManagerTab.PREFERRED_DEVICE -> {
                        PreferredDeviceSection(
                            preferredState = preferredDeviceState,
                            onOpenPairedTab = { selectedTab = BluetoothManagerTab.PAIRED_DEVICES },
                            onClearPreferred = onClearPreferred
                        )
                    }

                    BluetoothManagerTab.BEHAVIOR_SAFETY -> {
                        ConnectionBehaviorAndSafetySection(
                            preferredState = preferredDeviceState,
                            isPreferredMonitoringEnabled = isPreferredMonitoringEnabled,
                            isAutoPauseOnInterruptionEnabled = isAutoPauseOnInterruptionEnabled,
                            lastInterruptionNote = lastInterruptionNote,
                            onTogglePreferredMonitoring = onTogglePreferredMonitoring,
                            onToggleAutoPauseOnInterruption = onToggleAutoPauseOnInterruption,
                            onDismissMigrationNotice = onDismissLegacyMigrationNotice
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}
