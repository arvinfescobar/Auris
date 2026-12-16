package com.example.ui.screens.librarymy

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.PlaylistWithCount
import com.example.data.model.Track
import com.example.ui.components.TrackItem
import com.example.ui.screens.AlbumGroup
import com.example.ui.screens.FolderGroup
import com.example.ui.theme.materialyou.ArtworkSurface
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.LibraryArchetype
import com.example.ui.theme.materialyou.LibraryDestination
import com.example.ui.theme.materialyou.LibraryHomeSectionConfig
import com.example.ui.theme.materialyou.LibraryHomeSectionType
import com.example.ui.theme.materialyou.LibrarySectionLayout
import com.example.ui.theme.materialyou.LibraryTypographyRole
import com.example.ui.theme.materialyou.ensureContrastForeground
import com.example.ui.theme.materialyou.materialYouLibraryCard
import com.example.ui.theme.materialyou.rememberAlbumArtDerivedColor
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaterialYouLibraryHomeFeed(
    tracks: List<Track>,
    smartAlbums: List<AlbumGroup>,
    artists: List<ArtistGroupSummary>,
    playlists: List<PlaylistWithCount>,
    genres: List<GenreGroup>,
    folders: List<FolderGroup>,
    recentTracks: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean,
    listState: LazyListState,
    bottomPaddingDp: Float,
    onNavigateDestination: (LibraryDestination) -> Unit,
    onTrackClick: (Track) -> Unit,
    onPlayTrackList: (List<Track>, Int) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenArtist: (ArtistGroupSummary) -> Unit,
    onOpenPlaylist: (PlaylistWithCount) -> Unit,
    onOpenFolder: (FolderGroup) -> Unit,
    onOpenGenre: (GenreGroup) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    val metrics = remember(libCfg.archetype, libCfg) { metricsForArchetype(libCfg.archetype, libCfg) }

    val hiResMasters = remember(tracks) { resolveHiResMasters(tracks, limit = 12) }
    val recentIds = remember(recentTracks) { recentTracks.map { it.id } }
    val discoveryTracks = remember(tracks, smartAlbums, recentIds) {
        resolveLocalDiscovery(tracks, smartAlbums, recentIds, limit = 10)
    }
    val spotlightTrack = remember(recentTracks, discoveryTracks, tracks, currentTrack) {
        currentTrack ?: recentTracks.firstOrNull() ?: discoveryTracks.firstOrNull() ?: tracks.firstOrNull()
    }
    val dynamicCoverAccent = rememberAlbumArtDerivedColor(
        track = if (libCfg.useRealDynamicCoverTint) spotlightTrack else null,
        fallback = scheme.primary,
        isDarkSurface = my.isDark
    )

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("my_library_home_feed"),
        contentPadding = PaddingValues(
            start = metrics.horizontalPadDp.dp,
            end = metrics.horizontalPadDp.dp,
            top = 8.dp,
            bottom = bottomPaddingDp.dp
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacingDp.dp)
    ) {
        if (tracks.isEmpty()) {
            item(key = "my_home_empty") {
                MyEmptyHomeBanner(onScanClick = onScanClick)
            }
            return@LazyColumn
        }

        if (libCfg.enableEditorialHero && spotlightTrack != null) {
            item(key = "my_home_editorial_hero") {
                MyEditorialHeroBanner(
                    spotlight = spotlightTrack,
                    totalTracks = tracks.size,
                    albumCount = smartAlbums.size,
                    artistCount = artists.size,
                    hiResCount = hiResMasters.size,
                    dynamicAccent = dynamicCoverAccent,
                    archetype = libCfg.archetype,
                    heroHeightDp = metrics.heroHeightDp,
                    rawArtworkEnabled = rawArtworkEnabled,
                    onPlaySpotlight = { onTrackClick(spotlightTrack) },
                    onShuffleAll = {
                        if (tracks.isNotEmpty()) {
                            onPlayTrackList(tracks.shuffled(), 0)
                        }
                    }
                )
            }
        }

        if (libCfg.showGenreChips && genres.isNotEmpty()) {
            item(key = "my_home_genre_ribbon") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    genres.take(10).forEach { genre ->
                        Box(
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.secondaryContainer.copy(alpha = 0.78f))
                                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                .clickable { onOpenGenre(genre) }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                                .testTag("my_genre_chip_${genre.name.lowercase().replace(" ", "_")}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${genre.name} • ${genre.tracks.size}",
                                style = my.libraryRoleStyle(LibraryTypographyRole.BADGES_TAGS, 11.5f),
                                color = scheme.onSecondaryContainer,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        val visibleSections = libCfg.homeSections.filter { it.visible }
        visibleSections.forEach { sec ->
            item(key = "my_sec_${sec.type.name}") {
                MyHomeSectionBlock(
                    section = sec,
                    metrics = metrics,
                    tracks = tracks,
                    smartAlbums = smartAlbums,
                    artists = artists,
                    playlists = playlists,
                    genres = genres,
                    folders = folders,
                    recentTracks = recentTracks,
                    discoveryTracks = discoveryTracks,
                    hiResMasters = hiResMasters,
                    currentTrack = currentTrack,
                    isPlaying = isPlaying,
                    rawArtworkEnabled = rawArtworkEnabled,
                    onNavigateDestination = onNavigateDestination,
                    onTrackClick = onTrackClick,
                    onPlayTrackList = onPlayTrackList,
                    onOpenAlbum = onOpenAlbum,
                    onOpenArtist = onOpenArtist,
                    onOpenPlaylist = onOpenPlaylist,
                    onOpenFolder = onOpenFolder,
                    onOpenGenre = onOpenGenre,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue
                )
            }
        }
    }
}

@Composable
private fun MyEditorialHeroBanner(
    spotlight: Track,
    totalTracks: Int,
    albumCount: Int,
    artistCount: Int,
    hiResCount: Int,
    dynamicAccent: Color,
    archetype: LibraryArchetype,
    heroHeightDp: Float,
    rawArtworkEnabled: Boolean,
    onPlaySpotlight: () -> Unit,
    onShuffleAll: () -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    val cornerDp = libCfg.heroCornerRadiusDp.coerceIn(10f, 36f).dp
    val shape = RoundedCornerShape(cornerDp)
    val startContainer = scheme.primaryContainer
    val endContainer = dynamicAccent.copy(alpha = if (my.isDark) 0.28f else 0.18f)
    val bannerBrush = Brush.linearGradient(listOf(startContainer, scheme.surfaceContainerHigh, endContainer))
    val ink = scheme.onSurface

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = heroHeightDp.dp)
            .clip(shape)
            .background(bannerBrush)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), shape)
            .padding(if (archetype == LibraryArchetype.COMPACT) 14.dp else 18.dp)
            .testTag("my_library_editorial_hero")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = when (archetype) {
                        LibraryArchetype.EDITORIAL -> "CURATED STUDIO ARCHIVE"
                        LibraryArchetype.COMPACT -> "FAST INDEX"
                        LibraryArchetype.VISUAL -> "VISUAL SHOWCASE"
                        LibraryArchetype.MODULAR -> "MODULAR DECK"
                        LibraryArchetype.MINIMAL -> "LOCAL COLLECTION"
                        LibraryArchetype.EXPRESSIVE -> "SONIC CANVAS"
                    },
                    style = my.libraryRoleStyle(LibraryTypographyRole.BADGES_TAGS, 10.5f, baseLetterSpacingSp = 1.1f),
                    color = dynamicAccent
                )
                Text(
                    text = spotlight.title,
                    style = my.libraryRoleStyle(LibraryTypographyRole.SCREEN_HEADER, if (archetype == LibraryArchetype.COMPACT) 18f else 22f),
                    color = ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${spotlight.artist} • ${spotlight.album}",
                    style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 13f),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$totalTracks tracks • $albumCount albums • $artistCount artists" +
                        if (hiResCount > 0) " • $hiResCount Hi-Res" else "",
                    style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11f),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onPlaySpotlight,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = dynamicAccent,
                            contentColor = ensureContrastForeground(dynamicAccent)
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("my_hero_play_spotlight_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Play", style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 12.5f))
                    }
                    Button(
                        onClick = onShuffleAll,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.surfaceContainerHighest,
                            contentColor = scheme.onSurface
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("my_hero_shuffle_all_button")
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Shuffle", style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 12.5f))
                    }
                }
            }

            if (archetype != LibraryArchetype.COMPACT) {
                MyArtworkFrame(
                    track = spotlight,
                    surface = ArtworkSurface.ALBUM_GRID,
                    sizeDp = if (archetype == LibraryArchetype.VISUAL) 118.dp else 96.dp,
                    rawArtworkEnabled = rawArtworkEnabled,
                    contentDescription = spotlight.album,
                    targetSizePx = 320
                )
            }
        }
    }
}

