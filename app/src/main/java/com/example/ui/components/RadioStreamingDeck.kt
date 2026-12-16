package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.SpectrumVisualizerDamping
import com.example.audio.engine.SpectrumVisualizerStyle
import com.example.audio.radio.DataLimitUnit
import com.example.audio.radio.DataResetPeriod
import com.example.audio.radio.DataTrackingScope
import com.example.audio.radio.InternetRadioAvailability
import com.example.audio.radio.RadioCategory
import com.example.audio.radio.RadioDspStatus
import com.example.audio.radio.RadioPlaybackState
import com.example.audio.radio.RadioStation
import com.example.audio.radio.RadioStationAvailability
import com.example.ui.theme.AuroraColors
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.MistySlateColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.TypographyRole

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RadioStreamingDeck(
    radioState: RadioPlaybackState,
    stations: List<RadioStation>,
    selectedCategory: RadioCategory,
    searchQuery: String,
    isDirectoryLoading: Boolean,
    showIncompatibleStations: Boolean = false,
    hasLocalTrack: Boolean,
    isCompact: Boolean,
    isSpectrumVisualizerEnabled: Boolean,
    spectrumBands: FloatArray,
    spectrumVisualizerStyle: SpectrumVisualizerStyle,
    spectrumVisualizerDamping: SpectrumVisualizerDamping,
    spectrumVisualizerShowPeaks: Boolean,
    isSpectrumColorEnabled: Boolean,
    onSwitchToLocalDeck: () -> Unit,
    onOpenLibrary: () -> Unit = {},
    onSelectCategory: (RadioCategory) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: (String) -> Unit,
    onRefreshDirectory: () -> Unit,
    onToggleShowIncompatibleStations: (Boolean) -> Unit = {},
    onPlayStation: (RadioStation) -> Unit,
    onToggleFavorite: (RadioStation) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNextStation: () -> Unit = {},
    onSkipPreviousStation: () -> Unit = {},
    onStopRadio: () -> Unit,
    onSetDataLimitEnabled: (Boolean) -> Unit = {},
    onUpdateDataLimitConfig: (Double, DataLimitUnit, DataTrackingScope, DataResetPeriod) -> Unit = { _, _, _, _ -> },
    onResetDataUsage: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 10.dp)
    ) {
        // Switcher between Local Audio / Radio Streaming / Library
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            Row(
                modifier = Modifier
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(100.dp),
                        tintColor = palette.secondarySurface,
                        tintAlpha = if (palette.isDark) 0.65f else 0.78f,
                        borderColor = palette.glassBorder
                    )
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DeckModePillButton(
                    label = "Local Audio",
                    selected = false,
                    onClick = {
                        if (hasLocalTrack) onSwitchToLocalDeck() else onOpenLibrary()
                    },
                    testTag = "radio_deck_mode_local"
                )
                DeckModePillButton(
                    label = "Radio Streaming",
                    selected = true,
                    onClick = {},
                    testTag = "radio_deck_mode_radio"
                )
                DeckModePillButton(
                    label = "Library",
                    selected = false,
                    onClick = onOpenLibrary,
                    testTag = "radio_deck_open_library_pill"
                )
            }
        }

        // Network, Compatibility & DSP Capability Badges (FM Radio completely removed)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val netAccent = when (radioState.internetAvailability) {
                InternetRadioAvailability.AVAILABLE -> palette.electricCyan
                InternetRadioAvailability.INTERNET_REQUIRED -> palette.tubeAmber
                InternetRadioAvailability.STREAM_UNAVAILABLE,
                InternetRadioAvailability.DATA_LIMIT_EXHAUSTED -> palette.errorRed
            }
            StatusCapabilityBadge(
                label = radioState.internetAvailability.badgeText,
                accentColor = netAccent,
                modifier = Modifier.testTag("radio_internet_badge")
            )

            val compatLabel = when {
                radioState.isValidatingStations -> "VERIFYING STREAMS..."
                radioState.rejectedStationCount > 0 ->
                    "${radioState.compatibleStationCount} PLAYABLE • ${radioState.rejectedStationCount} FILTERED"
                else -> "${radioState.compatibleStationCount} PLAYABLE STREAMS"
            }
            StatusCapabilityBadge(
                label = compatLabel,
                accentColor = if (radioState.isValidatingStations) palette.tubeAmber else palette.bitPerfectEmerald,
                modifier = Modifier
                    .clickable(enabled = radioState.rejectedStationCount > 0) {
                        onToggleShowIncompatibleStations(!showIncompatibleStations)
                    }
                    .testTag("radio_compatibility_badge")
            )

            val dspVerified = radioState.dspStatus == RadioDspStatus.DSP_VERIFIED
            StatusCapabilityBadge(
                label = radioState.dspStatus.badgeText,
                accentColor = if (dspVerified) palette.bitPerfectEmerald else palette.textTertiary,
                modifier = Modifier.testTag("radio_dsp_badge")
            )
        }

        // Active Radio Now-Playing Stage
        ActiveRadioStageCard(
            radioState = radioState,
            isCompact = isCompact,
            isSpectrumVisualizerEnabled = isSpectrumVisualizerEnabled,
            spectrumBands = spectrumBands,
            spectrumVisualizerStyle = spectrumVisualizerStyle,
            spectrumVisualizerDamping = spectrumVisualizerDamping,
            spectrumVisualizerShowPeaks = spectrumVisualizerShowPeaks,
            isSpectrumColorEnabled = isSpectrumColorEnabled,
            onTogglePlayPause = onTogglePlayPause,
            onSkipNextStation = onSkipNextStation,
            onSkipPreviousStation = onSkipPreviousStation,
            onStopRadio = onStopRadio,
            onToggleFavorite = onToggleFavorite
        )

        // Bandwidth & Mobile Data Limiter Control Card
        RadioDataLimiterCard(
            radioState = radioState,
            onSetEnabled = onSetDataLimitEnabled,
            onUpdateConfig = onUpdateDataLimitConfig,
            onResetUsage = onResetDataUsage
        )

        // Search + Refresh row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                placeholder = {
                    Text(
                        text = "Search stations, Philippines, genres, city...",
                        fontSize = 12.sp,
                        fontFamily = PlusJakartaSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search Radio Stations",
                        tint = palette.electricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.testTag("radio_search_clear_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear Search",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        focusManager.clearFocus()
                        onSearchSubmit(searchQuery)
                    }
                ),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.electricCyan,
                    unfocusedBorderColor = palette.glassBorder,
                    focusedTextColor = if (my.isActive) scheme.onSurface else palette.textPrimary,
                    unfocusedTextColor = if (my.isActive) scheme.onSurface else palette.textPrimary,
                    focusedContainerColor = palette.secondarySurface.copy(alpha = 0.55f),
                    unfocusedContainerColor = palette.secondarySurface.copy(alpha = 0.42f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("radio_search_input")
            )

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(14.dp),
                        tintColor = palette.secondarySurface,
                        tintAlpha = if (palette.isDark) 0.65f else 0.78f,
                        borderColor = palette.electricCyan.copy(alpha = 0.42f)
                    )
                    .clickable(enabled = !isDirectoryLoading) { onRefreshDirectory() }
                    .testTag("radio_refresh_button"),
                contentAlignment = Alignment.Center
            ) {
                if (isDirectoryLoading) {
                    CircularProgressIndicator(
                        color = palette.electricCyan,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh Radio Directory",
                        tint = palette.electricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (radioState.isUsingCachedDirectory) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(12.dp),
                        tintColor = palette.tubeAmber,
                        tintAlpha = 0.14f,
                        borderColor = palette.tubeAmber.copy(alpha = 0.4f)
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WifiOff,
                    contentDescription = null,
                    tint = palette.tubeAmber,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "Showing locally cached station list. Connect to the internet to stream live audio.",
                    color = palette.tubeAmber,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Category filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RadioCategory.entries.forEach { cat ->
                val selected = selectedCategory == cat
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(100.dp),
                            tintColor = if (selected) palette.electricCyan else palette.secondarySurface,
                            tintAlpha = if (selected) 0.22f else (if (palette.isDark) 0.56f else 0.72f),
                            borderColor = if (selected) palette.electricCyan else palette.glassBorder
                        )
                        .clickable { onSelectCategory(cat) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("radio_category_${cat.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = cat.label,
                        color = if (selected) palette.electricCyan else palette.textSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = PlusJakartaSans,
                        maxLines = 1
                    )
                }
            }
        }

        // Station Directory List
        if (stations.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(18.dp),
                        tintColor = palette.secondarySurface,
                        tintAlpha = if (palette.isDark) 0.52f else 0.68f
                    )
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Radio,
                        contentDescription = null,
                        tint = palette.textTertiary,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = when {
                            isDirectoryLoading -> "Fetching live stations..."
                            !radioState.isInternetConnected -> "Internet connection required to load live radio stations."
                            selectedCategory == RadioCategory.FAVORITES -> "No favorite stations yet. Tap the heart icon on any station to save it."
                            selectedCategory == RadioCategory.RECENT -> "No recently played radio stations yet."
                            else -> "No compatible radio stations matched your filter."
                        },
                        color = palette.textSecondary,
                        fontSize = 12.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("radio_station_list"),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(stations, key = { it.stationUuid }) { station ->
                    val isActiveStation = radioState.activeStation?.stationUuid == station.stationUuid
                    RadioStationRow(
                        station = station,
                        isActive = isActiveStation,
                        isPlaying = isActiveStation && radioState.isPlaying,
                        isBuffering = isActiveStation && radioState.isBuffering,
                        isPlaybackBlockedByLimiter = radioState.isDataLimitExhausted,
                        onPlayClick = { onPlayStation(station) },
                        onFavoriteClick = { onToggleFavorite(station) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveRadioStageCard(
    radioState: RadioPlaybackState,
    isCompact: Boolean,
    isSpectrumVisualizerEnabled: Boolean,
    spectrumBands: FloatArray,
    spectrumVisualizerStyle: SpectrumVisualizerStyle,
    spectrumVisualizerDamping: SpectrumVisualizerDamping,
    spectrumVisualizerShowPeaks: Boolean,
    isSpectrumColorEnabled: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipNextStation: () -> Unit,
    onSkipPreviousStation: () -> Unit,
    onStopRadio: () -> Unit,
    onToggleFavorite: (RadioStation) -> Unit
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val active = radioState.activeStation

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(if (isCompact) 18.dp else 22.dp),
                tintColor = palette.elevatedSurface,
                tintAlpha = if (palette.isDark) 0.72f else 0.84f,
                accentColor = if (radioState.isDataLimitExhausted) palette.errorRed else palette.electricCyan,
                accentGlowAlpha = if (radioState.isPlaying) 0.14f else 0.05f,
                borderColor = when {
                    radioState.isDataLimitExhausted -> palette.errorRed.copy(alpha = 0.55f)
                    radioState.isPlaying -> palette.electricCyan.copy(alpha = 0.45f)
                    else -> palette.glassBorder
                }
            )
            .padding(if (isCompact) 12.dp else 14.dp)
            .testTag("radio_active_stage_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isCompact) 44.dp else 50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.linearGradient(
                                if (palette.isDark) listOf(Color(0xFF0E2A38), Color(0xFF162033))
                                else listOf(Color(0xFFE0F2FE), Color(0xFFE2E8F0))
                            )
                        )
                        .border(0.8.dp, palette.electricCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (radioState.isBuffering) {
                        CircularProgressIndicator(
                            color = palette.electricCyan,
                            strokeWidth = 2.2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (radioState.isPlaying) Icons.Default.GraphicEq else Icons.Default.Radio,
                            contentDescription = "Radio Stream",
                            tint = if (radioState.isDataLimitExhausted) palette.errorRed else palette.electricCyan,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val primaryTitle = active?.name ?: "Select a Radio Station"
                    CinencciMarqueeText(
                        text = primaryTitle,
                        color = if (my.isActive) scheme.onSurface else palette.textPrimary,
                        fontSize = if (isCompact) 15.sp else 17.sp,
                        fontWeight = FontWeight.Bold,
                        typographyRole = TypographyRole.TRACK_TITLES,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("radio_active_title")
                    )

                    val liveSubtitle = when {
                        !radioState.errorMessage.isNullOrBlank() -> radioState.errorMessage
                        !radioState.liveIcyTitle.isNullOrBlank() -> radioState.liveIcyTitle
                        active != null -> {
                            val srLabel = if (radioState.streamSampleRateHz > 0) {
                                "${radioState.streamSampleRateHz / 1000.0} kHz"
                            } else {
                                active.technicalSpec
                            }
                            "${active.locationLabel} • $srLabel"
                        }
                        else -> "Philippines, International, Regional & Global Streams"
                    }
                    CinencciMarqueeText(
                        text = liveSubtitle,
                        color = if (!radioState.errorMessage.isNullOrBlank()) palette.errorRed else palette.textSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        typographyRole = TypographyRole.METADATA,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("radio_active_subtitle")
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (active != null) {
                        IconButton(
                            onClick = { onToggleFavorite(active) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("radio_active_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (active.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Toggle Favorite Station",
                                tint = if (active.isFavorite) palette.errorRed else palette.textSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onSkipPreviousStation,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("radio_prev_station_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous Station",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    val playBrush = Brush.horizontalGradient(if (palette.isDark) AuroraColors else MistySlateColors)
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .shadow(6.dp, CircleShape)
                            .clip(CircleShape)
                            .background(playBrush)
                            .clickable(enabled = active != null && !radioState.isDataLimitExhausted) { onTogglePlayPause() }
                            .alpha(if (active != null && !radioState.isDataLimitExhausted) 1f else 0.42f)
                            .testTag("radio_play_pause_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (radioState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (radioState.isPlaying) "Pause Radio" else "Play Radio",
                            tint = palette.accentOnPrimary,
                            modifier = Modifier.size(23.dp)
                        )
                    }

                    IconButton(
                        onClick = onSkipNextStation,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("radio_next_station_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next Station",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    if (radioState.isPlaying || radioState.isBuffering || radioState.isPaused) {
                        IconButton(
                            onClick = onStopRadio,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("radio_stop_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Stop Radio",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isSpectrumVisualizerEnabled,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isCompact) 54.dp else 72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.pitchBlack.copy(alpha = if (palette.isDark) 0.45f else 0.10f))
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    NowPlayingSpectrumVisualizer(
                        spectrumBands = spectrumBands,
                        isPlaying = radioState.isPlaying,
                        style = spectrumVisualizerStyle,
                        damping = spectrumVisualizerDamping,
                        showPeaks = spectrumVisualizerShowPeaks,
                        showColor = isSpectrumColorEnabled,
                        isCompact = true,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RadioDataLimiterCard(
    radioState: RadioPlaybackState,
    onSetEnabled: (Boolean) -> Unit,
    onUpdateConfig: (Double, DataLimitUnit, DataTrackingScope, DataResetPeriod) -> Unit,
    onResetUsage: () -> Unit
) {
    val palette = CinencciColors
    val limiter = radioState.dataLimiter
    val exhausted = radioState.isDataLimitExhausted
    var isExpanded by remember(exhausted) { mutableStateOf(exhausted) }
    var customLimitInput by remember(limiter.limitAmount, limiter.unit) {
        mutableStateOf(
            if (limiter.limitAmount % 1.0 == 0.0) limiter.limitAmount.toInt().toString()
            else String.format(java.util.Locale.US, "%.1f", limiter.limitAmount)
        )
    }

    val accent = when {
        exhausted -> palette.errorRed
        limiter.isEnabled && limiter.progressFraction >= 0.85f -> palette.tubeAmber
        limiter.isEnabled -> palette.electricCyan
        else -> palette.textTertiary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(16.dp),
                tintColor = if (exhausted) palette.errorRed else palette.secondarySurface,
                tintAlpha = if (exhausted) 0.14f else (if (palette.isDark) 0.58f else 0.76f),
                borderColor = if (exhausted) palette.errorRed.copy(alpha = 0.52f) else palette.glassBorder
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("radio_data_limiter_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { isExpanded = !isExpanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (exhausted) Icons.Default.Warning else Icons.Default.DataUsage,
                contentDescription = "Radio Data Limiter",
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (exhausted) {
                        "Data Allowance Exhausted"
                    } else {
                        "Stream Data Limiter • ${limiter.usedFormatted} / ${limiter.limitFormatted}"
                    },
                    color = if (exhausted) palette.errorRed else palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("radio_data_limiter_summary")
                )
                Text(
                    text = if (limiter.isEnabled) {
                        "${limiter.remainingFormatted} remaining • ${limiter.trackingScope.label} • ${limiter.resetPeriod.label}"
                    } else {
                        "Off • Tap to configure metered stream data cap"
                    },
                    color = palette.textSecondary,
                    fontSize = 10.sp,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = limiter.isEnabled,
                onCheckedChange = onSetEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = accent
                ),
                modifier = Modifier.testTag("radio_data_limiter_toggle")
            )
            Icon(
                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse Data Limiter" else "Expand Data Limiter",
                tint = palette.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }

        if (limiter.isEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(palette.pitchBlack.copy(alpha = 0.45f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(limiter.progressFraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(100.dp))
                        .background(accent)
                )
            }
        }

        if (exhausted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(10.dp),
                        tintColor = palette.errorRed,
                        tintAlpha = 0.16f,
                        borderColor = palette.errorRed.copy(alpha = 0.5f)
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("radio_data_limit_exhausted_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Streaming stopped. Reset usage or raise cap to resume.",
                    color = palette.errorRed,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.errorRed.copy(alpha = 0.24f))
                        .clickable { onResetUsage() }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("radio_data_limit_quick_reset")
                ) {
                    Text(
                        text = "Reset",
                        color = palette.textPrimary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customLimitInput,
                        onValueChange = { txt ->
                            customLimitInput = txt
                            txt.toDoubleOrNull()?.takeIf { it >= 1.0 }?.let { amount ->
                                onUpdateConfig(amount, limiter.unit, limiter.trackingScope, limiter.resetPeriod)
                            }
                        },
                        singleLine = true,
                        label = { Text("Allowance", fontSize = 10.sp) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("radio_data_limit_input")
                    )

                    DataLimitUnit.entries.forEach { u ->
                        val sel = limiter.unit == u
                        FilterPillChip(
                            label = u.label,
                            selected = sel,
                            accent = palette.electricCyan,
                            onClick = {
                                onUpdateConfig(limiter.limitAmount, u, limiter.trackingScope, limiter.resetPeriod)
                            },
                            testTag = "radio_data_unit_${u.name.lowercase()}"
                        )
                    }
                }

                // Quick presets
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        Triple("100 MB", 100.0, DataLimitUnit.MB),
                        Triple("500 MB", 500.0, DataLimitUnit.MB),
                        Triple("1 GB", 1.0, DataLimitUnit.GB),
                        Triple("5 GB", 5.0, DataLimitUnit.GB)
                    ).forEach { (label, amt, u) ->
                        val isMatch = limiter.unit == u && kotlin.math.abs(limiter.limitAmount - amt) < 0.05
                        FilterPillChip(
                            label = label,
                            selected = isMatch,
                            accent = palette.electricCyan,
                            onClick = {
                                onUpdateConfig(amt, u, limiter.trackingScope, limiter.resetPeriod)
                            },
                            testTag = "radio_data_preset_${label.replace(" ", "_").lowercase()}"
                        )
                    }
                }

                // Tracking scope
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DataTrackingScope.entries.forEach { sc ->
                        FilterPillChip(
                            label = sc.label,
                            selected = limiter.trackingScope == sc,
                            accent = palette.electricCyan,
                            onClick = {
                                onUpdateConfig(limiter.limitAmount, limiter.unit, sc, limiter.resetPeriod)
                            },
                            modifier = Modifier.weight(1f),
                            testTag = "radio_data_scope_${sc.name.lowercase()}"
                        )
                    }
                }

                // Reset schedule + manual Reset Now
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DataResetPeriod.entries.forEach { p ->
                        FilterPillChip(
                            label = p.label,
                            selected = limiter.resetPeriod == p,
                            accent = palette.electricCyan,
                            onClick = {
                                onUpdateConfig(limiter.limitAmount, limiter.unit, limiter.trackingScope, p)
                            },
                            testTag = "radio_data_period_${p.name.lowercase()}"
                        )
                    }
                    FilterPillChip(
                        label = "Reset Now",
                        selected = false,
                        accent = palette.tubeAmber,
                        onClick = onResetUsage,
                        testTag = "radio_data_reset_now_button"
                    )
                }

                Text(
                    text = "Cinencci meters only its own radio stream HTTP bytes. System-wide cellular totals may differ due to other apps and OS traffic.",
                    color = palette.textTertiary,
                    fontSize = 10.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }
    }
}

@Composable
private fun FilterPillChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    val palette = CinencciColors
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .cinencciGlassPanel(
                shape = RoundedCornerShape(10.dp),
                tintColor = if (selected) accent else palette.interactiveSurface,
                tintAlpha = if (selected) 0.22f else 0.55f,
                borderColor = if (selected) accent else palette.glassBorder
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .let { if (testTag.isNotEmpty()) it.testTag(testTag) else it },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else palette.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = PlusJakartaSans,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RadioStationRow(
    station: RadioStation,
    isActive: Boolean,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isPlaybackBlockedByLimiter: Boolean,
    onPlayClick: () -> Unit,
    onFavoriteClick: () -> Unit
) {
    val palette = CinencciColors
    val unavailable = station.isRejected || isPlaybackBlockedByLimiter
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .alpha(if (station.isRejected) 0.62f else 1f)
            .cinencciGlassPanel(
                shape = RoundedCornerShape(16.dp),
                tintColor = when {
                    station.isRejected -> palette.errorRed
                    isActive -> palette.electricCyan
                    else -> palette.secondarySurface
                },
                tintAlpha = when {
                    station.isRejected -> 0.08f
                    isActive -> 0.16f
                    else -> if (palette.isDark) 0.56f else 0.74f
                },
                borderColor = when {
                    station.isRejected -> palette.errorRed.copy(alpha = 0.35f)
                    isActive -> palette.electricCyan.copy(alpha = 0.52f)
                    else -> palette.glassBorder
                }
            )
            .clickable(enabled = !station.isRejected) { onPlayClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("radio_station_${station.stationUuid}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    when {
                        station.isRejected -> palette.errorRed.copy(alpha = 0.14f)
                        isActive -> palette.electricCyan.copy(alpha = 0.18f)
                        else -> palette.interactiveSurface.copy(alpha = 0.7f)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isBuffering) {
                CircularProgressIndicator(
                    color = palette.electricCyan,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.GraphicEq else Icons.Default.Radio,
                    contentDescription = station.name,
                    tint = when {
                        station.isRejected -> palette.errorRed
                        isActive -> palette.electricCyan
                        else -> palette.textSecondary
                    },
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = station.name,
                color = when {
                    station.isRejected -> palette.textSecondary
                    isActive -> palette.electricCyan
                    else -> palette.textPrimary
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (station.isRejected) {
                    "${station.availability.label} • ${station.compatibilityReason.ifBlank { station.locationLabel }}"
                } else {
                    "${station.locationLabel} • ${station.genreSummary} • ${station.technicalSpec}"
                },
                color = if (unavailable && station.isRejected) palette.errorRed else palette.textSecondary,
                fontSize = 10.5.sp,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onFavoriteClick,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("radio_fav_${station.stationUuid}")
        ) {
            Icon(
                imageVector = if (station.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = if (station.isFavorite) "Remove Favorite" else "Add Favorite",
                tint = if (station.isFavorite) palette.errorRed else palette.textTertiary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun DeckModePillButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val palette = CinencciColors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(if (selected) palette.electricCyan.copy(alpha = 0.22f) else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) palette.electricCyan else palette.textSecondary,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun StatusCapabilityBadge(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .cinencciGlassPanel(
                shape = RoundedCornerShape(100.dp),
                tintColor = accentColor,
                tintAlpha = 0.14f,
                borderColor = accentColor.copy(alpha = 0.42f),
                borderWidth = 0.75.dp
            )
            .padding(horizontal = 9.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = accentColor,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            maxLines = 1
        )
    }
}
