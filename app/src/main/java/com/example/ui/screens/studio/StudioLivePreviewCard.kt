package com.example.ui.screens.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.art.CinencciArtworkImage
import com.example.data.model.Track
import com.example.ui.components.CinencciMarqueeText
import com.example.ui.components.MaterialYouPlaybackSeekBar
import com.example.ui.components.TrackItem
import com.example.ui.theme.CinencciTheme
import com.example.ui.theme.materialyou.AppIconVariant
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.MaterialYouButtonStyle
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouSwitch
import com.example.ui.theme.materialyou.SplashBackgroundMode
import com.example.ui.theme.materialyou.SplashLogoStyle
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.materialYouLibraryCard
import com.example.ui.theme.materialyou.resolveMaterialYouIsDark
import com.example.ui.theme.materialyou.toComposeShape
import com.example.ui.theme.materialyou.toContentScale

enum class StudioPreviewMode(val label: String) {
    NOW_PLAYING("Now Playing"),
    TRACK_LIST("Track List"),
    GRID("Grid"),
    CONTROLS("Controls"),
    APP_ICON("App Icon"),
    SPLASH("Splash"),
    WIDGET("Widget")
}

@Composable
fun StudioLivePreviewCard(
    draftConfig: MaterialYouConfig,
    currentTrack: Track?,
    isPlaying: Boolean,
    previewMode: StudioPreviewMode,
    onSelectPreviewMode: (StudioPreviewMode) -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val previewDark = resolveMaterialYouIsDark(draftConfig.color, systemDark)
    val sampleTrack = remember(currentTrack) {
        currentTrack ?: Track(
            id = 9001L,
            uri = "",
            filePath = "",
            title = "Midnight Nocturne (Master)",
            artist = "Cinencci Reference Ensemble",
            album = "Studio Sessions Vol. II",
            durationMs = 248000L,
            sampleRate = 96000,
            bitDepth = 24,
            channels = 2,
            bitrateKbps = 4608,
            format = "FLAC",
            fileSizeBytes = 64000000L,
            signatureHash = "preview",
            dynamicRangeScore = 14,
            isHiRes = true
        )
    }

    CinencciTheme(
        darkTheme = previewDark,
        isMaterialYou = true,
        materialYouConfig = draftConfig,
        systemDark = systemDark
    ) {
        val scheme = MaterialTheme.colorScheme
        val my = CinencciMaterialYou
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(scheme.background)
                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(24.dp))
                .padding(12.dp)
                .testTag("studio_live_preview_card"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StudioChoiceChips(
                items = StudioPreviewMode.entries,
                selected = previewMode,
                itemLabel = { it.label },
                onSelect = onSelectPreviewMode,
                scrollable = true,
                tagPrefix = "preview_mode"
            )

            when (previewMode) {
                StudioPreviewMode.NOW_PLAYING -> PreviewNowPlayingPane(draftConfig, sampleTrack, isPlaying)
                StudioPreviewMode.TRACK_LIST -> {
                    TrackItem(
                        track = sampleTrack,
                        isCurrentTrack = true,
                        isPlaying = isPlaying,
                        onClick = {},
                        onPlayNext = {},
                        onAddToQueue = {}
                    )
                }
                StudioPreviewMode.GRID -> PreviewGridPane(draftConfig, sampleTrack)
                StudioPreviewMode.CONTROLS -> PreviewControlsPane(draftConfig)
                StudioPreviewMode.APP_ICON -> PreviewAppIconPane(draftConfig)
                StudioPreviewMode.SPLASH -> PreviewSplashPane(draftConfig)
                StudioPreviewMode.WIDGET -> PreviewWidgetPane(draftConfig, sampleTrack, isPlaying)
            }
        }
    }
}

