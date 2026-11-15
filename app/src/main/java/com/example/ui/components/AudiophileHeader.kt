package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.SignalPathInfo
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

import androidx.compose.foundation.layout.statusBarsPadding

@Composable
fun AudiophileHeader(
    signalPath: SignalPathInfo,
    isScanning: Boolean,
    queueCount: Int,
    onScanClick: () -> Unit,
    onQueueClick: () -> Unit,
    onSignalPathClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val badgeText = signalPath.transportBadge
    val isExclusive = badgeText == "EXCLUSIVE"
    val isAccent = badgeText == "EXCLUSIVE+DSP" || badgeText.startsWith("SHARED") || badgeText.endsWith("+DSP")
    val badgeColor = when {
        isExclusive -> BitPerfectEmerald
        isAccent -> ElectricCyan
        else -> TextSecondary
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Clean Minimalist Wordmark + Verified Transport Status Pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "AURIS",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                fontFamily = PlusJakartaSans
            )

            // Signal Path Pill (compact, rounded pill)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(NoirElevatedSurface)
                    .border(
                        0.5.dp,
                        if (isExclusive) BitPerfectEmerald.copy(alpha = 0.5f) else GlassBorder,
                        RoundedCornerShape(100.dp)
                    )
                    .clickable { onSignalPathClick() }
                    .padding(horizontal = 9.dp, vertical = 3.5.dp)
                    .testTag("signal_path_pill")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(badgeColor)
                    )
                    Text(
                        text = badgeText,
                        color = badgeColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.5.sp
                    )
                }
            }
        }

        // Right: Intentional Tools (Media Scanner & Playback Queue)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Media Scanner Action Button (16dp rounded)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(NoirElevatedSurface)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .clickable(enabled = !isScanning) { onScanClick() }
                    .padding(horizontal = 11.dp, vertical = 6.dp)
                    .testTag("header_media_scanner_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = ElectricCyan,
                            strokeWidth = 1.5.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = "Scan Media",
                            tint = ElectricCyan,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = if (isScanning) "Scanning..." else "Scan",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            // Playback Queue Button (16dp rounded box or circle)
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NoirElevatedSurface)
                    .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                    .clickable { onQueueClick() }
                    .testTag("header_queue_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.QueueMusic,
                    contentDescription = "Playback Queue",
                    tint = if (queueCount > 0) ElectricCyan else TextTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
