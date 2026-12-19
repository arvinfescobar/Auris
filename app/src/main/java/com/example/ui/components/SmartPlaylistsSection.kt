package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.SmartPlaylistRule
import com.example.data.model.SmartPlaylistSort
import com.example.data.model.Track
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import java.util.UUID

@Composable
fun SmartPlaylistsCarousel(
    rules: List<SmartPlaylistRule>,
    allTracks: List<Track>,
    onPlaySmartPlaylist: (SmartPlaylistRule, List<Track>) -> Unit,
    onCreateSmartPlaylist: (SmartPlaylistRule) -> Unit,
    onDeleteSmartPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    var showCreateDialog by remember { mutableStateOf(false) }

    if (showCreateDialog) {
        CreateSmartPlaylistDialog(
            onConfirm = { rule ->
                onCreateSmartPlaylist(rule)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("smart_playlists_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = palette.electricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "SMART PLAYLISTS",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.8.sp
                )
            }

            TextButton(
                onClick = { showCreateDialog = true },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("create_smart_playlist_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = palette.electricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "New Rule",
                    color = palette.electricCyan,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            rules.forEach { rule ->
                val matches = remember(rule, allTracks) { rule.evaluate(allTracks) }
                Box(
                    modifier = Modifier
                        .width(176.dp)
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(16.dp),
                            borderColor = if (matches.isNotEmpty()) {
                                palette.electricCyan.copy(alpha = 0.35f)
                            } else {
                                palette.glassBorder
                            }
                        )
                        .clickable(enabled = matches.isNotEmpty()) {
                            onPlaySmartPlaylist(rule, matches)
                        }
                        .padding(12.dp)
                        .testTag("smart_playlist_card_${rule.id}")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = rule.name,
                                color = palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (!rule.isBuiltIn) {
                                IconButton(
                                    onClick = { onDeleteSmartPlaylist(rule.id) },
                                    modifier = Modifier.testTag("delete_smart_playlist_${rule.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Delete ${rule.name}",
                                        tint = palette.textTertiary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = rule.description,
                            color = palette.textTertiary,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                            fontFamily = PlusJakartaSans,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${matches.size} ${if (matches.size == 1) "track" else "tracks"}",
                                color = if (matches.isNotEmpty()) palette.electricCyan else palette.textTertiary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            if (matches.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "Play ${rule.name}",
                                    tint = palette.electricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateSmartPlaylistDialog(
    onConfirm: (SmartPlaylistRule) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    var name by remember { mutableStateOf("") }
    var hiResOnly by remember { mutableStateOf(false) }
    var requireLyrics by remember { mutableStateOf(false) }
    var dsdOnly by remember { mutableStateOf(false) }
    var recentOnly by remember { mutableStateOf(false) }
    var minDuration6m by remember { mutableStateOf(false) }
    var formatFilter by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(SmartPlaylistSort.SAMPLE_RATE_DESC) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.elevatedSurface,
        title = {
            Text(
                text = "New Smart Playlist",
                color = palette.textPrimary,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("smart_playlist_name_input")
                )

                Text(
                    text = "Include tracks matching:",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SmartRuleChip("Hi-Res", hiResOnly) { hiResOnly = !hiResOnly }
                    SmartRuleChip("DSD Only", dsdOnly) { dsdOnly = !dsdOnly }
                    SmartRuleChip("Has Lyrics", requireLyrics) { requireLyrics = !requireLyrics }
                    SmartRuleChip("Last 30 Days", recentOnly) { recentOnly = !recentOnly }
                    SmartRuleChip("6+ Min", minDuration6m) { minDuration6m = !minDuration6m }
                }

                OutlinedTextField(
                    value = formatFilter,
                    onValueChange = { formatFilter = it },
                    label = { Text("Format filter (optional, e.g. FLAC)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Sort order:",
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        SmartPlaylistSort.TITLE,
                        SmartPlaylistSort.RECENTLY_ADDED,
                        SmartPlaylistSort.SAMPLE_RATE_DESC,
                        SmartPlaylistSort.DURATION_DESC
                    ).forEach { opt ->
                        SmartRuleChip(opt.label, sort == opt) { sort = opt }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim().ifEmpty { "Smart Mix" }
                    val parts = buildList {
                        if (hiResOnly) add("Hi-Res")
                        if (dsdOnly) add("DSD")
                        if (requireLyrics) add("Lyrics")
                        if (recentOnly) add("Last 30d")
                        if (minDuration6m) add("6m+")
                        if (formatFilter.isNotBlank()) add(formatFilter.trim().uppercase())
                    }
                    onConfirm(
                        SmartPlaylistRule(
                            id = "custom_${UUID.randomUUID()}",
                            name = trimmed,
                            description = if (parts.isEmpty()) "All library tracks" else parts.joinToString(" · "),
                            isBuiltIn = false,
                            hiResOnly = hiResOnly,
                            dsdOnly = dsdOnly,
                            requireLyrics = requireLyrics,
                            minDurationSec = if (minDuration6m) 360 else 0,
                            addedWithinDays = if (recentOnly) 30 else 0,
                            formatContains = formatFilter.trim(),
                            sort = sort
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.electricCyan,
                    contentColor = palette.accentOnPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("smart_playlist_save_button")
            ) {
                Text("Create", fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
            }
        }
    )
}

@Composable
private fun SmartRuleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    val shape = RoundedCornerShape(100.dp)
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(
                if (selected) palette.electricCyan.copy(alpha = 0.18f)
                else palette.secondarySurface
            )
            .border(
                width = 0.75.dp,
                color = if (selected) palette.electricCyan else palette.glassBorder,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) palette.electricCyan else palette.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = PlusJakartaSans
        )
    }
}
