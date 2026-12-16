package com.example.ui.screens.librarymy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.art.CinencciArtworkImage
import com.example.data.model.Track
import com.example.ui.screens.AlbumGroup
import com.example.ui.screens.formatAlbumDurationSummary
import com.example.ui.theme.materialyou.ArtworkSurface
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.LibraryArchetype
import com.example.ui.theme.materialyou.MaterialYouLibraryConfig
import com.example.ui.theme.materialyou.toComposeShape
import com.example.ui.theme.materialyou.toContentScale

@Immutable
data class GenreGroup(
    val name: String,
    val tracks: List<Track>,
    val albumCount: Int,
    val hiResCount: Int,
    val artworkTrack: Track?
)

@Immutable
data class ArtistGroupSummary(
    val name: String,
    val tracks: List<Track>,
    val albumCount: Int,
    val totalDurationFormatted: String,
    val representativeTrack: Track?
)

@Immutable
data class LibraryArchetypeMetrics(
    val heroHeightDp: Float,
    val horizontalPadDp: Float,
    val sectionSpacingDp: Float,
    val cardInnerPadDp: Float,
    val carouselItemWidthDp: Float,
    val isUltraDense: Boolean
)

fun metricsForArchetype(
    archetype: LibraryArchetype,
    cfg: MaterialYouLibraryConfig
): LibraryArchetypeMetrics {
    val baseSpacing = cfg.itemSpacingDp.coerceIn(2f, 18f)
    val basePad = cfg.cardPaddingDp.coerceIn(6f, 20f)
    return when (archetype) {
        LibraryArchetype.EDITORIAL -> LibraryArchetypeMetrics(
            heroHeightDp = 216f,
            horizontalPadDp = 16f,
            sectionSpacingDp = (baseSpacing + 10f).coerceAtLeast(14f),
            cardInnerPadDp = basePad,
            carouselItemWidthDp = 164f,
            isUltraDense = false
        )
        LibraryArchetype.COMPACT -> LibraryArchetypeMetrics(
            heroHeightDp = 136f,
            horizontalPadDp = 12f,
            sectionSpacingDp = (baseSpacing + 4f).coerceIn(6f, 14f),
            cardInnerPadDp = (basePad * 0.72f).coerceAtLeast(6f),
            carouselItemWidthDp = 126f,
            isUltraDense = true
        )
        LibraryArchetype.VISUAL -> LibraryArchetypeMetrics(
            heroHeightDp = 252f,
            horizontalPadDp = 14f,
            sectionSpacingDp = (baseSpacing + 12f).coerceAtLeast(16f),
            cardInnerPadDp = basePad,
            carouselItemWidthDp = 192f,
            isUltraDense = false
        )
        LibraryArchetype.MODULAR -> LibraryArchetypeMetrics(
            heroHeightDp = 186f,
            horizontalPadDp = 14f,
            sectionSpacingDp = (baseSpacing + 8f).coerceAtLeast(12f),
            cardInnerPadDp = basePad,
            carouselItemWidthDp = 152f,
            isUltraDense = false
        )
        LibraryArchetype.MINIMAL -> LibraryArchetypeMetrics(
            heroHeightDp = 162f,
            horizontalPadDp = 20f,
            sectionSpacingDp = (baseSpacing + 14f).coerceAtLeast(18f),
            cardInnerPadDp = (basePad * 0.85f).coerceAtLeast(6f),
            carouselItemWidthDp = 148f,
            isUltraDense = false
        )
        LibraryArchetype.EXPRESSIVE -> LibraryArchetypeMetrics(
            heroHeightDp = 236f,
            horizontalPadDp = 14f,
            sectionSpacingDp = (baseSpacing + 11f).coerceAtLeast(15f),
            cardInnerPadDp = (basePad + 2f).coerceAtMost(22f),
            carouselItemWidthDp = 176f,
            isUltraDense = false
        )
    }
}

fun resolveRecentlyPlayedTracks(
    tracks: List<Track>,
    recentTrackIds: List<Long>,
    currentTrack: Track?,
    limit: Int = 12
): List<Track> {
    if (tracks.isEmpty()) return emptyList()
    val byId = tracks.associateBy { it.id }
    val ordered = recentTrackIds.mapNotNull { byId[it] }.toMutableList()
    if (currentTrack != null && ordered.none { it.id == currentTrack.id }) {
        byId[currentTrack.id]?.let { ordered.add(0, it) }
    }
    return ordered.take(limit)
}

