package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun SettingsScreen(
    settings: AudiophileSettings,
    isBluetoothActive: Boolean = false,
    bluetoothDeviceName: String? = null,
    onOpenBluetoothSheet: () -> Unit = {},
    onOutputEngineChange: (OutputEngineType) -> Unit,
    onToggleBitPerfect: (Boolean) -> Unit,
    onToggleMmapExclusive: (Boolean) -> Unit,
    onToggleBypassDsp: (Boolean) -> Unit,
    onToggleGapless: (Boolean) -> Unit,
    onLatencyProfileChange: (LatencyProfile) -> Unit,
    onToggleBypassVolume: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NoirPitchBlack)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section: Output Engine
        SettingsSection(title = "AUDIO TRANSPORT ENGINE") {
            OutputEngineOption(
                title = "AAudio MMAP Exclusive",
                description = "Direct hardware DMA ring buffer. Completely bypasses Android AudioFlinger and mixer threads.",
                isSelected = settings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
                badge = "RECOMMENDED",
                onClick = { onOutputEngineChange(OutputEngineType.AAUDIO_MMAP_EXCLUSIVE) },
                testTag = "engine_aaudio_mmap"
            )

            HorizontalDivider(color = GlassBorder)

            OutputEngineOption(
                title = "AudioTrack Direct Offload",
                description = "Native hardware offload with kernel power savings and sample rate switching.",
                isSelected = settings.outputEngine == OutputEngineType.AUDIOTRACK_DIRECT,
                badge = "OFFLOAD",
                onClick = { onOutputEngineChange(OutputEngineType.AUDIOTRACK_DIRECT) },
                testTag = "engine_audiotrack"
            )

            HorizontalDivider(color = GlassBorder)

            OutputEngineOption(
                title = "Bluetooth Connection",
                description = if (isBluetoothActive) "Active Bluetooth A2DP audio sink (${bluetoothDeviceName ?: "Connected"}). Tap to configure." else "Manage Bluetooth devices, real negotiated codec (LDAC, aptX, AAC, SBC), and auto-reconnect.",
                isSelected = isBluetoothActive,
                badge = if (isBluetoothActive) "BLUETOOTH" else "WIRELESS",
                onClick = onOpenBluetoothSheet,
                testTag = "engine_bluetooth"
            )
        }

        // Section: Direct Audio Toggles
        SettingsSection(title = "DIRECT AUDIO PURITY & DSP BYPASS") {
            SettingToggleRow(
                icon = Icons.Default.Tune,
                title = "Direct PCM Mode",
                subtitle = "Routes unmodified PCM directly through Android Direct HAL without in-app resampling",
                checked = settings.isBitPerfectEnabled,
                onCheckedChange = onToggleBitPerfect,
                testTag = "toggle_bit_perfect"
            )

            HorizontalDivider(color = GlassBorder)

            SettingToggleRow(
                icon = Icons.Default.Memory,
                title = "AAudio MMAP Exclusive Stream",
                subtitle = "Allocates real-time DMA memory mapping for sub-2ms hardware latency",
                checked = settings.isMmapExclusiveEnabled,
                onCheckedChange = onToggleMmapExclusive,
                testTag = "toggle_mmap"
            )

            HorizontalDivider(color = GlassBorder)

            SettingToggleRow(
                icon = Icons.Default.VolumeOff,
                title = "Bypass Android Mixer & Effects",
                subtitle = "Disables device Dolby Atmos, equalizers, and loudness normalizers",
                checked = settings.bypassDeviceDsp,
                onCheckedChange = onToggleBypassDsp,
                testTag = "toggle_bypass_dsp"
            )

            HorizontalDivider(color = GlassBorder)

            SettingToggleRow(
                icon = Icons.Default.Audiotrack,
                title = "Gapless Playback",
                subtitle = "Pre-decodes next track into ring buffer with zero transition silence",
                checked = settings.isGaplessEnabled,
                onCheckedChange = onToggleGapless,
                testTag = "toggle_gapless"
            )

            HorizontalDivider(color = GlassBorder)

            SettingToggleRow(
                icon = Icons.Default.GraphicEq,
                title = "Bypass Android Digital Volume",
                subtitle = "Forces 0.0 dBFS digital line output to preserve full dynamic range",
                checked = settings.bypassAndroidVolume,
                onCheckedChange = onToggleBypassVolume,
                testTag = "toggle_bypass_volume"
            )
        }

        // Section: Hardware Latency Profiles
        SettingsSection(title = "DMA HARDWARE LATENCY PROFILE") {
            LatencyProfileOption(
                title = "Ultra-Low MMAP (~1.3 ms)",
                subtitle = "Smallest DMA burst buffer (64 frames) for minimum jitter and instant seek",
                isSelected = settings.latencyProfile == LatencyProfile.ULTRA_LOW,
                onClick = { onLatencyProfileChange(LatencyProfile.ULTRA_LOW) }
            )

            HorizontalDivider(color = GlassBorder)

            LatencyProfileOption(
                title = "Low Latency (~2.7 ms)",
                subtitle = "Low latency DMA burst buffer (128 frames) for fast responsive transport",
                isSelected = settings.latencyProfile == LatencyProfile.LOW,
                onClick = { onLatencyProfileChange(LatencyProfile.LOW) }
            )

            HorizontalDivider(color = GlassBorder)

            LatencyProfileOption(
                title = "Audiophile Safe Buffer (~5.3 ms)",
                subtitle = "Safe buffer (256 frames) balancing low latency and battery efficiency",
                isSelected = settings.latencyProfile == LatencyProfile.AUDIOPHILE_SAFE,
                onClick = { onLatencyProfileChange(LatencyProfile.AUDIOPHILE_SAFE) }
            )

            HorizontalDivider(color = GlassBorder)

            LatencyProfileOption(
                title = "Rock-Solid Deep Buffer (~10.6 ms)",
                subtitle = "Deep buffer (512 frames) to prevent glitches during heavy multitasking",
                isSelected = settings.latencyProfile == LatencyProfile.STABLE,
                onClick = { onLatencyProfileChange(LatencyProfile.STABLE) }
            )
        }

        // Dedicated INFORMATION & SUPPORT section placed below DMA HARDWARE LATENCY PROFILE
        com.example.ui.components.InformationAndSupportSection()
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column {
        Text(
            text = title,
            color = ElectricCyan,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun OutputEngineOption(
    title: String,
    description: String,
    isSelected: Boolean,
    badge: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .background(if (isSelected) ElectricCyan.copy(alpha = 0.12f) else Color.Transparent)
            .border(
                1.dp,
                if (isSelected) ElectricCyan.copy(alpha = 0.4f) else Color.Transparent,
                RoundedCornerShape(14.dp)
            )
            .padding(10.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    color = if (isSelected) ElectricCyan else TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (isSelected) ElectricCyan else NoirSecondarySurface)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        color = if (isSelected) NoirPitchBlack else TextSecondary,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
            Text(
                text = description,
                color = TextSecondary,
                fontSize = 11.5.sp,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = ElectricCyan,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) ElectricCyan else TextTertiary,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = title,
                    color = TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = NoirPitchBlack,
                checkedTrackColor = ElectricCyan,
                uncheckedThumbColor = TextTertiary,
                uncheckedTrackColor = NoirInteractiveSurface
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun LatencyProfileOption(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .background(if (isSelected) ElectricCyan.copy(alpha = 0.12f) else Color.Transparent)
            .border(
                1.dp,
                if (isSelected) ElectricCyan.copy(alpha = 0.35f) else Color.Transparent,
                RoundedCornerShape(12.dp)
            )
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (isSelected) ElectricCyan else TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans
            )
            Text(
                text = subtitle,
                color = TextSecondary,
                fontSize = 11.sp,
                fontFamily = PlusJakartaSans
            )
        }

        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = ElectricCyan,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