@Composable
private fun PreviewNowPlayingPane(
    config: MaterialYouConfig,
    track: Track,
    isPlaying: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    var demoProgress by remember { mutableFloatStateOf(0.42f) }
    val artStyle = config.artwork.nowPlaying
    val artShape = artStyle.toComposeShape()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainer)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .shadow(artStyle.shadowElevationDp.coerceAtMost(12f).dp, artShape)
                .clip(artShape)
                .background(artStyle.containerBgArgb?.let { Color(it) } ?: scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            CinencciArtworkImage(
                artworkUri = track.artworkUri,
                artworkDrawable = track.artworkDrawable,
                track = track,
                targetSizePx = 180,
                contentDescription = track.title,
                contentScale = artStyle.toContentScale(),
                modifier = Modifier.fillMaxSize(),
                placeholder = {
                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(30.dp))
                }
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CinencciMarqueeText(
                text = track.title,
                color = scheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                typographyRole = TypographyRole.TRACK_TITLES
            )
            CinencciMarqueeText(
                text = "${track.artist} • ${track.album}",
                color = scheme.onSurfaceVariant,
                fontSize = 11.5.sp,
                typographyRole = TypographyRole.ARTIST_NAMES
            )
            MaterialYouPlaybackSeekBar(
                config = config.progressBar,
                currentTrack = track,
                isPlaying = isPlaying,
                animatedProgress = demoProgress,
                safeDuration = track.durationMs.coerceAtLeast(1L),
                positionMs = (demoProgress * track.durationMs).toLong(),
                isDraggingSeekSlider = false,
                isLoopActive = false,
                loopStartMs = null,
                loopEndMs = null,
                isCompact = true,
                scrubPrecisionLabel = "1:1 SCRUB",
                onDragStart = { p, _, _ -> demoProgress = p },
                onDragMove = { p, _, _ -> demoProgress = p },
                onDragEnd = { ms -> demoProgress = (ms.toFloat() / track.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f) },
                onTapSeek = { ms -> demoProgress = (ms.toFloat() / track.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f) },
                onJumpToLoopPoint = {}
            )
        }
    }
}

