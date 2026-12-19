package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.PlaybackBadgeTone
import com.example.audio.engine.PlaybackStatusPresentation
import com.example.audio.engine.SignalPathInfo
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.MaterialYouButtonStyle
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.ensureContrastForeground

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudiophileHeader(
    signalPath: SignalPathInfo,
    isScanning: Boolean,
    isEnriching: Boolean = false,
    queueCount: Int,
    onScanClick: () -> Unit,
    onQueueClick: () -> Unit,
    onSignalPathClick: () -> Unit,
    statusPresentation: PlaybackStatusPresentation? = null,
    isCompact: Boolean = false,
    isSimpleMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val badgeText = statusPresentation?.badgeText ?: signalPath.transportBadge
    val isExclusive = if (statusPresentation != null) {
        statusPresentation.tone == PlaybackBadgeTone.BIT_PERFECT
    } else {
        badgeText == "EXCLUSIVE"
    }
    val badgeColor = when (statusPresentation?.tone) {
        PlaybackBadgeTone.BIT_PERFECT -> palette.bitPerfectEmerald
        PlaybackBadgeTone.ACCENT -> palette.electricCyan
        PlaybackBadgeTone.TRANSITIONING, PlaybackBadgeTone.WARNING -> palette.tubeAmber
        PlaybackBadgeTone.ERROR -> palette.errorRed
        PlaybackBadgeTone.NEUTRAL -> palette.textSecondary
        null -> when {
            badgeText == "EXCLUSIVE" -> palette.bitPerfectEmerald
            badgeText == "EXCLUSIVE+DSP" || badgeText.startsWith("SHARED") || badgeText.endsWith("+DSP") -> palette.electricCyan
            else -> palette.textSecondary
        }
    }
    val scanBusy = isScanning || isEnriching
    val controlsFont = if (my.isActive) my.fontFamilyFor(TypographyRole.CONTROLS) else PlusJakartaSans
    val comp = my.config.components
    val scheme = MaterialTheme.colorScheme

    val btnShape = if (my.isActive) RoundedCornerShape(comp.buttonCornerRadiusDp.coerceIn(4f, 32f).dp) else RoundedCornerShape(16.dp)
    val btnBg = if (my.isActive) {
        when (comp.buttonStyle) {
            MaterialYouButtonStyle.FILLED -> comp.customButtonBgArgb?.let { Color(it) } ?: scheme.primary
            MaterialYouButtonStyle.TONAL -> comp.customButtonBgArgb?.let { Color(it) } ?: scheme.secondaryContainer
            MaterialYouButtonStyle.OUTLINED, MaterialYouButtonStyle.TEXT -> Color.Transparent
        }
    } else Color.Transparent
    val btnFg = if (my.isActive) {
        comp.customButtonFgArgb?.let { Color(it) } ?: when (comp.buttonStyle) {
            MaterialYouButtonStyle.FILLED -> ensureContrastForeground(btnBg)
            MaterialYouButtonStyle.TONAL -> scheme.onSecondaryContainer
            MaterialYouButtonStyle.OUTLINED, MaterialYouButtonStyle.TEXT -> scheme.primary
        }
    } else palette.textPrimary

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                )
            )
            .padding(
                horizontal = if (isCompact) 10.dp else 16.dp,
                vertical = if (isCompact) 4.dp else 8.dp
            ),
        horizontalArrangement = if (isSimpleMode) Arrangement.End else Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(if (isCompact) 4.dp else 8.dp)
    ) {
        if (!isSimpleMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(100.dp),
                        tintColor = palette.elevatedSurface,
                        tintAlpha = if (palette.isDark) 0.72f else 0.74f,
                        accentColor = badgeColor,
                        accentGlowAlpha = 0.10f,
                        borderColor = if (isExclusive) palette.bitPerfectEmerald.copy(alpha = 0.55f) else palette.glassBorder,
                        borderWidth = 0.75.dp
                    )
                    .clickable { onSignalPathClick() }
                    .padding(horizontal = if (isCompact) 7.dp else 10.dp, vertical = 4.dp)
                    .testTag("signal_path_pill")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                        fontSize = if (isCompact) 8.5.sp else 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (my.isActive) my.fontFamilyFor(TypographyRole.METADATA) else PlusJakartaSans,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = if (isCompact) 32.dp else 36.dp)
                    .let { m ->
                        if (my.isActive) {
                            m.let { x ->
                                if (comp.buttonElevationDp > 0f && comp.buttonStyle != MaterialYouButtonStyle.TEXT) {
                                    x.shadow(comp.buttonElevationDp.coerceAtMost(8f).dp, btnShape)
                                } else x
                            }
                                .clip(btnShape)
                                .background(btnBg)
                                .let { x ->
                                    if (comp.buttonStyle == MaterialYouButtonStyle.OUTLINED) {
                                        x.border(1.dp, scheme.outline, btnShape)
                                    } else x
                                }
                        } else {
                            m.cinencciGlassPanel(
                                shape = RoundedCornerShape(16.dp),
                                tintColor = palette.elevatedSurface,
                                tintAlpha = if (palette.isDark) 0.72f else 0.74f,
                                accentColor = palette.electricCyan,
                                accentGlowAlpha = if (scanBusy) 0.14f else 0.06f,
                                borderColor = if (scanBusy) palette.electricCyan.copy(alpha = 0.5f) else palette.glassBorder
                            )
                        }
                    }
                    .clickable { onScanClick() }
                    .padding(horizontal = if (isCompact) 9.dp else 12.dp, vertical = if (isCompact) 4.dp else 6.dp)
                    .testTag("header_media_scanner_button"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (scanBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = if (my.isActive) btnFg else palette.electricCyan,
                            strokeWidth = 1.5.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = "Scan Media",
                            tint = if (my.isActive) btnFg else palette.electricCyan,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = when {
                            isScanning -> "Scanning..."
                            isEnriching -> "Enriching..."
                            else -> "Scan"
                        },
                        color = btnFg,
                        fontSize = if (isCompact) 10.sp else 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = controlsFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(if (isCompact) 34.dp else 38.dp)
                    .let { m ->
                        if (my.isActive) {
                            val qShape = RoundedCornerShape((comp.buttonCornerRadiusDp * 0.8f).coerceIn(6f, 24f).dp)
                            m.clip(qShape)
                                .background(if (queueCount > 0) scheme.primaryContainer else scheme.surfaceContainerHigh)
                                .border(0.75.dp, scheme.outlineVariant, qShape)
                        } else {
                            m.cinencciGlassPanel(
                                shape = RoundedCornerShape(12.dp),
                                tintColor = palette.elevatedSurface,
                                tintAlpha = if (palette.isDark) 0.72f else 0.74f,
                                accentColor = if (queueCount > 0) palette.electricCyan else palette.textTertiary,
                                accentGlowAlpha = if (queueCount > 0) 0.10f else 0.03f,
                                borderColor = palette.glassBorder
                            )
                        }
                    }
                    .clickable { onQueueClick() }
                    .testTag("header_queue_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.QueueMusic,
                    contentDescription = "Playback Queue",
                    tint = if (my.isActive) {
                        if (queueCount > 0) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                    } else if (queueCount > 0) palette.electricCyan else palette.textTertiary,
                    modifier = Modifier.size(if (isCompact) 16.dp else 18.dp)
                )
            }
        }
    }
}
