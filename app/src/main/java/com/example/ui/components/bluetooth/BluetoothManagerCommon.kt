package com.example.ui.components.bluetooth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Earbuds
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HeadsetMic
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SettingsInputComponent
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.bluetooth.BluetoothBondConnectionState
import com.example.audio.bluetooth.BluetoothDeviceCategory
import com.example.ui.components.cinencciGlassPanel
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun categoryIcon(category: BluetoothDeviceCategory): ImageVector = when (category) {
    BluetoothDeviceCategory.HEADPHONES -> Icons.Default.Headphones
    BluetoothDeviceCategory.EARPHONES -> Icons.Default.Earbuds
    BluetoothDeviceCategory.HEADSET -> Icons.Default.HeadsetMic
    BluetoothDeviceCategory.SPEAKER -> Icons.Default.Speaker
    BluetoothDeviceCategory.SOUNDBAR -> Icons.Default.SurroundSound
    BluetoothDeviceCategory.RECEIVER -> Icons.Default.SettingsInputComponent
    BluetoothDeviceCategory.CAR_AUDIO -> Icons.Default.DirectionsCar
    BluetoothDeviceCategory.HEARING_AID -> Icons.Default.Hearing
    BluetoothDeviceCategory.UNKNOWN_AUDIO -> Icons.Default.BluetoothAudio
    BluetoothDeviceCategory.OTHER, BluetoothDeviceCategory.NON_AUDIO -> Icons.Default.DevicesOther
}

@Composable
internal fun stateBadgeColor(state: BluetoothBondConnectionState): Color {
    val palette = CinencciColors
    return when (state) {
        BluetoothBondConnectionState.PAIRED_CONNECTED -> palette.bitPerfectEmerald
        BluetoothBondConnectionState.PAIRED_CONNECTING,
        BluetoothBondConnectionState.PAIRING -> palette.tubeAmber
        BluetoothBondConnectionState.PAIRED_DISCONNECTED -> palette.textSecondary
        BluetoothBondConnectionState.UNPAIRED,
        BluetoothBondConnectionState.UNKNOWN -> palette.textTertiary
    }
}

@Composable
internal fun BtSectionLabel(text: String) {
    val palette = CinencciColors
    Text(
        text = text,
        color = palette.electricCyan,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = PlusJakartaSans,
        letterSpacing = 1.sp
    )
}

@Composable
internal fun BtInfoRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    val palette = CinencciColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = palette.textSecondary,
            fontSize = 12.sp,
            fontFamily = PlusJakartaSans,
            modifier = Modifier
                .weight(0.44f)
                .padding(end = 8.dp)
        )
        Text(
            text = value,
            color = if (highlight) palette.electricCyan else palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.56f)
        )
    }
}

@Composable
internal fun BtStatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .cinencciGlassPanel(
                shape = RoundedCornerShape(100.dp),
                tintColor = color,
                tintAlpha = 0.14f,
                accentColor = color,
                borderColor = color.copy(alpha = 0.42f)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
internal fun BtCategoryIconBadge(
    category: BluetoothDeviceCategory,
    tint: Color
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.13f))
            .border(1.dp, tint.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = categoryIcon(category),
            contentDescription = category.label,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
internal fun BtEmptyOrNoticeCard(
    icon: ImageVector,
    title: String,
    message: String,
    tint: Color = CinencciColors.textDisabled,
    actionLabel: String? = null,
    actionTestTag: String? = null,
    onAction: (() -> Unit)? = null
) {
    val palette = CinencciColors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
            .padding(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(30.dp)
            )
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                color = palette.textTertiary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                fontFamily = PlusJakartaSans,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.electricCyan,
                        contentColor = palette.accentOnPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .let { if (actionTestTag != null) it.testTag(actionTestTag) else it }
                ) {
                    Text(
                        text = actionLabel,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }
    }
}

@Composable
internal fun BtPermissionDeniedCard(
    title: String,
    description: String,
    buttonLabel: String,
    testTag: String,
    onRequestPermission: () -> Unit
) {
    BtEmptyOrNoticeCard(
        icon = Icons.Default.Lock,
        title = title,
        message = description,
        tint = CinencciColors.tubeAmber,
        actionLabel = buttonLabel,
        actionTestTag = testTag,
        onAction = onRequestPermission
    )
}

internal fun formatBluetoothTimestamp(epochMs: Long?): String {
    if (epochMs == null || epochMs <= 0L) return ""
    return try {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(epochMs))
    } catch (_: Exception) {
        ""
    }
}