@Composable
private fun PreviewGridPane(config: MaterialYouConfig, track: Track) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    val lib = config.library
    val artStyle = config.artwork.albumGrid
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        repeat(2) { idx ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .materialYouLibraryCard(lib.cardStyle, lib.cardCornerRadiusDp, lib.cardElevationDp, lib.customCardContainerArgb)
                    .padding(if (lib.edgeToEdgeArtwork) 0.dp else 8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(artStyle.toComposeShape())
                        .background(scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    CinencciArtworkImage(
                        artworkUri = track.artworkUri,
                        artworkDrawable = track.artworkDrawable,
                        track = track,
                        targetSizePx = 180,
                        contentDescription = track.album,
                        contentScale = artStyle.toContentScale(),
                        modifier = Modifier.fillMaxSize(),
                        placeholder = {
                            Icon(Icons.Default.MusicNote, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(28.dp))
                        }
                    )
                }
                Column(modifier = if (lib.edgeToEdgeArtwork) Modifier.padding(8.dp) else Modifier.padding(top = 6.dp)) {
                    Text(
                        text = if (idx == 0) track.album else "Ambient Acoustics",
                        color = scheme.onSurface,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = my.fontFamilyFor(TypographyRole.ALBUM_NAMES),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        color = scheme.onSurfaceVariant,
                        fontSize = 10.5.sp,
                        fontFamily = my.fontFamilyFor(TypographyRole.ARTIST_NAMES),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewControlsPane(config: MaterialYouConfig) {
    val scheme = MaterialTheme.colorScheme
    val comp = config.components
    var checked by remember { mutableStateOf(true) }
    var sliderVal by remember { mutableFloatStateOf(0.65f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainer)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(comp.searchCornerRadiusDp.dp))
                .background(comp.customSearchBgArgb?.let { Color(it) } ?: scheme.surfaceContainerHigh)
                .border(1.dp, comp.customSearchBorderArgb?.let { Color(it) } ?: scheme.outlineVariant, RoundedCornerShape(comp.searchCornerRadiusDp.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = comp.customSearchIconArgb?.let { Color(it) } ?: scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text("Search library...", color = comp.customSearchTextArgb?.let { Color(it) } ?: scheme.onSurfaceVariant, fontSize = 12.sp)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (comp.buttonStyle) {
                MaterialYouButtonStyle.FILLED -> Button(onClick = {}, shape = RoundedCornerShape(comp.buttonCornerRadiusDp.dp)) { Text("Play All") }
                MaterialYouButtonStyle.TONAL -> FilledTonalButton(onClick = {}, shape = RoundedCornerShape(comp.buttonCornerRadiusDp.dp)) { Text("Play All") }
                MaterialYouButtonStyle.OUTLINED -> OutlinedButton(onClick = {}, shape = RoundedCornerShape(comp.buttonCornerRadiusDp.dp)) { Text("Play All") }
                MaterialYouButtonStyle.TEXT -> TextButton(onClick = {}, shape = RoundedCornerShape(comp.buttonCornerRadiusDp.dp)) { Text("Play All") }
            }
            MaterialYouSwitch(checked = checked, onCheckedChange = { checked = it })
        }
        Slider(value = sliderVal, onValueChange = { sliderVal = it })
    }
}

@Composable
private fun PreviewAppIconPane(config: MaterialYouConfig) {
    val scheme = MaterialTheme.colorScheme
    val v = config.appIcon.variant
    val (bg, fg) = when (v) {
        AppIconVariant.DEFAULT -> Color(0xFF0E141C) to Color(0xFF00E5FF)
        AppIconVariant.MATERIAL_YOU -> scheme.primaryContainer to scheme.onPrimaryContainer
        AppIconVariant.MONOCHROME -> Color(0xFF1A1C1E) to Color(0xFFF2F4F8)
        AppIconVariant.SAPPHIRE_STUDIO -> Color(0xFF1B3B6F) to Color(0xFFE5EEFF)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(68.dp).clip(RoundedCornerShape(18.dp)).background(bg).border(1.dp, scheme.outlineVariant, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.MusicNote, contentDescription = v.label, tint = fg, modifier = Modifier.size(36.dp))
        }
        Spacer(modifier = Modifier.size(16.dp))
        Box(
            modifier = Modifier.size(68.dp).clip(CircleShape).background(bg).border(1.dp, scheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.MusicNote, contentDescription = v.label, tint = fg, modifier = Modifier.size(36.dp))
        }
    }
}

@Composable
private fun PreviewSplashPane(config: MaterialYouConfig) {
    val scheme = MaterialTheme.colorScheme
    val splash = config.splash
    val bg = when (splash.backgroundMode) {
        SplashBackgroundMode.THEME_SURFACE -> scheme.background
        SplashBackgroundMode.DYNAMIC_ACCENT -> scheme.primaryContainer
        SplashBackgroundMode.SOLID_DARK -> Color(0xFF0B0E14)
        SplashBackgroundMode.SOLID_LIGHT -> Color(0xFFF8FAFC)
        SplashBackgroundMode.CUSTOM -> splash.customBackgroundArgb?.let { Color(it) } ?: scheme.background
    }
    val tint = when (splash.logoStyle) {
        SplashLogoStyle.ORIGINAL -> Color(0xFF00E5FF)
        SplashLogoStyle.MATERIAL_YOU -> scheme.primary
        SplashLogoStyle.MONOCHROME -> if (bg == Color(0xFFF8FAFC)) Color(0xFF111827) else Color(0xFFF8FAFC)
        SplashLogoStyle.CUSTOM_TINT -> splash.customLogoTintArgb?.let { Color(it) } ?: scheme.primary
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(110.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.MusicNote, contentDescription = null, tint = tint, modifier = Modifier.size(34.dp))
            Text("CINENCCI", color = tint, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        }
    }
}

@Composable
private fun PreviewWidgetPane(config: MaterialYouConfig, track: Track, isPlaying: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val w = config.widgets.studio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(w.cornerRadiusDp.coerceIn(8f, 28f).dp))
            .background(if (w.syncWithMaterialYouTheme) scheme.surfaceContainerHigh else (w.customBgArgb?.let { Color(it) } ?: scheme.surfaceContainerHigh))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size((56f * w.artworkSizeScale.coerceIn(0.7f, 1.25f)).dp)
                .clip(if (w.artworkCircle) CircleShape else RoundedCornerShape(w.artworkCornerRadiusDp.dp))
                .background(scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.MusicNote, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(28.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(track.title, color = scheme.onSurface, fontSize = (13f * w.textScale).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (w.showAlbumInfo) {
                Text("${track.artist} • ${track.album}", color = scheme.onSurfaceVariant, fontSize = (11f * w.textScale).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Default.SkipPrevious, contentDescription = null, tint = scheme.onSurface)
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).background(scheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(20.dp))
            }
            Icon(Icons.Default.SkipNext, contentDescription = null, tint = scheme.onSurface)
        }
    }
}
