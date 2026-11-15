package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.PlaylistWithCount
import com.example.data.model.Track
import com.example.ui.components.AlphabetScroller
import com.example.ui.components.PlayAsPositionDialog
import com.example.ui.components.TrackItem
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextDisabled
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.io.File

enum class LibraryCategory(val title: String, val icon: ImageVector) {
    TRACKS("Tracks", Icons.Default.MusicNote),
    ALBUMS("Albums", Icons.Default.Album),
    ARTISTS("Artists", Icons.Default.Person),
    PLAYLISTS("Playlists", Icons.Default.PlaylistPlay),
    FOLDERS("Folders", Icons.Default.Folder)
}

data class AlbumGroup(
    val albumKey: String,
    val albumTitle: String,
    val artist: String,
    val albumArtist: String?,
    val year: String?,
    val tracks: List<Track>,
    val artworkDrawable: String?,
    val artworkUri: String?
) {
    val totalDurationFormatted: String
        get() {
            val totalSec = tracks.sumOf { it.durationMs } / 1000
            val mins = totalSec / 60
            return "%d min".format(mins)
        }
}

data class FolderGroup(
    val folderPath: String,
    val folderName: String,
    val trackCount: Int,
    val isHidden: Boolean
)

sealed class LibraryDetailScreen {
    data class AlbumDetail(val album: AlbumGroup) : LibraryDetailScreen()
    data class ArtistDetail(val artistName: String, val tracks: List<Track>) : LibraryDetailScreen()
    data class FolderDetail(val folderPath: String, val folderName: String, val tracks: List<Track>) : LibraryDetailScreen()
    data class PlaylistDetail(val playlist: PlaylistWithCount) : LibraryDetailScreen()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    tracks: List<Track>,
    playlists: List<PlaylistWithCount>,
    currentTrack: Track?,
    isPlaying: Boolean,
    searchQuery: String,
    discoveredFormats: Map<String, Int> = emptyMap(),
    enabledFormats: Set<String> = emptySet(),
    hiddenFolderPaths: Set<String> = emptySet(),
    onToggleFormatFilter: (String) -> Unit = {},
    onToggleFolderVisibility: (String) -> Unit = {},
    onSearchChange: (String) -> Unit,
    onTrackClick: (Track) -> Unit,
    onPlayNext: (Track) -> Unit = {},
    onAddToQueue: (Track) -> Unit = {},
    onPlayNextList: (List<Track>) -> Unit = {},
    onAddToQueueList: (List<Track>) -> Unit = {},
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onAddTrackToPlaylist: (Long, Long) -> Unit = { _, _ -> },
    onRemoveTrackFromPlaylist: (Long, Long) -> Unit = { _, _ -> },
    onReorderPlaylist: (Long, List<Long>) -> Unit = { _, _ -> },
    getTracksForPlaylist: (Long) -> Flow<List<Track>> = { kotlinx.coroutines.flow.emptyFlow() },
    onPlayTrackList: (List<Track>, Int) -> Unit,
    onScanClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf(LibraryCategory.TRACKS) }
    var activeDetailScreen by remember { mutableStateOf<LibraryDetailScreen?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showFormatFilterSheet by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    val trackListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val alphabet = remember {
        listOf('#') + ('A'..'Z').toList()
    }

    // Android back handling when inside a detail screen
    BackHandler(enabled = activeDetailScreen != null) {
        activeDetailScreen = null
    }

    // Smart Album Grouping:
    // Tracks of the same album are contained in one album.
    // Handles compilations (e.g. '80s 100 Hits' by various artists as one album).
    // Differentiates albums with identical titles by different bands (Journey's 'Greatest Hits' vs MLTR's 'Greatest Hits').
    // Within each album, tracks are ALWAYS sorted by Disc Number and Track Number.
    val smartAlbums = remember(tracks) {
        tracks.groupBy { track ->
            val cleanAlbum = track.album.trim()
            val cleanAlbumArtist = track.albumArtist?.trim() ?: ""
            val cleanArtist = track.artist.trim()

            if (cleanAlbumArtist.isNotEmpty()) {
                "${cleanAlbum.lowercase()}:::album_artist:::${cleanAlbumArtist.lowercase()}"
            } else {
                val isCompilation = cleanAlbum.contains("100 hits", ignoreCase = true) ||
                        cleanArtist.contains("various", ignoreCase = true) ||
                        cleanArtist.equals("v.a.", ignoreCase = true) ||
                        cleanArtist.equals("soundtrack", ignoreCase = true)
                if (isCompilation) {
                    "${cleanAlbum.lowercase()}:::compilation:::various_artists"
                } else {
                    val folder = if (track.filePath.contains("/")) track.filePath.substringBeforeLast('/') else ""
                    if (folder.isNotEmpty()) {
                        "${cleanAlbum.lowercase()}:::folder:::${folder.lowercase()}"
                    } else {
                        val primaryArtist = cleanArtist.split(Regex("""(?i)\s+(feat\.?|ft\.?|with|&)\s+|,\s*""")).first().trim()
                        "${cleanAlbum.lowercase()}:::primary:::${primaryArtist.lowercase()}"
                    }
                }
            }
        }.map { (key, groupTracks) ->
            val first = groupTracks.first()
            val cleanAlbum = first.album.trim()
            val isCompilation = cleanAlbum.contains("100 hits", ignoreCase = true) ||
                    first.artist.contains("various", ignoreCase = true)

            val displayArtist = when {
                !first.albumArtist.isNullOrBlank() -> first.albumArtist
                isCompilation -> "Various Artists"
                else -> first.artist
            }

            AlbumGroup(
                albumKey = key,
                albumTitle = first.album,
                artist = displayArtist,
                albumArtist = first.albumArtist,
                year = groupTracks.mapNotNull { it.year }.firstOrNull(),
                tracks = groupTracks.sortedWith(
                    compareBy<Track> { it.discNumber }
                        .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                        .thenBy { it.title.lowercase() }
                ),
                artworkDrawable = first.artworkDrawable,
                artworkUri = groupTracks.mapNotNull { it.artworkUri }.firstOrNull()
            )
        }.sortedBy { it.albumTitle.lowercase() }
    }

    // Grouping tracks by folder
    val folders = remember(tracks, hiddenFolderPaths) {
        val map = mutableMapOf<String, Int>()
        tracks.forEach { t ->
            val path = t.filePath.substringBeforeLast('/', missingDelimiterValue = "Internal Storage/Music")
            map[path] = (map[path] ?: 0) + 1
        }
        hiddenFolderPaths.forEach { hidden ->
            if (!map.containsKey(hidden)) {
                map[hidden] = 0
            }
        }
        map.map { (path, count) ->
            FolderGroup(
                folderPath = path,
                folderName = path.substringAfterLast('/'),
                trackCount = count,
                isHidden = hiddenFolderPaths.contains(path)
            )
        }.sortedBy { it.folderName.lowercase() }
    }

    // Dialog for creating playlist
    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = {
                showCreatePlaylistDialog = false
                newPlaylistName = ""
            },
            title = {
                Text(
                    text = "Create New Playlist",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("e.g. Reference Masters", color = TextTertiary, fontFamily = PlusJakartaSans) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NoirElevatedSurface,
                        unfocusedContainerColor = NoirElevatedSurface,
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("new_playlist_name_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newPlaylistName.trim()
                        if (trimmed.isNotEmpty()) {
                            onCreatePlaylist(trimmed)
                            showCreatePlaylistDialog = false
                            newPlaylistName = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("confirm_create_playlist_button")
                ) {
                    Text(
                        text = "Create",
                        color = NoirPitchBlack,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showCreatePlaylistDialog = false
                    newPlaylistName = ""
                }) {
                    Text("Cancel", color = TextSecondary, fontFamily = PlusJakartaSans)
                }
            },
            containerColor = NoirElevatedSurface,
            shape = RoundedCornerShape(24.dp)
        )
    }

    // Format-Detection Settings Modal Sheet (28dp top corners)
    if (showFormatFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFormatFilterSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = NoirElevatedSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 8.dp,
            modifier = Modifier.testTag("format_filter_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "AUDIO FORMAT FILTERS",
                            color = ElectricCyan,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Discovered audio containers & track visibility",
                            color = TextSecondary,
                            fontSize = 11.5.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    IconButton(
                        onClick = { showFormatFilterSheet = false },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                HorizontalDivider(
                    color = GlassBorder,
                    modifier = Modifier.padding(vertical = 12.dp)
                )

                if (discoveredFormats.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No audio formats discovered in library yet.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(discoveredFormats.keys.toList().sorted()) { format ->
                            val count = discoveredFormats[format] ?: 0
                            val isVisible = enabledFormats.isEmpty() || enabledFormats.contains(format)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(NoirSecondarySurface)
                                    .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        contentDescription = null,
                                        tint = if (isVisible) ElectricCyan else TextDisabled,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column {
                                        Text(
                                            text = format,
                                            color = if (isVisible) TextPrimary else TextDisabled,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans
                                        )
                                        Text(
                                            text = "$count track${if (count != 1) "s" else ""}",
                                            color = TextTertiary,
                                            fontSize = 11.sp,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }

                                Switch(
                                    checked = isVisible,
                                    onCheckedChange = { onToggleFormatFilter(format) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = ElectricCyan,
                                        checkedTrackColor = ElectricCyan.copy(alpha = 0.35f),
                                        uncheckedThumbColor = TextTertiary,
                                        uncheckedTrackColor = NoirInteractiveSurface
                                    )
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(30.dp))
            }
        }
    }

    // If viewing a category detail screen (Album, Artist, Folder, Playlist)
    when (val detail = activeDetailScreen) {
        is LibraryDetailScreen.AlbumDetail -> {
            AlbumDetailScreen(
                album = detail.album,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                onBack = { activeDetailScreen = null },
                onTrackClick = { clicked ->
                    val idx = detail.album.tracks.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                    onPlayTrackList(detail.album.tracks, idx)
                },
                onPlayAll = { onPlayTrackList(detail.album.tracks, 0) },
                onShufflePlay = {
                    val shuffled = detail.album.tracks.shuffled()
                    onPlayTrackList(shuffled, 0)
                },
                onPlayNext = { onPlayNext(it) },
                onAddToQueue = { onAddToQueue(it) },
                onPlayNextList = { onPlayNextList(detail.album.tracks) },
                onAddToQueueList = { onAddToQueueList(detail.album.tracks) }
            )
            return
        }

        is LibraryDetailScreen.ArtistDetail -> {
            ArtistDetailScreen(
                artistName = detail.artistName,
                tracks = detail.tracks,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                onBack = { activeDetailScreen = null },
                onTrackClick = { clicked ->
                    val idx = detail.tracks.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                    onPlayTrackList(detail.tracks, idx)
                },
                onPlayAll = { onPlayTrackList(detail.tracks, 0) },
                onShufflePlay = {
                    val shuffled = detail.tracks.shuffled()
                    onPlayTrackList(shuffled, 0)
                },
                onPlayNext = { onPlayNext(it) },
                onAddToQueue = { onAddToQueue(it) },
                onPlayNextList = { onPlayNextList(detail.tracks) },
                onAddToQueueList = { onAddToQueueList(detail.tracks) }
            )
            return
        }

        is LibraryDetailScreen.FolderDetail -> {
            FolderDetailScreen(
                folderPath = detail.folderPath,
                folderName = detail.folderName,
                tracks = detail.tracks,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                onBack = { activeDetailScreen = null },
                onTrackClick = { clicked ->
                    val idx = detail.tracks.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                    onPlayTrackList(detail.tracks, idx)
                },
                onPlayAll = { onPlayTrackList(detail.tracks, 0) },
                onShufflePlay = {
                    val shuffled = detail.tracks.shuffled()
                    onPlayTrackList(shuffled, 0)
                },
                onPlayNext = { onPlayNext(it) },
                onAddToQueue = { onAddToQueue(it) },
                onPlayNextList = { onPlayNextList(detail.tracks) },
                onAddToQueueList = { onAddToQueueList(detail.tracks) }
            )
            return
        }

        is LibraryDetailScreen.PlaylistDetail -> {
            PlaylistDetailScreen(
                playlist = detail.playlist,
                allLibraryTracks = tracks,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                getTracksFlow = getTracksForPlaylist,
                onBack = { activeDetailScreen = null },
                onTrackClick = { clicked, list ->
                    val idx = list.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                    onPlayTrackList(list, idx)
                },
                onPlayAll = { list -> onPlayTrackList(list, 0) },
                onShufflePlay = { list -> onPlayTrackList(list.shuffled(), 0) },
                onPlayNext = { onPlayNext(it) },
                onAddToQueue = { onAddToQueue(it) },
                onPlayNextList = { onPlayNextList(it) },
                onAddToQueueList = { onAddToQueueList(it) },
                onAddTrack = { trackId -> onAddTrackToPlaylist(detail.playlist.id, trackId) },
                onRemoveTrack = { trackId -> onRemoveTrackFromPlaylist(detail.playlist.id, trackId) },
                onReorder = { list -> onReorderPlaylist(detail.playlist.id, list) }
            )
            return
        }

        null -> {
            // Render main library category tabs view
        }
    }

    // MAIN LIBRARY CATEGORIES VIEW
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        // Search & Filter Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = {
                    Text(
                        text = "Search tracks, albums, artists...",
                        color = TextTertiary,
                        fontSize = 13.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.testTag("clear_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = NoirElevatedSurface,
                    unfocusedContainerColor = NoirElevatedSurface,
                    focusedBorderColor = ElectricCyan,
                    unfocusedBorderColor = GlassBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("library_search_field")
            )

            // Format Filter Button
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (enabledFormats.isNotEmpty()) ElectricCyan.copy(alpha = 0.18f) else NoirElevatedSurface
                    )
                    .border(
                        1.dp,
                        if (enabledFormats.isNotEmpty()) ElectricCyan else GlassBorder,
                        RoundedCornerShape(18.dp)
                    )
                    .clickable { showFormatFilterSheet = true }
                    .testTag("format_filter_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.FilterList,
                    contentDescription = "Audio Format Filters",
                    tint = if (enabledFormats.isNotEmpty()) ElectricCyan else TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Library Category Tabs Row (12dp corners)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LibraryCategory.values().forEach { category ->
                val isSelected = selectedCategory == category
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) ElectricCyan else NoirElevatedSurface)
                        .border(1.dp, if (isSelected) ElectricCyan else GlassBorder, RoundedCornerShape(12.dp))
                        .clickable { selectedCategory = category }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = category.title,
                        color = if (isSelected) NoirPitchBlack else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }

        // Category Content
        when (selectedCategory) {
            LibraryCategory.TRACKS -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (tracks.isEmpty()) {
                        EmptyCategoryView(text = "No audio tracks discovered yet.\nTap 'Scan' in the header to search for high-res FLAC, WAV, AAC/M4A, OGG, Opus, and MP3 files.")
                    } else {
                        Row(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = trackListState,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tracks_lazy_column"),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                                contentPadding = PaddingValues(bottom = 100.dp, end = 6.dp)
                            ) {
                                items(
                                    items = tracks,
                                    key = { it.id }
                                ) { track ->
                                    TrackItem(
                                        track = track,
                                        isCurrentTrack = currentTrack?.id == track.id,
                                        isPlaying = isPlaying && currentTrack?.id == track.id,
                                        onClick = { onTrackClick(track) },
                                        onPlayNext = { onPlayNext(track) },
                                        onAddToQueue = { onAddToQueue(track) }
                                    )
                                }
                            }

                            // Alphabet scroller
                            AlphabetScroller(
                                letters = alphabet,
                                onLetterSelected = { char ->
                                    val targetIndex = if (char == '#') {
                                        tracks.indexOfFirst { !it.title.first().isLetter() }
                                    } else {
                                        tracks.indexOfFirst { it.title.startsWith(char, ignoreCase = true) }
                                    }
                                    if (targetIndex >= 0) {
                                        coroutineScope.launch {
                                            trackListState.scrollToItem(targetIndex)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            LibraryCategory.ALBUMS -> {
                if (smartAlbums.isEmpty()) {
                    EmptyCategoryView(text = "No albums discovered yet.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 100.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(smartAlbums, key = { it.albumKey }) { album ->
                            AlbumGridCard(
                                albumTitle = album.albumTitle,
                                artist = album.artist,
                                trackCount = album.tracks.size,
                                artworkDrawable = album.artworkDrawable,
                                artworkUri = album.artworkUri,
                                fallbackTrack = album.tracks.firstOrNull(),
                                onClick = {
                                    activeDetailScreen = LibraryDetailScreen.AlbumDetail(album)
                                }
                            )
                        }
                    }
                }
            }

            LibraryCategory.ARTISTS -> {
                val artists = remember(tracks) {
                    tracks.groupBy { it.artist }
                }
                if (artists.isEmpty()) {
                    EmptyCategoryView(text = "No artists discovered yet.")
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 100.dp)
                    ) {
                        items(artists.keys.toList().sorted()) { artistName ->
                            val artistTracks = artists[artistName] ?: emptyList()
                            ArtistRowCard(
                                artistName = artistName,
                                trackCount = artistTracks.size,
                                onClick = {
                                    activeDetailScreen = LibraryDetailScreen.ArtistDetail(artistName, artistTracks)
                                }
                            )
                        }
                    }
                }
            }

            LibraryCategory.PLAYLISTS -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Create Playlist Button Card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(NoirElevatedSurface)
                            .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                            .clickable { showCreatePlaylistDialog = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("create_playlist_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(ElectricCyan),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Add Playlist",
                                tint = NoirPitchBlack,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column {
                            Text(
                                text = "Create New Playlist",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "Organize custom audiophile collections",
                                color = TextSecondary,
                                fontSize = 11.5.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    if (playlists.isEmpty()) {
                        EmptyCategoryView(text = "No playlists created yet.\nTap 'Create New Playlist' above to start a collection.")
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 100.dp)
                        ) {
                            items(playlists, key = { it.id }) { pl ->
                                PlaylistRowCard(
                                    title = pl.name,
                                    songCountDesc = if (pl.trackCount == 1) "1 track" else "${pl.trackCount} tracks",
                                    isCustom = true,
                                    onDelete = { onDeletePlaylist(pl.id) },
                                    onClick = {
                                        activeDetailScreen = LibraryDetailScreen.PlaylistDetail(pl)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            LibraryCategory.FOLDERS -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Folder Scanner Trigger Card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(NoirElevatedSurface)
                            .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .clickable { onScanClick() }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "Select Folders to Scan",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                                Text(
                                    text = "Select specific music directories for faster, scoped scanning",
                                    color = TextTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(ElectricCyan.copy(alpha = 0.15f))
                                .border(0.5.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "CONFIGURE",
                                color = ElectricCyan,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    if (folders.isEmpty()) {
                        EmptyCategoryView(text = "No storage folders discovered")
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 100.dp)
                        ) {
                        items(folders, key = { it.folderPath }) { folder ->
                            FolderRowCard(
                                folderGroup = folder,
                                onToggleVisibility = { onToggleFolderVisibility(folder.folderPath) },
                                onClick = {
                                    val folderTracks = tracks.filter {
                                        it.filePath.startsWith(folder.folderPath)
                                    }
                                    activeDetailScreen = LibraryDetailScreen.FolderDetail(
                                        folderPath = folder.folderPath,
                                        folderName = folder.folderName,
                                        tracks = folderTracks
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
}

/* =========================================================================================
   CATEGORY DETAIL SCREENS (ALBUM, ARTIST, FOLDER, PLAYLIST)
   ========================================================================================= */

@Composable
fun AlbumDetailScreen(
    album: AlbumGroup,
    currentTrack: Track?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onTrackClick: (Track) -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlayNextList: () -> Unit,
    onAddToQueueList: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        // Top Back Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = "ALBUM OVERVIEW",
                color = ElectricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
        }

        // Album Header Overview Card (Artwork + Details)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Album Art 20dp corners
            Box(
                modifier = Modifier
                    .size(90.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(NoirPitchBlack)
                    .border(0.5.dp, GlassBorder, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                com.example.data.art.AurisArtworkImage(
                    artworkUri = album.artworkUri,
                    artworkDrawable = album.artworkDrawable,
                    track = album.tracks.firstOrNull(),
                    targetSizePx = 320,
                    contentDescription = album.albumTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(90.dp),
                    placeholder = {
                        Icon(imageVector = Icons.Default.Album, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(40.dp))
                    }
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = album.albumTitle,
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = album.artist,
                    color = ElectricCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${album.tracks.size} tracks • ${album.totalDurationFormatted}${if (album.year != null) " • ${album.year}" else ""}",
                    color = TextTertiary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Action Buttons: Play All, Shuffle Play, Play Next, Add to Queue
        CategoryActionButtons(
            onPlayAll = onPlayAll,
            onShufflePlay = onShufflePlay,
            onPlayNext = onPlayNextList,
            onAddToQueue = onAddToQueueList
        )

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = GlassBorder)

        // Album Tracks list (sorted by disc and track number)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 100.dp, top = 6.dp)
        ) {
            items(album.tracks, key = { it.id }) { track ->
                TrackItem(
                    track = track,
                    isCurrentTrack = currentTrack?.id == track.id,
                    isPlaying = isPlaying && currentTrack?.id == track.id,
                    onClick = { onTrackClick(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) }
                )
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    artistName: String,
    tracks: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onTrackClick: (Track) -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlayNextList: () -> Unit,
    onAddToQueueList: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalSec = tracks.sumOf { it.durationMs } / 1000
    val durationText = "%d min".format(totalSec / 60)
    val albumCount = tracks.map { it.album }.distinct().size

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = "ARTIST OVERVIEW",
                color = ElectricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(ElectricCyan.copy(alpha = 0.15f))
                        .border(1.dp, ElectricCyan, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(imageVector = Icons.Default.Person, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(28.dp))
                }

                Column {
                    Text(text = artistName, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    Text(text = "$albumCount albums • ${tracks.size} tracks • $durationText", color = TextSecondary, fontSize = 12.sp, fontFamily = PlusJakartaSans)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        CategoryActionButtons(
            onPlayAll = onPlayAll,
            onShufflePlay = onShufflePlay,
            onPlayNext = onPlayNextList,
            onAddToQueue = onAddToQueueList
        )

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = GlassBorder)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 100.dp, top = 6.dp)
        ) {
            items(tracks, key = { it.id }) { track ->
                TrackItem(
                    track = track,
                    isCurrentTrack = currentTrack?.id == track.id,
                    isPlaying = isPlaying && currentTrack?.id == track.id,
                    onClick = { onTrackClick(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) }
                )
            }
        }
    }
}

@Composable
fun FolderDetailScreen(
    folderPath: String,
    folderName: String,
    tracks: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onTrackClick: (Track) -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlayNextList: () -> Unit,
    onAddToQueueList: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = "STORAGE FOLDER",
                color = ElectricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(imageVector = Icons.Default.Folder, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(36.dp))
                Column {
                    Text(text = folderName, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    Text(text = folderPath, color = TextTertiary, fontSize = 11.sp, fontFamily = PlusJakartaSans, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text = "${tracks.size} tracks", color = TextSecondary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        CategoryActionButtons(
            onPlayAll = onPlayAll,
            onShufflePlay = onShufflePlay,
            onPlayNext = onPlayNextList,
            onAddToQueue = onAddToQueueList
        )

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = GlassBorder)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 100.dp, top = 6.dp)
        ) {
            items(tracks, key = { it.id }) { track ->
                TrackItem(
                    track = track,
                    isCurrentTrack = currentTrack?.id == track.id,
                    isPlaying = isPlaying && currentTrack?.id == track.id,
                    onClick = { onTrackClick(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    playlist: PlaylistWithCount,
    allLibraryTracks: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    getTracksFlow: (Long) -> Flow<List<Track>>,
    onBack: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    onShufflePlay: (List<Track>) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlayNextList: (List<Track>) -> Unit,
    onAddToQueueList: (List<Track>) -> Unit,
    onAddTrack: (Long) -> Unit,
    onRemoveTrack: (Long) -> Unit,
    onReorder: (List<Long>) -> Unit,
    modifier: Modifier = Modifier
) {
    val playlistTracks by remember(playlist.id) { getTracksFlow(playlist.id) }
        .collectAsState(initial = emptyList())

    var playlistSearchQuery by remember { mutableStateOf("") }
    var showAddTracksSheet by remember { mutableStateOf(false) }

    val filteredPlaylistTracks = remember(playlistTracks, playlistSearchQuery) {
        if (playlistSearchQuery.isBlank()) playlistTracks
        else playlistTracks.filter {
            it.title.contains(playlistSearchQuery, ignoreCase = true) ||
                    it.artist.contains(playlistSearchQuery, ignoreCase = true) ||
                    it.album.contains(playlistSearchQuery, ignoreCase = true)
        }
    }

    // Modal Sheet to select and add tracks from library to this playlist
    if (showAddTracksSheet) {
        var pickerQuery by remember { mutableStateOf("") }
        val existingIds = remember(playlistTracks) { playlistTracks.map { it.id }.toSet() }
        val candidateTracks = remember(allLibraryTracks, existingIds, pickerQuery) {
            allLibraryTracks.filter { !existingIds.contains(it.id) }.filter {
                if (pickerQuery.isBlank()) true
                else it.title.contains(pickerQuery, ignoreCase = true) || it.artist.contains(pickerQuery, ignoreCase = true)
            }
        }

        ModalBottomSheet(
            onDismissRequest = { showAddTracksSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = NoirElevatedSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ADD TRACKS TO PLAYLIST",
                        color = ElectricCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                    IconButton(onClick = { showAddTracksSheet = false }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                OutlinedTextField(
                    value = pickerQuery,
                    onValueChange = { pickerQuery = it },
                    placeholder = { Text("Search library...", color = TextTertiary, fontFamily = PlusJakartaSans) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NoirSecondarySurface,
                        unfocusedContainerColor = NoirSecondarySurface,
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )

                if (candidateTracks.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("No matching tracks to add", color = TextSecondary, fontFamily = PlusJakartaSans)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(candidateTracks, key = { it.id }) { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(NoirSecondarySurface)
                                    .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                                    .clickable { onAddTrack(track.id) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = track.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(text = "${track.artist} • ${track.format}", color = TextSecondary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(ElectricCyan),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Add", tint = NoirPitchBlack, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        // Top Back Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = "PLAYLIST",
                    color = ElectricCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )
            }

            // Add Tracks Button
            Button(
                onClick = { showAddTracksSheet = true },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = NoirPitchBlack, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Tracks", color = NoirPitchBlack, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        }

        // Playlist Overview Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(ElectricCyan.copy(alpha = 0.15f))
                        .border(1.dp, ElectricCyan, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(imageVector = Icons.Default.PlaylistPlay, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(32.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(text = playlist.name, color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    Text(text = "${playlistTracks.size} tracks in playlist", color = TextSecondary, fontSize = 12.sp, fontFamily = PlusJakartaSans)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Action Buttons: Play All, Shuffle Play, Play Next, Add to Queue
        CategoryActionButtons(
            onPlayAll = { onPlayAll(playlistTracks) },
            onShufflePlay = { onShufflePlay(playlistTracks) },
            onPlayNext = { onPlayNextList(playlistTracks) },
            onAddToQueue = { onAddToQueueList(playlistTracks) }
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Search within playlist
        OutlinedTextField(
            value = playlistSearchQuery,
            onValueChange = { playlistSearchQuery = it },
            placeholder = { Text("Filter playlist tracks...", color = TextTertiary, fontSize = 12.5.sp, fontFamily = PlusJakartaSans) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = NoirElevatedSurface,
                unfocusedContainerColor = NoirElevatedSurface,
                focusedBorderColor = ElectricCyan,
                unfocusedBorderColor = GlassBorder,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            ),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        )

        HorizontalDivider(color = GlassBorder)

    var playAsTargetIndex by remember { mutableStateOf<Int?>(null) }
    var playAsTargetTrack by remember { mutableStateOf<Track?>(null) }

    if (playAsTargetIndex != null && playAsTargetTrack != null) {
        val fromIdx = playAsTargetIndex!!
        val tr = playAsTargetTrack!!
        PlayAsPositionDialog(
            trackTitle = tr.title,
            currentPosition1Based = fromIdx + 1,
            totalCount = playlistTracks.size,
            isPlaylist = true,
            onConfirmPosition = { targetPos1Based ->
                val targetIdx = (targetPos1Based - 1).coerceIn(0, playlistTracks.lastIndex)
                if (fromIdx != targetIdx) {
                    val mutable = playlistTracks.map { it.id }.toMutableList()
                    val movedId = mutable.removeAt(fromIdx)
                    mutable.add(targetIdx, movedId)
                    onReorder(mutable)
                }
                playAsTargetIndex = null
                playAsTargetTrack = null
            },
            onDismiss = {
                playAsTargetIndex = null
                playAsTargetTrack = null
            }
        )
    }

    if (filteredPlaylistTracks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (playlistTracks.isEmpty()) "This playlist is empty.\nTap 'Add Tracks' to add songs from your library." else "No tracks match your filter.",
                    color = TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontFamily = PlusJakartaSans,
                    fontSize = 13.5.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 100.dp, top = 6.dp)
            ) {
                itemsIndexed(filteredPlaylistTracks, key = { _, t -> t.id }) { index, track ->
                    TrackItem(
                        track = track,
                        isCurrentTrack = currentTrack?.id == track.id,
                        isPlaying = isPlaying && currentTrack?.id == track.id,
                        onClick = { onTrackClick(track, filteredPlaylistTracks) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onRemoveFromPlaylist = { onRemoveTrack(track.id) },
                        onPlayAsPosition = {
                            playAsTargetIndex = index
                            playAsTargetTrack = track
                        },
                        onMoveUp = if (index > 0) {
                            {
                                val mutable = playlistTracks.map { it.id }.toMutableList()
                                java.util.Collections.swap(mutable, index, index - 1)
                                onReorder(mutable)
                            }
                        } else null,
                        onMoveDown = if (index < playlistTracks.lastIndex) {
                            {
                                val mutable = playlistTracks.map { it.id }.toMutableList()
                                java.util.Collections.swap(mutable, index, index + 1)
                                onReorder(mutable)
                            }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
fun CategoryActionButtons(
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ActionButton(
            label = "Play All",
            icon = Icons.Default.PlayArrow,
            isPrimary = true,
            modifier = Modifier.weight(1f),
            onClick = onPlayAll
        )
        ActionButton(
            label = "Shuffle",
            icon = Icons.Default.Shuffle,
            isPrimary = false,
            modifier = Modifier.weight(1f),
            onClick = onShufflePlay
        )
        ActionButton(
            label = "Play Next",
            icon = Icons.AutoMirrored.Filled.QueueMusic,
            isPrimary = false,
            modifier = Modifier.weight(1f),
            onClick = onPlayNext
        )
        ActionButton(
            label = "Queue",
            icon = Icons.Default.Add,
            isPrimary = false,
            modifier = Modifier.weight(1f),
            onClick = onAddToQueue
        )
    }
}

@Composable
private fun ActionButton(
    label: String,
    icon: ImageVector,
    isPrimary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (isPrimary) ElectricCyan else NoirElevatedSurface)
            .border(1.dp, if (isPrimary) ElectricCyan else GlassBorder, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isPrimary) NoirPitchBlack else ElectricCyan,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = if (isPrimary) NoirPitchBlack else TextPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@Composable
private fun EmptyCategoryView(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = TextSecondary,
            fontSize = 13.5.sp,
            fontFamily = PlusJakartaSans,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 20.sp
        )
    }
}

// Album card: 18dp card, 20dp artwork
@Composable
private fun AlbumGridCard(
    albumTitle: String,
    artist: String,
    trackCount: Int,
    artworkDrawable: String?,
    artworkUri: String?,
    fallbackTrack: Track? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(NoirElevatedSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(10.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(NoirPitchBlack)
                    .border(0.5.dp, GlassBorder, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                com.example.data.art.AurisArtworkImage(
                    artworkUri = artworkUri,
                    artworkDrawable = artworkDrawable,
                    track = fallbackTrack,
                    targetSizePx = 280,
                    contentDescription = albumTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    placeholder = {
                        Icon(
                            imageVector = Icons.Default.Album,
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(42.dp)
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = albumTitle,
                color = TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = artist,
                color = TextSecondary,
                fontSize = 11.5.sp,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "$trackCount tracks",
                color = TextTertiary,
                fontSize = 10.sp,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

// Artist Card: 18dp rounded card
@Composable
private fun ArtistRowCard(
    artistName: String,
    trackCount: Int,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(NoirElevatedSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(NoirInteractiveSurface)
                .border(1.dp, GlassBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Person,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(24.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artistName,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$trackCount tracks",
                color = TextSecondary,
                fontSize = 11.5.sp,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

// Playlist Card: 18dp rounded card
@Composable
private fun PlaylistRowCard(
    title: String,
    songCountDesc: String,
    isCustom: Boolean,
    onDelete: (() -> Unit)?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(NoirElevatedSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NoirInteractiveSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlaylistPlay,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(26.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = songCountDesc,
                color = TextSecondary,
                fontSize = 11.5.sp,
                fontFamily = PlusJakartaSans
            )
        }

        if (isCustom && onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete Playlist",
                    tint = TextTertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// Folder Card: 18dp rounded card
@Composable
private fun FolderRowCard(
    folderGroup: FolderGroup,
    onToggleVisibility: () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(NoirElevatedSurface)
            .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
            .clickable(enabled = !folderGroup.isHidden) { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(NoirInteractiveSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = if (folderGroup.isHidden) TextDisabled else ElectricCyan,
                modifier = Modifier.size(24.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folderGroup.folderName,
                color = if (folderGroup.isHidden) TextDisabled else TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${folderGroup.trackCount} tracks • ${folderGroup.folderPath}",
                color = TextTertiary,
                fontSize = 11.sp,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onToggleVisibility) {
            Icon(
                imageVector = if (folderGroup.isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                contentDescription = if (folderGroup.isHidden) "Show folder" else "Hide folder",
                tint = if (folderGroup.isHidden) Color(0xFFF87171) else ElectricCyan,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
