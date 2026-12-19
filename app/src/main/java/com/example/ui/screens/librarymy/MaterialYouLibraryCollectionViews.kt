package com.example.ui.screens.librarymy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.PlaylistWithCount
import com.example.data.model.Track
import com.example.ui.components.AlphabetScrollerOverlay
import com.example.ui.components.TrackItem
import com.example.ui.components.resolveAlphabetJumpIndex
import com.example.ui.screens.AlbumGroup
import com.example.ui.screens.FolderGroup
import com.example.ui.theme.materialyou.ArtworkSurface
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.LibraryTypographyRole
import com.example.ui.theme.materialyou.MaterialYouSwitch
import com.example.ui.theme.materialyou.materialYouLibraryCard
import kotlinx.coroutines.launch

@Composable
fun MyTracksCollectionView(
    tracks: List<Track>,
    isGrid: Boolean,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean,
    listState: LazyListState,
    gridState: LazyGridState,
    bottomPaddingDp: Float,
    onTrackClick: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    val scope = rememberCoroutineScope()

    if (tracks.isEmpty()) {
        MyEmptyDestinationView("No tracks match the active filters.", modifier)
        return
    }

    if (isGrid) {
        val cols = libCfg.albumGridColumns.takeIf { it in 2..4 }
        LazyVerticalGrid(
            state = gridState,
            columns = if (cols != null) GridCells.Fixed(cols) else GridCells.Adaptive(154.dp),
            modifier = modifier
                .fillMaxSize()
                .testTag("my_tracks_grid"),
            contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
            horizontalArrangement = Arrangement.spacedBy(libCfg.itemSpacingDp.coerceIn(4f, 18f).dp),
            verticalArrangement = Arrangement.spacedBy(libCfg.itemSpacingDp.coerceIn(4f, 18f).dp)
        ) {
            items(tracks, key = { it.id }) { t ->
                Column(
                    modifier = Modifier
                        .materialYouLibraryCard(
                            style = libCfg.cardStyle,
                            cornerRadiusDp = libCfg.cardCornerRadiusDp,
                            elevationDp = libCfg.cardElevationDp,
                            customContainerArgb = libCfg.customCardContainerArgb
                        )
                        .clickable { onTrackClick(t) }
                        .padding(libCfg.cardPaddingDp.coerceIn(6f, 18f).dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MyArtworkFrame(
                        track = t,
                        surface = ArtworkSurface.TRACK_LIST,
                        sizeDp = 120.dp,
                        rawArtworkEnabled = rawArtworkEnabled,
                        contentDescription = t.title,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                    if (libCfg.showTrackTitle) {
                        Text(
                            text = t.title,
                            style = my.libraryRoleStyle(LibraryTypographyRole.TRACK_TITLES, 13.5f),
                            color = if (currentTrack?.id == t.id) scheme.primary else scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (libCfg.showTrackArtist) {
                        Text(
                            text = t.artist,
                            style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 11.5f),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    } else {
        val leadingChars = remember(tracks) {
            tracks.map { it.title.trim().firstOrNull()?.uppercaseChar() ?: '#' }
        }
        val availableLetters = remember(leadingChars) {
            leadingChars.map { if (it.isLetter()) it else '#' }.toSet()
        }
        Box(modifier = modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("my_tracks_list"),
                contentPadding = PaddingValues(top = 6.dp, bottom = bottomPaddingDp.dp)
            ) {
                items(tracks, key = { it.id }) { t ->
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
            if (libCfg.showAlphabetScroller && tracks.size > 12) {
                AlphabetScrollerOverlay(
                    listState = listState,
                    itemCount = tracks.size,
                    availableLetters = availableLetters,
                    onLetterSelected = { ch ->
                        val idx = resolveAlphabetJumpIndex(ch, leadingChars)
                        if (idx >= 0) {
                            scope.launch { listState.scrollToItem(idx) }
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    }
}

@Composable
fun MyAlbumsCollectionView(
    albums: List<AlbumGroup>,
    isGrid: Boolean,
    rawArtworkEnabled: Boolean,
    listState: LazyListState,
    gridState: LazyGridState,
    bottomPaddingDp: Float,
    onOpenAlbum: (AlbumGroup) -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    val overrideCols = my.config.artwork.albumGrid.gridColumnsOverride
        .takeIf { it in 2..4 } ?: libCfg.albumGridColumns.takeIf { it in 2..4 }

    if (albums.isEmpty()) {
        MyEmptyDestinationView("No albums found.", modifier)
        return
    }

    if (isGrid) {
        LazyVerticalGrid(
            state = gridState,
            columns = if (overrideCols != null) GridCells.Fixed(overrideCols) else GridCells.Adaptive(156.dp),
            modifier = modifier
                .fillMaxSize()
                .testTag("my_albums_grid"),
            contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
            horizontalArrangement = Arrangement.spacedBy(libCfg.itemSpacingDp.coerceIn(4f, 18f).dp),
            verticalArrangement = Arrangement.spacedBy(libCfg.itemSpacingDp.coerceIn(4f, 18f).dp)
        ) {
            items(albums, key = { it.albumKey }) { alb ->
                Column(
                    modifier = Modifier
                        .materialYouLibraryCard(
                            style = libCfg.cardStyle,
                            cornerRadiusDp = libCfg.cardCornerRadiusDp,
                            elevationDp = libCfg.cardElevationDp,
                            customContainerArgb = libCfg.customCardContainerArgb
                        )
                        .clickable { onOpenAlbum(alb) }
                        .padding(if (libCfg.edgeToEdgeArtwork) 8.dp else libCfg.cardPaddingDp.coerceIn(6f, 18f).dp)
                        .testTag("my_album_card_${alb.albumTitle.lowercase().take(16)}"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MyArtworkFrame(
                        track = alb.tracks.firstOrNull(),
                        surface = ArtworkSurface.ALBUM_GRID,
                        sizeDp = 132.dp,
                        rawArtworkEnabled = rawArtworkEnabled,
                        contentDescription = alb.albumTitle,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                    if (libCfg.showTrackAlbum) {
                        Text(
                            text = alb.albumTitle,
                            style = my.libraryRoleStyle(LibraryTypographyRole.ALBUM_TITLES, 14f),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (libCfg.showTrackArtist) {
                        Text(
                            text = alb.artist,
                            style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 12f),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = listOfNotNull(
                            alb.year?.takeIf { it.isNotBlank() },
                            "${alb.tracks.size} trk",
                            alb.totalDurationFormatted.takeIf { libCfg.showDuration }
                        ).joinToString(" • "),
                        style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 10.5f),
                        color = scheme.primary,
                        maxLines = 1
                    )
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = modifier
                .fillMaxSize()
                .testTag("my_albums_list"),
            contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
            verticalArrangement = Arrangement.spacedBy(libCfg.itemSpacingDp.coerceIn(4f, 16f).dp)
        ) {
            items(albums, key = { it.albumKey }) { alb ->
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
                        .clickable { onOpenAlbum(alb) }
                        .padding(libCfg.cardPaddingDp.coerceIn(6f, 18f).dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MyArtworkFrame(
                        track = alb.tracks.firstOrNull(),
                        surface = ArtworkSurface.ALBUM_GRID,
                        sizeDp = 64.dp,
                        rawArtworkEnabled = rawArtworkEnabled,
                        contentDescription = alb.albumTitle
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = alb.albumTitle,
                            style = my.libraryRoleStyle(LibraryTypographyRole.ALBUM_TITLES, 15f),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = alb.artist,
                            style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 12.5f),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            text = "${alb.tracks.size} tracks • ${alb.totalDurationFormatted}",
                            style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11f),
                            color = scheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MyArtistsCollectionView(
    artists: List<ArtistGroupSummary>,
    isGrid: Boolean,
    rawArtworkEnabled: Boolean,
    listState: LazyListState,
    gridState: LazyGridState,
    bottomPaddingDp: Float,
    onOpenArtist: (ArtistGroupSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    val overrideCols = my.config.artwork.artistGrid.gridColumnsOverride
        .takeIf { it in 2..4 } ?: libCfg.artistGridColumns.takeIf { it in 2..4 }

    if (artists.isEmpty()) {
        MyEmptyDestinationView("No artists indexed.", modifier)
        return
    }

    if (isGrid) {
        LazyVerticalGrid(
            state = gridState,
            columns = if (overrideCols != null) GridCells.Fixed(overrideCols) else GridCells.Adaptive(148.dp),
            modifier = modifier.fillMaxSize().testTag("my_artists_grid"),
            contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
            horizontalArrangement = Arrangement.spacedBy(libCfg.itemSpacingDp.coerceIn(4f, 18f).dp),
            verticalArrangement = Arrangement.spacedBy(libCfg.itemSpacingDp.coerceIn(4f, 18f).dp)
        ) {
            items(artists, key = { it.name }) { artist ->
                Column(
                    modifier = Modifier
                        .materialYouLibraryCard(
                            style = libCfg.cardStyle,
                            cornerRadiusDp = libCfg.cardCornerRadiusDp,
                            elevationDp = libCfg.cardElevationDp,
                            customContainerArgb = libCfg.customCardContainerArgb
                        )
                        .clickable { onOpenArtist(artist) }
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MyArtworkFrame(
                        track = artist.representativeTrack,
                        surface = ArtworkSurface.ARTIST_GRID,
                        sizeDp = 88.dp,
                        rawArtworkEnabled = rawArtworkEnabled,
                        contentDescription = artist.name
                    )
                    Text(
                        text = artist.name,
                        style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 14f),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${artist.albumCount} alb • ${artist.tracks.size} trk",
                        style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11f),
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = modifier.fillMaxSize().testTag("my_artists_list"),
            contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
            verticalArrangement = Arrangement.spacedBy(libCfg.itemSpacingDp.coerceIn(4f, 14f).dp)
        ) {
            items(artists, key = { it.name }) { artist ->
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
                        .clickable { onOpenArtist(artist) }
                        .padding(libCfg.cardPaddingDp.coerceIn(6f, 18f).dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MyArtworkFrame(
                        track = artist.representativeTrack,
                        surface = ArtworkSurface.ARTIST_GRID,
                        sizeDp = 54.dp,
                        rawArtworkEnabled = rawArtworkEnabled,
                        contentDescription = artist.name
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = artist.name,
                            style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 15f),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${artist.albumCount} albums • ${artist.tracks.size} tracks • ${artist.totalDurationFormatted}",
                            style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11.5f),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MyPlaylistsCollectionView(
    playlists: List<PlaylistWithCount>,
    bottomPaddingDp: Float,
    onCreatePlaylistClick: () -> Unit,
    onOpenPlaylist: (PlaylistWithCount) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    smartPlaylistRules: List<com.example.data.model.SmartPlaylistRule> = emptyList(),
    allTracks: List<Track> = emptyList(),
    onPlaySmartPlaylist: (com.example.data.model.SmartPlaylistRule, List<Track>) -> Unit = { _, _ -> },
    onCreateSmartPlaylist: (com.example.data.model.SmartPlaylistRule) -> Unit = {},
    onDeleteSmartPlaylist: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("my_playlists_list"),
        contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (smartPlaylistRules.isNotEmpty()) {
            item(key = "smart_playlists_carousel") {
                com.example.ui.components.SmartPlaylistsCarousel(
                    rules = smartPlaylistRules,
                    allTracks = allTracks,
                    onPlaySmartPlaylist = onPlaySmartPlaylist,
                    onCreateSmartPlaylist = onCreateSmartPlaylist,
                    onDeleteSmartPlaylist = onDeleteSmartPlaylist
                )
            }
        }
        item(key = "create_playlist_action") {
            Button(
                onClick = onCreatePlaylistClick,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("my_create_playlist_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("New Playlist", style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 13.5f))
            }
        }
        if (playlists.isEmpty()) {
            item(key = "empty_playlists") {
                MyEmptyDestinationView("No playlists created yet.")
            }
        } else {
            items(playlists, key = { it.id }) { pl ->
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
                        .clickable { onOpenPlaylist(pl) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.PlaylistPlay, contentDescription = null, tint = scheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pl.name,
                            style = my.libraryRoleStyle(LibraryTypographyRole.ALBUM_TITLES, 15f),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${pl.trackCount} tracks",
                            style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11.5f),
                            color = scheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onDeletePlaylist(pl.id) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete playlist ${pl.name}",
                            tint = scheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MyGenresCollectionView(
    genres: List<GenreGroup>,
    selectedGenreName: String?,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean,
    bottomPaddingDp: Float,
    onSelectGenre: (String?) -> Unit,
    onPlayTrackList: (List<Track>, Int) -> Unit,
    onTrackClick: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    val activeGenre = genres.firstOrNull { it.name.equals(selectedGenreName, ignoreCase = true) }

    if (genres.isEmpty()) {
        MyEmptyDestinationView("No genre tags present in indexed tracks.", modifier)
        return
    }

    if (activeGenre != null) {
        Column(modifier = modifier.fillMaxSize().testTag("my_genre_detail_${activeGenre.name.lowercase()}")) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { onSelectGenre(null) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Genres")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeGenre.name,
                        style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 18f),
                        color = scheme.onSurface
                    )
                    Text(
                        text = "${activeGenre.tracks.size} tracks • ${activeGenre.albumCount} albums",
                        style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11.5f),
                        color = scheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { onPlayTrackList(activeGenre.tracks, 0) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Play Genre", tint = scheme.primary)
                }
                IconButton(
                    onClick = { onPlayTrackList(activeGenre.tracks.shuffled(), 0) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Shuffle, contentDescription = "Shuffle Genre", tint = scheme.secondary)
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomPaddingDp.dp)
            ) {
                items(activeGenre.tracks, key = { it.id }) { t ->
                    TrackItem(
                        track = t,
                        isCurrentTrack = currentTrack?.id == t.id,
                        isPlaying = isPlaying,
                        rawArtworkEnabled = rawArtworkEnabled,
                        onClick = {
                            val idx = activeGenre.tracks.indexOfFirst { it.id == t.id }.coerceAtLeast(0)
                            onPlayTrackList(activeGenre.tracks, idx)
                        },
                        onPlayNext = { onPlayNext(t) },
                        onAddToQueue = { onAddToQueue(t) }
                    )
                }
            }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        modifier = modifier.fillMaxSize().testTag("my_genres_grid"),
        contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(genres, key = { it.name }) { genre ->
            Column(
                modifier = Modifier
                    .materialYouLibraryCard(
                        style = libCfg.cardStyle,
                        cornerRadiusDp = libCfg.cardCornerRadiusDp,
                        elevationDp = libCfg.cardElevationDp,
                        customContainerArgb = libCfg.customCardContainerArgb
                    )
                    .clickable { onSelectGenre(genre.name) }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MyArtworkFrame(
                        track = genre.artworkTrack,
                        surface = ArtworkSurface.ALBUM_GRID,
                        sizeDp = 52.dp,
                        rawArtworkEnabled = rawArtworkEnabled,
                        contentDescription = genre.name
                    )
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = scheme.primary)
                }
                Text(
                    text = genre.name,
                    style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 15f),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${genre.tracks.size} tracks • ${genre.albumCount} albums",
                    style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 11f),
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun MyFoldersCollectionView(
    folders: List<FolderGroup>,
    bottomPaddingDp: Float,
    onOpenFolder: (FolderGroup) -> Unit,
    onToggleFolderVisibility: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library

    if (folders.isEmpty()) {
        MyEmptyDestinationView("No folders indexed.", modifier)
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("my_folders_list"),
        contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(folders, key = { it.folderPath }) { folder ->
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
                    .clickable { onOpenFolder(folder) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (folder.isHidden) Icons.Default.VisibilityOff else Icons.Default.Folder,
                    contentDescription = null,
                    tint = if (folder.isHidden) scheme.onSurfaceVariant else scheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = folder.folderName.ifBlank { folder.folderPath },
                        style = my.libraryRoleStyle(LibraryTypographyRole.ALBUM_TITLES, 14.5f),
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
                MaterialYouSwitch(
                    checked = !folder.isHidden,
                    onCheckedChange = { onToggleFolderVisibility(folder.folderPath) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MySearchDestinationView(
    query: String,
    tracks: List<Track>,
    albums: List<AlbumGroup>,
    artists: List<ArtistGroupSummary>,
    genres: List<GenreGroup>,
    recentQueries: List<String>,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean,
    bottomPaddingDp: Float,
    onQueryChange: (String) -> Unit,
    onRecordQuery: (String) -> Unit,
    onClearHistory: () -> Unit,
    onTrackClick: (Track) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenArtist: (ArtistGroupSummary) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library
    val q = query.trim().lowercase()

    val matchingTracks = remember(tracks, q) {
        if (q.isEmpty()) emptyList() else tracks.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q) ||
                (it.genre?.lowercase()?.contains(q) == true)
        }
    }
    val matchingAlbums = remember(albums, q) {
        if (q.isEmpty()) emptyList() else albums.filter {
            it.albumTitle.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }
    }
    val matchingArtists = remember(artists, q) {
        if (q.isEmpty()) emptyList() else artists.filter { it.name.lowercase().contains(q) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("my_search_destination"),
        contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, bottomPaddingDp.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "my_search_input_box") {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Search tracks, albums, artists, or genres") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(my.config.components.searchCornerRadiusDp.coerceIn(8f, 32f).dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onRecordQuery(query) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = scheme.surfaceContainerHigh,
                    unfocusedContainerColor = scheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth().testTag("my_search_input_field")
            )
        }

        if (q.isEmpty()) {
            if (libCfg.showRecentSearches && recentQueries.isNotEmpty()) {
                item(key = "my_recent_searches") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent Searches",
                                style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 15.5f),
                                color = scheme.onSurface
                            )
                            TextButton(onClick = onClearHistory) {
                                Text("Clear", style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 12f))
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recentQueries.forEach { term ->
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 38.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(scheme.secondaryContainer)
                                        .clickable { onQueryChange(term) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                        .testTag("my_recent_search_${term.lowercase()}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Text(
                                        text = term,
                                        style = my.libraryRoleStyle(LibraryTypographyRole.BADGES_TAGS, 12f),
                                        color = scheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                item(key = "my_search_hint") {
                    Text(
                        text = "Type a title, artist, album, or genre to filter your local music index.",
                        style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 13f),
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        } else {
            if (matchingAlbums.isNotEmpty()) {
                item(key = "my_search_albums_hdr") {
                    Text(
                        text = "Albums (${matchingAlbums.size})",
                        style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 15f),
                        color = scheme.onSurface
                    )
                }
                items(matchingAlbums.take(6), key = { "salb_${it.albumKey}" }) { alb ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .materialYouLibraryCard(
                                libCfg.cardStyle, libCfg.cardCornerRadiusDp, libCfg.cardElevationDp, libCfg.customCardContainerArgb
                            )
                            .clickable {
                                onRecordQuery(query)
                                onOpenAlbum(alb)
                            }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MyArtworkFrame(alb.tracks.firstOrNull(), ArtworkSurface.ALBUM_GRID, 48.dp, rawArtworkEnabled, alb.albumTitle)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(alb.albumTitle, style = my.libraryRoleStyle(LibraryTypographyRole.ALBUM_TITLES, 14f), maxLines = 1)
                            Text(alb.artist, style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 12f), color = scheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
            if (matchingArtists.isNotEmpty()) {
                item(key = "my_search_artists_hdr") {
                    Text(
                        text = "Artists (${matchingArtists.size})",
                        style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 15f),
                        color = scheme.onSurface
                    )
                }
                items(matchingArtists.take(5), key = { "sart_${it.name}" }) { art ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .materialYouLibraryCard(
                                libCfg.cardStyle, libCfg.cardCornerRadiusDp, libCfg.cardElevationDp, libCfg.customCardContainerArgb
                            )
                            .clickable {
                                onRecordQuery(query)
                                onOpenArtist(art)
                            }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MyArtworkFrame(art.representativeTrack, ArtworkSurface.ARTIST_GRID, 44.dp, rawArtworkEnabled, art.name, overrideShape = CircleShape)
                        Text(art.name, style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 14.5f), maxLines = 1)
                    }
                }
            }
            if (matchingTracks.isNotEmpty()) {
                item(key = "my_search_tracks_hdr") {
                    Text(
                        text = "Tracks (${matchingTracks.size})",
                        style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 15f),
                        color = scheme.onSurface
                    )
                }
                items(matchingTracks, key = { "strk_${it.id}" }) { t ->
                    TrackItem(
                        track = t,
                        isCurrentTrack = currentTrack?.id == t.id,
                        isPlaying = isPlaying,
                        rawArtworkEnabled = rawArtworkEnabled,
                        onClick = {
                            onRecordQuery(query)
                            onTrackClick(t)
                        },
                        onPlayNext = { onPlayNext(t) },
                        onAddToQueue = { onAddToQueue(t) }
                    )
                }
            } else if (matchingAlbums.isEmpty() && matchingArtists.isEmpty()) {
                item(key = "my_search_no_hits") {
                    MyEmptyDestinationView("No matches for \"$query\".")
                }
            }
        }
    }
}

@Composable
private fun MyEmptyDestinationView(message: String, modifier: Modifier = Modifier) {
    val my = CinencciMaterialYou
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 13.5f),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