fun resolveLocalDiscovery(
    tracks: List<Track>,
    smartAlbums: List<AlbumGroup>,
    recentTrackIds: List<Long>,
    limit: Int = 8
): List<Track> {
    if (tracks.isEmpty()) return emptyList()
    val recentSet = recentTrackIds.toSet()
    val unseen = tracks.filter { !recentSet.contains(it.id) }
    val pool = unseen.ifEmpty { tracks }
    // Deterministic variety across albums/artists based on local library attributes (no hardcoded mock entries)
    val albumFirsts = smartAlbums
        .mapNotNull { alb -> alb.tracks.firstOrNull { !recentSet.contains(it.id) } ?: alb.tracks.firstOrNull() }
    val combined = (albumFirsts + pool)
        .distinctBy { it.id }
        .sortedWith(
            compareByDescending<Track> { it.isHiRes }
                .thenByDescending { it.sampleRate }
                .thenByDescending { it.dateAdded }
                .thenBy { it.id }
        )
    return combined.take(limit)
}

fun resolveHiResMasters(tracks: List<Track>, limit: Int = 12): List<Track> {
    if (tracks.isEmpty()) return emptyList()
    return tracks
        .filter { it.isHiRes || it.sampleRate >= 88200 || it.bitDepth >= 24 }
        .sortedWith(
            compareByDescending<Track> { it.sampleRate }
                .thenByDescending { it.bitDepth }
                .thenBy { it.title.lowercase() }
        )
        .take(limit)
}

fun groupGenresFromTracks(tracks: List<Track>): List<GenreGroup> {
    if (tracks.isEmpty()) return emptyList()
    val map = linkedMapOf<String, MutableList<Track>>()
    tracks.forEach { t ->
        val raw = t.genre?.trim().orEmpty()
        val label = if (raw.isEmpty() || raw.equals("unknown", ignoreCase = true) || raw.equals("other", ignoreCase = true)) {
            "Untagged Genre"
        } else {
            raw
        }
        map.getOrPut(label) { mutableListOf() }.add(t)
    }
    return map.map { (genreName, list) ->
        GenreGroup(
            name = genreName,
            tracks = list,
            albumCount = list.map { it.album.lowercase() }.distinct().size,
            hiResCount = list.count { it.isHiRes },
            artworkTrack = list.firstOrNull { !it.artworkUri.isNullOrBlank() || !it.artworkDrawable.isNullOrBlank() }
                ?: list.firstOrNull()
        )
    }.sortedWith(compareByDescending<GenreGroup> { it.tracks.size }.thenBy { it.name.lowercase() })
}

fun groupArtistsFromTracks(tracks: List<Track>): List<ArtistGroupSummary> {
    if (tracks.isEmpty()) return emptyList()
    return tracks.groupBy { it.artist }
        .map { (artistName, list) ->
            ArtistGroupSummary(
                name = artistName,
                tracks = list,
                albumCount = list.map { it.album.lowercase() }.distinct().size,
                totalDurationFormatted = formatAlbumDurationSummary(list.sumOf { it.durationMs }),
                representativeTrack = list.firstOrNull { !it.artworkUri.isNullOrBlank() || !it.artworkDrawable.isNullOrBlank() }
                    ?: list.firstOrNull()
            )
        }
        .sortedBy { it.name.lowercase() }
}

@Composable
fun MyArtworkFrame(
    track: Track?,
    surface: ArtworkSurface,
    sizeDp: Dp,
    rawArtworkEnabled: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    overrideShape: Shape? = null,
    targetSizePx: Int = 256,
    fallbackIconTint: Color = MaterialTheme.colorScheme.primary
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val style = my.config.artwork.forSurface(surface)
    val shape = overrideShape ?: style.toComposeShape()
    val containerBg = style.containerBgArgb?.let { Color(it) } ?: scheme.surfaceContainerHighest
    val innerPad = if (style.edgeToEdge || my.config.library.edgeToEdgeArtwork) 0.dp
    else (style.paddingDp * 0.35f).coerceIn(0f, 6f).dp

    Box(
        modifier = modifier
            .size(sizeDp)
            .let { m ->
                if (style.shadowElevationDp > 0f) {
                    m.shadow(style.shadowElevationDp.coerceIn(0f, 16f).dp, shape, clip = false)
                } else m
            }
            .clip(shape)
            .background(containerBg)
            .let { m -> if (innerPad > 0.dp) m.padding(innerPad) else m }
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.45f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (track != null) {
            CinencciArtworkImage(
                artworkUri = track.artworkUri,
                artworkDrawable = track.artworkDrawable,
                track = track,
                targetSizePx = targetSizePx,
                rawArtworkEnabled = rawArtworkEnabled,
                contentDescription = contentDescription,
                contentScale = if (style.preserveAspectRatio) style.toContentScale() else ContentScale.Crop,
                modifier = Modifier.size(sizeDp),
                placeholder = {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = fallbackIconTint.copy(alpha = 0.8f),
                        modifier = Modifier.size((sizeDp * 0.42f).coerceIn(18.dp, 48.dp))
                    )
                }
            )
        } else {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = fallbackIconTint.copy(alpha = 0.75f),
                modifier = Modifier.size((sizeDp * 0.42f).coerceIn(18.dp, 48.dp))
            )
        }
    }
}