@Composable
private fun MyHomeSectionBlock(
    section: LibraryHomeSectionConfig,
    metrics: LibraryArchetypeMetrics,
    tracks: List<Track>,
    smartAlbums: List<AlbumGroup>,
    artists: List<ArtistGroupSummary>,
    playlists: List<PlaylistWithCount>,
    genres: List<GenreGroup>,
    folders: List<FolderGroup>,
    recentTracks: List<Track>,
    discoveryTracks: List<Track>,
    hiResMasters: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean,
    onNavigateDestination: (LibraryDestination) -> Unit,
    onTrackClick: (Track) -> Unit,
    onPlayTrackList: (List<Track>, Int) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenArtist: (ArtistGroupSummary) -> Unit,
    onOpenPlaylist: (PlaylistWithCount) -> Unit,
    onOpenFolder: (FolderGroup) -> Unit,
    onOpenGenre: (GenreGroup) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    val maxN = section.maxItems.coerceIn(2, 24)

    val seeAllDest: LibraryDestination? = when (section.type) {
        LibraryHomeSectionType.ALBUMS -> LibraryDestination.ALBUMS
        LibraryHomeSectionType.ARTISTS -> LibraryDestination.ARTISTS
        LibraryHomeSectionType.PLAYLISTS -> LibraryDestination.PLAYLISTS
        LibraryHomeSectionType.GENRES -> LibraryDestination.GENRES
        LibraryHomeSectionType.FOLDERS -> LibraryDestination.FOLDERS
        LibraryHomeSectionType.TRACKS,
        LibraryHomeSectionType.HI_RES_MASTERS,
        LibraryHomeSectionType.FEATURED_DISCOVERY,
        LibraryHomeSectionType.RECENTLY_PLAYED -> LibraryDestination.TRACKS
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("my_home_section_${section.type.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (libCfg.showSectionHeadings) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = section.type.label,
                    style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 17f),
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (seeAllDest != null) {
                    TextButton(
                        onClick = { onNavigateDestination(seeAllDest) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(
                            text = "Explore",
                            style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 12f),
                            color = scheme.primary
                        )
                        Spacer(Modifier.width(3.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Explore ${section.type.label}",
                            tint = scheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        when (section.type) {
            LibraryHomeSectionType.RECENTLY_PLAYED -> {
                val list = recentTracks.take(maxN)
                if (list.isEmpty()) {
                    MyInlineHintCard("Start playing tracks from your library to build Recently Played history.")
                } else {
                    MyTrackCollectionLayout(
                        tracks = list,
                        layout = section.layout,
                        itemWidthDp = metrics.carouselItemWidthDp,
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        rawArtworkEnabled = rawArtworkEnabled,
                        onTrackClick = onTrackClick,
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue
                    )
                }
            }
            LibraryHomeSectionType.FEATURED_DISCOVERY -> {
                val list = discoveryTracks.take(maxN)
                if (list.isNotEmpty()) {
                    MyTrackCollectionLayout(
                        tracks = list,
                        layout = section.layout,
                        itemWidthDp = metrics.carouselItemWidthDp,
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        rawArtworkEnabled = rawArtworkEnabled,
                        onTrackClick = onTrackClick,
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue
                    )
                }
            }
            LibraryHomeSectionType.HI_RES_MASTERS -> {
                val list = hiResMasters.take(maxN)
                if (list.isEmpty()) {
                    MyInlineHintCard("No 24-bit or >48kHz Hi-Res tracks indexed yet.")
                } else {
                    MyTrackCollectionLayout(
                        tracks = list,
                        layout = section.layout,
                        itemWidthDp = metrics.carouselItemWidthDp,
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        rawArtworkEnabled = rawArtworkEnabled,
                        onTrackClick = onTrackClick,
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue
                    )
                }
            }
            LibraryHomeSectionType.TRACKS -> {
                MyTrackCollectionLayout(
                    tracks = tracks.take(maxN),
                    layout = section.layout,
                    itemWidthDp = metrics.carouselItemWidthDp,
                    currentTrack = currentTrack,
                    isPlaying = isPlaying,
                    rawArtworkEnabled = rawArtworkEnabled,
                    onTrackClick = onTrackClick,
                    onPlayNext = onPlayNext,
                    onAddToQueue = onAddToQueue
                )
            }
            LibraryHomeSectionType.ALBUMS -> {
                val albs = smartAlbums.take(maxN)
                if (section.layout == LibrarySectionLayout.TWO_COL_GRID) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        albs.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { album ->
                                    MyAlbumShelfCard(
                                        album = album,
                                        rawArtworkEnabled = rawArtworkEnabled,
                                        onClick = { onOpenAlbum(album) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(albs, key = { it.albumKey }) { album ->
                            MyAlbumShelfCard(
                                album = album,
                                rawArtworkEnabled = rawArtworkEnabled,
                                onClick = { onOpenAlbum(album) },
                                modifier = Modifier.width(metrics.carouselItemWidthDp.dp)
                            )
                        }
                    }
                }
            }
            LibraryHomeSectionType.ARTISTS -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(artists.take(maxN), key = { it.name }) { artist ->
                        MyArtistPillCard(
                            artist = artist,
                            rawArtworkEnabled = rawArtworkEnabled,
                            onClick = { onOpenArtist(artist) }
                        )
                    }
                }
            }
            LibraryHomeSectionType.GENRES -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(genres.take(maxN), key = { it.name }) { genre ->
                        MyGenreDeckCard(
                            genre = genre,
                            rawArtworkEnabled = rawArtworkEnabled,
                            onClick = { onOpenGenre(genre) }
                        )
                    }
                }
            }
            LibraryHomeSectionType.PLAYLISTS -> {
                if (playlists.isEmpty()) {
                    MyInlineHintCard("Create a playlist in the Playlists tab to pin it on Home.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        playlists.take(maxN).forEach { pl ->
                            MyPlaylistRowTile(playlist = pl, onClick = { onOpenPlaylist(pl) })
                        }
                    }
                }
            }
            LibraryHomeSectionType.FOLDERS -> {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    folders.take(maxN).forEach { fld ->
                        MyFolderRowTile(folder = fld, onClick = { onOpenFolder(fld) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MyTrackCollectionLayout(
    tracks: List<Track>,
    layout: LibrarySectionLayout,
    itemWidthDp: Float,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean,
    onTrackClick: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit
) {
    when (layout) {
        LibrarySectionLayout.LIST_STACK, LibrarySectionLayout.COMPACT_ROW -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tracks.forEach { t ->
                    TrackItem(
                        track = t,
                        isCurrentTrack = currentTrack?.id == t.id,
                        isPlaying = isPlaying,
                        rawArtworkEnabled = rawArtworkEnabled,
                        onClick = { onTrackClick(t) },
                        onPlayNext = { onPlayNext(t) },
                        onAddToQueue = { onAddToQueue(t) }
                    )
                }
            }
        }
        LibrarySectionLayout.TWO_COL_GRID -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tracks.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { t ->
                            MySquareTrackCard(
                                track = t,
                                isCurrent = currentTrack?.id == t.id,
                                rawArtworkEnabled = rawArtworkEnabled,
                                onClick = { onTrackClick(t) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        LibrarySectionLayout.HORIZONTAL_CAROUSEL, LibrarySectionLayout.HERO_CARD -> {
            val cardWidth = if (layout == LibrarySectionLayout.HERO_CARD) (itemWidthDp + 30f).dp else itemWidthDp.dp
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(tracks, key = { it.id }) { t ->
                    MySquareTrackCard(
                        track = t,
                        isCurrent = currentTrack?.id == t.id,
                        rawArtworkEnabled = rawArtworkEnabled,
                        onClick = { onTrackClick(t) },
                        modifier = Modifier.width(cardWidth)
                    )
                }
            }
        }
    }
}

@Composable
private fun MySquareTrackCard(
    track: Track,
    isCurrent: Boolean,
    rawArtworkEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    Column(
        modifier = modifier
            .materialYouLibraryCard(
                style = libCfg.cardStyle,
                cornerRadiusDp = libCfg.cardCornerRadiusDp,
                elevationDp = libCfg.cardElevationDp,
                customContainerArgb = libCfg.customCardContainerArgb
            )
            .let { m -> if (isCurrent) m.border(1.5.dp, scheme.primary, RoundedCornerShape(libCfg.cardCornerRadiusDp.dp)) else m }
            .clickable { onClick() }
            .padding(libCfg.cardPaddingDp.coerceIn(6f, 18f).dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MyArtworkFrame(
            track = track,
            surface = ArtworkSurface.TRACK_LIST,
            sizeDp = 112.dp,
            rawArtworkEnabled = rawArtworkEnabled,
            contentDescription = track.title,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        if (libCfg.showTrackTitle) {
            Text(
                text = track.title,
                style = my.libraryRoleStyle(LibraryTypographyRole.TRACK_TITLES, 13.5f),
                color = if (isCurrent) scheme.primary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (libCfg.showTrackArtist) {
            Text(
                text = track.artist,
                style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 11.5f),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (libCfg.showSampleRate || libCfg.showCodec) {
            Text(
                text = listOfNotNull(
                    track.format.takeIf { libCfg.showCodec },
                    track.sampleRateFormatted.takeIf { libCfg.showSampleRate }
                ).joinToString(" • "),
                style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 10f),
                color = scheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MyAlbumShelfCard(
    album: AlbumGroup,
    rawArtworkEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    Column(
        modifier = modifier
            .materialYouLibraryCard(
                style = libCfg.cardStyle,
                cornerRadiusDp = libCfg.cardCornerRadiusDp,
                elevationDp = libCfg.cardElevationDp,
                customContainerArgb = libCfg.customCardContainerArgb
            )
            .clickable { onClick() }
            .padding(if (libCfg.edgeToEdgeArtwork) 8.dp else libCfg.cardPaddingDp.coerceIn(6f, 18f).dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MyArtworkFrame(
            track = album.tracks.firstOrNull(),
            surface = ArtworkSurface.ALBUM_GRID,
            sizeDp = 124.dp,
            rawArtworkEnabled = rawArtworkEnabled,
            contentDescription = album.albumTitle,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        if (libCfg.showTrackAlbum) {
            Text(
                text = album.albumTitle,
                style = my.libraryRoleStyle(LibraryTypographyRole.ALBUM_TITLES, 13.5f),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (libCfg.showTrackArtist) {
            Text(
                text = album.artist,
                style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 11.5f),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "${album.tracks.size} tracks",
            style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 10.5f),
            color = scheme.primary
        )
    }
}

@Composable
private fun MyArtistPillCard(
    artist: ArtistGroupSummary,
    rawArtworkEnabled: Boolean,
    onClick: () -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    Row(
        modifier = Modifier
            .width(196.dp)
            .heightIn(min = 66.dp)
            .materialYouLibraryCard(
                style = libCfg.cardStyle,
                cornerRadiusDp = libCfg.cardCornerRadiusDp,
                elevationDp = libCfg.cardElevationDp,
                customContainerArgb = libCfg.customCardContainerArgb
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MyArtworkFrame(
            track = artist.representativeTrack,
            surface = ArtworkSurface.ARTIST_GRID,
            sizeDp = 46.dp,
            rawArtworkEnabled = rawArtworkEnabled,
            contentDescription = artist.name,
            overrideShape = CircleShape
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 13.5f),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${artist.albumCount} alb • ${artist.tracks.size} trk",
                style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 10.5f),
                color = scheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MyGenreDeckCard(
    genre: GenreGroup,
    rawArtworkEnabled: Boolean,
    onClick: () -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    Column(
        modifier = Modifier
            .width(156.dp)
            .materialYouLibraryCard(
                style = libCfg.cardStyle,
                cornerRadiusDp = libCfg.cardCornerRadiusDp,
                elevationDp = libCfg.cardElevationDp,
                customContainerArgb = libCfg.customCardContainerArgb
            )
            .clickable { onClick() }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
            Text(
                text = "${genre.tracks.size}",
                style = my.libraryRoleStyle(LibraryTypographyRole.BADGES_TAGS, 11f),
                color = scheme.primary
            )
        }
        Text(
            text = genre.name,
            style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 14.5f),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${genre.albumCount} albums" + if (genre.hiResCount > 0) " • ${genre.hiResCount} Hi-Res" else "",
            style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 10.5f),
            color = scheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun MyPlaylistRowTile(
    playlist: PlaylistWithCount,
    onClick: () -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .materialYouLibraryCard(
                style = libCfg.cardStyle,
                cornerRadiusDp = libCfg.cardCornerRadiusDp,
                elevationDp = libCfg.cardElevationDp,
                customContainerArgb = libCfg.customCardContainerArgb
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.PlaylistPlay, contentDescription = null, tint = scheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = my.libraryRoleStyle(LibraryTypographyRole.ALBUM_TITLES, 14f),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${playlist.trackCount} tracks",
                style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11f),
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MyFolderRowTile(
    folder: FolderGroup,
    onClick: () -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .materialYouLibraryCard(
                style = libCfg.cardStyle,
                cornerRadiusDp = libCfg.cardCornerRadiusDp,
                elevationDp = libCfg.cardElevationDp,
                customContainerArgb = libCfg.customCardContainerArgb
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Folder, contentDescription = null, tint = scheme.secondary)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.folderName,
                style = my.libraryRoleStyle(LibraryTypographyRole.ALBUM_TITLES, 14f),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${folder.trackCount} tracks",
                style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11f),
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MyInlineHintCard(message: String) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerLow)
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Text(
            text = message,
            style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 12.5f),
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MyEmptyHomeBanner(onScanClick: () -> Unit) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Default.Album, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(40.dp))
        Text(
            text = "Your Material You Library is Ready",
            style = my.libraryRoleStyle(LibraryTypographyRole.SCREEN_HEADER, 19f),
            color = scheme.onSurface
        )
        Text(
            text = "Scan your local folders to index FLAC, WAV, ALAC, AIFF, M4A, and MP3 audio.",
            style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 12.5f),
            color = scheme.onSurfaceVariant
        )
        Button(
            onClick = onScanClick,
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.minimumInteractiveComponentSize().testTag("my_empty_scan_button")
        ) {
            Text("Scan Local Music", style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 13f))
        }
    }
}
