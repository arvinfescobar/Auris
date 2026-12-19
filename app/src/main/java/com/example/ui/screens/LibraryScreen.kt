package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.PlaylistWithCount
import com.example.data.model.Track
import com.example.ui.LibraryFilter
import com.example.ui.LibrarySortOption
import com.example.ui.components.AlphabetScrollerOverlay
import com.example.ui.components.CinencciMarqueeText
import com.example.ui.components.PlayAsPositionDialog
import com.example.ui.components.TrackItem
import com.example.ui.components.cinencciGlassPanel
import com.example.ui.components.resolveAlphabetJumpIndex
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.MaterialYouSwitch
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.materialYouLibraryCard
import com.example.ui.theme.materialyou.toComposeShape
import com.example.ui.theme.materialyou.toContentScale
import com.example.ui.screens.librarymy.MaterialYouLibraryExperience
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

fun formatAlbumDurationSummary(totalDurationMs: Long): String {
    val totalMins = (totalDurationMs.coerceAtLeast(0L) / 1000L) / 60L
    val hours = totalMins / 60L
    val mins = totalMins % 60L
    return when {
        hours > 0L && mins > 0L -> "$hours hr $mins mins"
        hours > 0L -> "$hours hr"
        totalMins == 1L -> "1 min"
        else -> "$totalMins mins"
    }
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
        get() = formatAlbumDurationSummary(tracks.sumOf { it.durationMs })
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    tracks: List<Track>,
    playlists: List<PlaylistWithCount>,
    currentTrack: Track?,
    isPlaying: Boolean,
    searchQuery: String,
    selectedCategory: LibraryCategory = LibraryCategory.TRACKS,
    onSelectCategory: (LibraryCategory) -> Unit = {},
    sortOption: LibrarySortOption = LibrarySortOption.TITLE,
    isSortAscending: Boolean = true,
    onSortOptionChange: (LibrarySortOption) -> Unit = {},
    onToggleSortDirection: () -> Unit = {},
    libraryFilter: LibraryFilter = LibraryFilter.ALL,
    onLibraryFilterChange: (LibraryFilter) -> Unit = {},
    categoryGridLayouts: Map<LibraryCategory, Boolean> = mapOf(LibraryCategory.ALBUMS to true),
    onToggleCategoryLayout: (LibraryCategory) -> Unit = {},
    detailBackStack: List<LibraryDetailScreen> = emptyList(),
    onPushDetail: (LibraryDetailScreen) -> Unit = {},
    onPopDetail: () -> Unit = {},
    getCategoryListState: ((LibraryCategory) -> LazyListState)? = null,
    getCategoryGridState: ((LibraryCategory) -> LazyGridState)? = null,
    getDetailListState: ((String) -> LazyListState)? = null,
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
    rawArtworkEnabled: Boolean = false,
    recentTrackIds: List<Long> = emptyList(),
    recentSearchQueries: List<String> = emptyList(),
    onRecordSearchQuery: (String) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    onOpenLibraryStudio: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = if (my.isActive) my.config.library else null
    val compCfg = if (my.isActive) my.config.components else null
    val activeDetailScreen = detailBackStack.lastOrNull()
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var showFormatFilterSheet by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    val smartContext = androidx.compose.ui.platform.LocalContext.current
    val smartPlaylistStore = remember(smartContext) { com.example.data.model.SmartPlaylistStore(smartContext) }
    var customSmartRules by remember(smartPlaylistStore) { mutableStateOf(smartPlaylistStore.loadCustomRules()) }
    val smartPlaylistRules = remember(customSmartRules) {
        com.example.data.model.SmartPlaylistsDefaults.builtInRules() + customSmartRules
    }
    val onPlaySmartPlaylist: (com.example.data.model.SmartPlaylistRule, List<Track>) -> Unit = { _, matched ->
        if (matched.isNotEmpty()) onPlayTrackList(matched, 0)
    }
    val onCreateSmartPlaylist: (com.example.data.model.SmartPlaylistRule) -> Unit = { rule ->
        customSmartRules = smartPlaylistStore.saveCustomRule(rule)
    }
    val onDeleteSmartPlaylist: (String) -> Unit = { id ->
        customSmartRules = smartPlaylistStore.deleteCustomRule(id)
    }

    val fallbackListState = rememberLazyListState()
    val fallbackGridState = rememberLazyGridState()
    val fallbackDetailListState = rememberLazyListState()

    val categoryListState = getCategoryListState?.invoke(selectedCategory) ?: fallbackListState
    val categoryGridState = getCategoryGridState?.invoke(selectedCategory) ?: fallbackGridState
    val coroutineScope = rememberCoroutineScope()

    val alphabet = remember {
        listOf('#') + ('A'..'Z').toList()
    }

    // Multi-level Back navigation across Library detail screens
    BackHandler(enabled = activeDetailScreen != null) {
        onPopDetail()
    }

    // Smart Album Grouping:
    // Tracks of the same album are contained in one album.
    // Handles compilations (e.g. '80s 100 Hits' by various artists as one album).
    // Differentiates albums with identical titles by different bands (Journey's 'Greatest Hits' vs MLTR's 'Greatest Hits').
    // Within each album, tracks are ALWAYS sorted by Disc Number and Track Number.
    val smartAlbums = remember(tracks, sortOption, isSortAscending) {
        val grouped = tracks.groupBy { track ->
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
        }
        val sorted = when (sortOption) {
            LibrarySortOption.ARTIST -> grouped.sortedWith(compareBy<AlbumGroup> { it.artist.lowercase() }.thenBy { it.albumTitle.lowercase() })
            LibrarySortOption.SAMPLE_RATE -> grouped.sortedBy { it.tracks.maxOfOrNull { t -> t.sampleRate } ?: 0 }
            LibrarySortOption.DURATION -> grouped.sortedBy { it.tracks.sumOf { t -> t.durationMs } }
            LibrarySortOption.TRACK_NUMBER -> grouped.sortedBy { it.tracks.size }
            LibrarySortOption.TITLE,
            LibrarySortOption.ALBUM -> grouped.sortedBy { it.albumTitle.lowercase() }
        }
        if (isSortAscending) sorted else sorted.reversed()
    }

    // Grouping tracks by folder
    val folders = remember(tracks, hiddenFolderPaths, sortOption, isSortAscending) {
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
        val list = map.map { (path, count) ->
            FolderGroup(
                folderPath = path,
                folderName = path.substringAfterLast('/'),
                trackCount = count,
                isHidden = hiddenFolderPaths.contains(path)
            )
        }
        val sorted = when (sortOption) {
            LibrarySortOption.TRACK_NUMBER, LibrarySortOption.DURATION -> list.sortedBy { it.trackCount }
            else -> list.sortedBy { it.folderName.lowercase() }
        }
        if (isSortAscending) sorted else sorted.reversed()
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
                    color = palette.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("e.g. Reference Masters", color = palette.textTertiary, fontFamily = PlusJakartaSans) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.elevatedSurface,
                        unfocusedContainerColor = palette.elevatedSurface,
                        focusedBorderColor = palette.electricCyan,
                        unfocusedBorderColor = palette.glassBorder,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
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
                    colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("confirm_create_playlist_button")
                ) {
                    Text(
                        text = "Create",
                        color = palette.accentOnPrimary,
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
                    Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                }
            },
            containerColor = palette.elevatedSurface,
            shape = RoundedCornerShape(24.dp)
        )
    }

    // Format-Detection Settings Modal Sheet (28dp top corners)
    if (showFormatFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFormatFilterSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.elevatedSurface,
            contentColor = palette.textPrimary,
            dragHandle = null,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 8.dp,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
                .testTag("format_filter_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "AUDIO FORMAT FILTERS",
                            color = palette.electricCyan,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Discovered audio containers & track visibility",
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    IconButton(
                        onClick = { showFormatFilterSheet = false },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                HorizontalDivider(
                    color = palette.glassBorder,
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
                            color = palette.textSecondary,
                            fontSize = 13.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(discoveredFormats.keys.toList().sorted()) { format ->
                            val count = discoveredFormats[format] ?: 0
                            val isVisible = enabledFormats.isEmpty() || enabledFormats.contains(format)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.secondarySurface)
                                    .border(1.dp, palette.glassBorder, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        contentDescription = null,
                                        tint = if (isVisible) palette.electricCyan else palette.textDisabled,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column {
                                        Text(
                                            text = format,
                                            color = if (isVisible) palette.textPrimary else palette.textDisabled,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans
                                        )
                                        Text(
                                            text = "$count track${if (count != 1) "s" else ""}",
                                            color = palette.textTertiary,
                                            fontSize = 11.sp,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }

                                Switch(
                                    checked = isVisible,
                                    onCheckedChange = { onToggleFormatFilter(format) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = palette.electricCyan,
                                        checkedTrackColor = palette.electricCyan.copy(alpha = 0.35f),
                                        uncheckedThumbColor = palette.textTertiary,
                                        uncheckedTrackColor = palette.interactiveSurface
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
            val liveAlbum = remember(detail.album, smartAlbums) {
                smartAlbums.firstOrNull { it.albumKey == detail.album.albumKey } ?: detail.album
            }
            val detailListState = getDetailListState?.invoke("album_${liveAlbum.albumKey}") ?: fallbackDetailListState
            AlbumDetailScreen(
                album = liveAlbum,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                rawArtworkEnabled = rawArtworkEnabled,
                listState = detailListState,
                onBack = { onPopDetail() },
                onTrackClick = { clicked ->
                    val idx = liveAlbum.tracks.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                    onPlayTrackList(liveAlbum.tracks, idx)
                },
                onPlayAll = { onPlayTrackList(liveAlbum.tracks, 0) },
                onShufflePlay = {
                    val shuffled = liveAlbum.tracks.shuffled()
                    onPlayTrackList(shuffled, 0)
                },
                onPlayNext = { onPlayNext(it) },
                onAddToQueue = { onAddToQueue(it) },
                onPlayNextList = { onPlayNextList(liveAlbum.tracks) },
                onAddToQueueList = { onAddToQueueList(liveAlbum.tracks) }
            )
            return
        }

        is LibraryDetailScreen.ArtistDetail -> {
            val liveArtistTracks = remember(detail.artistName, detail.tracks, tracks) {
                tracks.filter { it.artist == detail.artistName }.ifEmpty { detail.tracks }
            }
            val artistAlbums = remember(detail.artistName, smartAlbums) {
                smartAlbums.filter { alb ->
                    alb.artist.equals(detail.artistName, ignoreCase = true) ||
                        alb.tracks.any { it.artist.equals(detail.artistName, ignoreCase = true) }
                }
            }
            val detailListState = getDetailListState?.invoke("artist_${detail.artistName}") ?: fallbackDetailListState
            ArtistDetailScreen(
                artistName = detail.artistName,
                tracks = liveArtistTracks,
                artistAlbums = artistAlbums,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                rawArtworkEnabled = rawArtworkEnabled,
                listState = detailListState,
                onBack = { onPopDetail() },
                onAlbumClick = { alb -> onPushDetail(LibraryDetailScreen.AlbumDetail(alb)) },
                onTrackClick = { clicked ->
                    val idx = liveArtistTracks.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                    onPlayTrackList(liveArtistTracks, idx)
                },
                onPlayAll = { onPlayTrackList(liveArtistTracks, 0) },
                onShufflePlay = {
                    val shuffled = liveArtistTracks.shuffled()
                    onPlayTrackList(shuffled, 0)
                },
                onPlayNext = { onPlayNext(it) },
                onAddToQueue = { onAddToQueue(it) },
                onPlayNextList = { onPlayNextList(liveArtistTracks) },
                onAddToQueueList = { onAddToQueueList(liveArtistTracks) }
            )
            return
        }

        is LibraryDetailScreen.FolderDetail -> {
            val liveFolderTracks = remember(detail.folderPath, detail.tracks, tracks) {
                tracks.filter { it.filePath.startsWith(detail.folderPath) }.ifEmpty { detail.tracks }
            }
            val detailListState = getDetailListState?.invoke("folder_${detail.folderPath}") ?: fallbackDetailListState
            FolderDetailScreen(
                folderPath = detail.folderPath,
                folderName = detail.folderName,
                tracks = liveFolderTracks,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                rawArtworkEnabled = rawArtworkEnabled,
                listState = detailListState,
                onBack = { onPopDetail() },
                onTrackClick = { clicked ->
                    val idx = liveFolderTracks.indexOfFirst { it.id == clicked.id }.coerceAtLeast(0)
                    onPlayTrackList(liveFolderTracks, idx)
                },
                onPlayAll = { onPlayTrackList(liveFolderTracks, 0) },
                onShufflePlay = {
                    val shuffled = liveFolderTracks.shuffled()
                    onPlayTrackList(shuffled, 0)
                },
                onPlayNext = { onPlayNext(it) },
                onAddToQueue = { onAddToQueue(it) },
                onPlayNextList = { onPlayNextList(liveFolderTracks) },
                onAddToQueueList = { onAddToQueueList(liveFolderTracks) }
            )
            return
        }

        is LibraryDetailScreen.PlaylistDetail -> {
            val livePlaylist = remember(detail.playlist, playlists) {
                playlists.firstOrNull { it.id == detail.playlist.id } ?: detail.playlist
            }
            val detailListState = getDetailListState?.invoke("playlist_${livePlaylist.id}") ?: fallbackDetailListState
            PlaylistDetailScreen(
                playlist = livePlaylist,
                allLibraryTracks = tracks,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                rawArtworkEnabled = rawArtworkEnabled,
                listState = detailListState,
                getTracksFlow = getTracksForPlaylist,
                onBack = { onPopDetail() },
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
                onAddTrack = { trackId -> onAddTrackToPlaylist(livePlaylist.id, trackId) },
                onRemoveTrack = { trackId -> onRemoveTrackFromPlaylist(livePlaylist.id, trackId) },
                onReorder = { list -> onReorderPlaylist(livePlaylist.id, list) }
            )
            return
        }

        null -> {
            // Render main library category tabs view
        }
    }

    if (my.isActive) {
        MaterialYouLibraryExperience(
            tracks = tracks,
            smartAlbums = smartAlbums,
            folders = folders,
            playlists = playlists,
            recentTrackIds = recentTrackIds,
            recentSearchQueries = recentSearchQueries,
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            rawArtworkEnabled = rawArtworkEnabled,
            searchQuery = searchQuery,
            sortOption = sortOption,
            isSortAscending = isSortAscending,
            libraryFilter = libraryFilter,
            categoryGridLayouts = categoryGridLayouts,
            getCategoryListState = getCategoryListState,
            getCategoryGridState = getCategoryGridState,
            onSearchChange = onSearchChange,
            onRecordSearchQuery = onRecordSearchQuery,
            onClearSearchHistory = onClearSearchHistory,
            onSortOptionChange = onSortOptionChange,
            onToggleSortDirection = onToggleSortDirection,
            onLibraryFilterChange = onLibraryFilterChange,
            onToggleCategoryLayout = onToggleCategoryLayout,
            onPushDetail = onPushDetail,
            onToggleFormatFilterClick = { showFormatFilterSheet = true },
            onToggleFolderVisibility = onToggleFolderVisibility,
            onTrackClick = onTrackClick,
            onPlayTrackList = onPlayTrackList,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onCreatePlaylistClick = { showCreatePlaylistDialog = true },
            onDeletePlaylist = onDeletePlaylist,
            onScanClick = onScanClick,
            onOpenLibraryStudio = onOpenLibraryStudio,
            smartPlaylistRules = smartPlaylistRules,
            onPlaySmartPlaylist = onPlaySmartPlaylist,
            onCreateSmartPlaylist = onCreateSmartPlaylist,
            onDeleteSmartPlaylist = onDeleteSmartPlaylist,
            modifier = modifier
        )
        return
    }

    // MAIN LIBRARY CATEGORIES VIEW (Obsidian Dark & Misty White preserved unchanged)
    val cardGlassSurface = palette.elevatedSurface.copy(alpha = if (palette.isDark) 0.68f else 0.72f)
    val itemSpacing = libCfg?.itemSpacingDp?.coerceIn(2f, 18f)?.dp ?: 8.dp
    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val isCompactDisplay = maxWidth < 360.dp || maxHeight < 480.dp
        val adaptiveGridMin = if (maxWidth < 340.dp) 132.dp else 148.dp
        val outerHorizPad = if (isCompactDisplay) 10.dp else 14.dp
        val outerVertPad = if (isCompactDisplay) 4.dp else 6.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = outerHorizPad, vertical = outerVertPad)
        ) {
            // Search & Filter Header Row
            if (libCfg == null || libCfg.showSearchBar) {
                val searchRadius = compCfg?.searchCornerRadiusDp?.coerceIn(6f, 32f)?.dp ?: 18.dp
                val searchBg = if (compCfg != null) {
                    compCfg.customSearchBgArgb?.let { Color(it) } ?: scheme.surfaceContainerHigh
                } else {
                    cardGlassSurface
                }
                val searchBorder = if (compCfg != null) {
                    compCfg.customSearchBorderArgb?.let { Color(it) } ?: scheme.outlineVariant
                } else {
                    palette.glassBorder
                }
                val searchTextColor = if (compCfg != null) {
                    compCfg.customSearchTextArgb?.let { Color(it) } ?: scheme.onSurface
                } else {
                    palette.textPrimary
                }
                val searchIconColor = if (compCfg != null) {
                    compCfg.customSearchIconArgb?.let { Color(it) } ?: scheme.onSurfaceVariant
                } else {
                    palette.textSecondary
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (isCompactDisplay) 6.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = {
                            Text(
                                text = if (isCompactDisplay) "Search library..." else "Search tracks, albums, artists...",
                                color = if (my.isActive) searchIconColor.copy(alpha = 0.78f) else palette.textTertiary,
                                fontSize = if (isCompactDisplay) 12.sp else 13.5.sp,
                                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search",
                                tint = searchIconColor,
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
                                        tint = searchIconColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(searchRadius),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = searchBg,
                            unfocusedContainerColor = searchBg,
                            focusedBorderColor = if (my.isActive) scheme.primary else palette.electricCyan,
                            unfocusedBorderColor = searchBorder,
                            focusedTextColor = searchTextColor,
                            unfocusedTextColor = searchTextColor
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("library_search_field")
                    )

                    // Format Filter Button
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .let { m ->
                                if (my.isActive) {
                                    m.clip(RoundedCornerShape(searchRadius.coerceAtMost(18.dp)))
                                        .background(if (enabledFormats.isNotEmpty()) scheme.primaryContainer else scheme.surfaceContainerHigh)
                                        .border(
                                            1.dp,
                                            if (enabledFormats.isNotEmpty()) scheme.primary else scheme.outlineVariant,
                                            RoundedCornerShape(searchRadius.coerceAtMost(18.dp))
                                        )
                                } else {
                                    m.cinencciGlassPanel(
                                        shape = RoundedCornerShape(18.dp),
                                        tintColor = if (enabledFormats.isNotEmpty()) palette.electricCyan else palette.elevatedSurface,
                                        tintAlpha = if (enabledFormats.isNotEmpty()) 0.22f else (if (palette.isDark) 0.70f else 0.72f),
                                        borderColor = if (enabledFormats.isNotEmpty()) palette.electricCyan else palette.glassBorder
                                    )
                                }
                            }
                            .clickable { showFormatFilterSheet = true }
                            .testTag("format_filter_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = "Audio Format Filters",
                            tint = if (my.isActive) {
                                if (enabledFormats.isNotEmpty()) scheme.onPrimaryContainer else searchIconColor
                            } else {
                                if (enabledFormats.isNotEmpty()) palette.electricCyan else palette.textSecondary
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

        // Library Category Tabs Row (adapts cleanly on narrow screens / large font scales)
        if (libCfg == null || libCfg.showCategoryTabs) {
            val libraryFontScale = LocalDensity.current.fontScale
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                val useScrollableTabs = maxWidth < 380.dp || libraryFontScale >= 1.25f
                if (useScrollableTabs) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LibraryCategory.values().forEach { category ->
                            val isSelected = selectedCategory == category
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .let { m ->
                                        if (my.isActive) {
                                            m.clip(RoundedCornerShape(12.dp))
                                                .background(if (isSelected) scheme.primaryContainer else scheme.surfaceContainer)
                                                .border(
                                                    1.dp,
                                                    if (isSelected) scheme.primary.copy(alpha = 0.45f) else scheme.outlineVariant.copy(alpha = 0.5f),
                                                    RoundedCornerShape(12.dp)
                                                )
                                        } else {
                                            m.cinencciGlassPanel(
                                                shape = RoundedCornerShape(12.dp),
                                                tintColor = if (isSelected) palette.electricCyan else palette.elevatedSurface,
                                                tintAlpha = if (isSelected) 0.92f else (if (palette.isDark) 0.68f else 0.72f),
                                                borderColor = if (isSelected) palette.electricCyan else palette.glassBorder
                                            )
                                        }
                                    }
                                    .clickable { onSelectCategory(category) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("category_tab_${category.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = category.title,
                                    color = if (my.isActive) {
                                        if (isSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                                    } else {
                                        if (isSelected) palette.accentOnPrimary else palette.textSecondary
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LibraryCategory.values().forEach { category ->
                            val isSelected = selectedCategory == category
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 38.dp)
                                    .let { m ->
                                        if (my.isActive) {
                                            m.clip(RoundedCornerShape(12.dp))
                                                .background(if (isSelected) scheme.primaryContainer else scheme.surfaceContainer)
                                                .border(
                                                    1.dp,
                                                    if (isSelected) scheme.primary.copy(alpha = 0.45f) else scheme.outlineVariant.copy(alpha = 0.5f),
                                                    RoundedCornerShape(12.dp)
                                                )
                                        } else {
                                            m.cinencciGlassPanel(
                                                shape = RoundedCornerShape(12.dp),
                                                tintColor = if (isSelected) palette.electricCyan else palette.elevatedSurface,
                                                tintAlpha = if (isSelected) 0.92f else (if (palette.isDark) 0.68f else 0.72f),
                                                borderColor = if (isSelected) palette.electricCyan else palette.glassBorder
                                            )
                                        }
                                    }
                                    .clickable { onSelectCategory(category) }
                                    .padding(horizontal = 4.dp, vertical = 8.dp)
                                    .testTag("category_tab_${category.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = category.title,
                                    color = if (my.isActive) {
                                        if (isSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                                    } else {
                                        if (isSelected) palette.accentOnPrimary else palette.textSecondary
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        // Library View Controls Row: Filter (All / Hi-Res) + Sort Option/Direction + List/Grid Toggle
        val isGridView = categoryGridLayouts[selectedCategory] ?: (selectedCategory == LibraryCategory.ALBUMS)
        if (libCfg == null || libCfg.showSortFilterControls || libCfg.showLayoutSwitch) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (libCfg == null || libCfg.showSortFilterControls) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Filter All / Hi-Res Only toggle chip
                        val isHiResFilter = libraryFilter == LibraryFilter.HI_RES_ONLY
                        Box(
                            modifier = Modifier
                                .let { m ->
                                    if (my.isActive) {
                                        m.clip(RoundedCornerShape(10.dp))
                                            .background(if (isHiResFilter) scheme.secondaryContainer else scheme.surfaceContainer)
                                            .border(1.dp, if (isHiResFilter) scheme.secondary else scheme.outlineVariant, RoundedCornerShape(10.dp))
                                    } else {
                                        m.cinencciGlassPanel(
                                            shape = RoundedCornerShape(10.dp),
                                            tintColor = if (isHiResFilter) palette.electricCyan else palette.elevatedSurface,
                                            tintAlpha = if (isHiResFilter) 0.20f else (if (palette.isDark) 0.68f else 0.72f),
                                            borderColor = if (isHiResFilter) palette.electricCyan else palette.glassBorder
                                        )
                                    }
                                }
                                .clickable {
                                    onLibraryFilterChange(if (isHiResFilter) LibraryFilter.ALL else LibraryFilter.HI_RES_ONLY)
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("library_filter_toggle")
                        ) {
                            Text(
                                text = if (isHiResFilter) "HI-RES ONLY" else "ALL AUDIO",
                                color = if (my.isActive) {
                                    if (isHiResFilter) scheme.onSecondaryContainer else scheme.onSurfaceVariant
                                } else {
                                    if (isHiResFilter) palette.electricCyan else palette.textSecondary
                                },
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                            )
                        }

                        // Sort Picker Dropdown
                        Box {
                            Row(
                                modifier = Modifier
                                    .let { m ->
                                        if (my.isActive) {
                                            m.clip(RoundedCornerShape(10.dp))
                                                .background(scheme.surfaceContainer)
                                                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp))
                                        } else {
                                            m.cinencciGlassPanel(
                                                shape = RoundedCornerShape(10.dp),
                                                tintAlpha = if (palette.isDark) 0.68f else 0.72f
                                            )
                                        }
                                    }
                                    .clickable { showSortMenu = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("library_sort_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SwapVert,
                                    contentDescription = "Sort Order",
                                    tint = if (my.isActive) scheme.primary else palette.electricCyan,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = sortOption.label,
                                    color = if (my.isActive) scheme.onSurface else palette.textPrimary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                                )
                            }

                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                                modifier = Modifier.background(if (my.isActive) scheme.surfaceContainerHigh else palette.elevatedSurface)
                            ) {
                                LibrarySortOption.entries.forEach { option ->
                                    val active = option == sortOption
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = option.label,
                                                color = if (active) (if (my.isActive) scheme.primary else palette.electricCyan) else palette.textPrimary,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                fontSize = 13.sp,
                                                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                                            )
                                        },
                                        onClick = {
                                            onSortOptionChange(option)
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        // Sort Direction Asc / Desc button
                        Box(
                            modifier = Modifier
                                .let { m ->
                                    if (my.isActive) {
                                        m.clip(RoundedCornerShape(10.dp))
                                            .background(scheme.surfaceContainer)
                                            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp))
                                    } else {
                                        m.cinencciGlassPanel(
                                            shape = RoundedCornerShape(10.dp),
                                            tintAlpha = if (palette.isDark) 0.68f else 0.72f
                                        )
                                    }
                                }
                                .clickable { onToggleSortDirection() }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("library_sort_direction_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isSortAscending) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (isSortAscending) "Ascending" else "Descending",
                                tint = if (my.isActive) scheme.primary else palette.electricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // List / Grid Layout Toggle
                if (libCfg == null || libCfg.showLayoutSwitch) {
                    Box(
                        modifier = Modifier
                            .let { m ->
                                if (my.isActive) {
                                    m.clip(RoundedCornerShape(10.dp))
                                        .background(scheme.surfaceContainer)
                                        .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp))
                                } else {
                                    m.cinencciGlassPanel(
                                        shape = RoundedCornerShape(10.dp),
                                        tintAlpha = if (palette.isDark) 0.68f else 0.72f
                                    )
                                }
                            }
                            .clickable { onToggleCategoryLayout(selectedCategory) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("library_layout_toggle"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (isGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                                contentDescription = if (isGridView) "Switch to List Layout" else "Switch to Grid Layout",
                                tint = if (my.isActive) scheme.primary else palette.electricCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isGridView) "GRID" else "LIST",
                                color = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                            )
                        }
                    }
                }
            }
        }

        // Category Content
        when (selectedCategory) {
            LibraryCategory.TRACKS -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (tracks.isEmpty()) {
                        EmptyCategoryView(text = "No audio tracks discovered yet.\nTap 'Scan' in the header to search for high-res FLAC, WAV, AAC/M4A, OGG, Opus, and MP3 files.")
                    } else if (isGridView) {
                        LazyVerticalGrid(
                            state = categoryGridState,
                            columns = GridCells.Adaptive(minSize = adaptiveGridMin),
                            horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                            verticalArrangement = Arrangement.spacedBy(itemSpacing),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("tracks_lazy_grid")
                        ) {
                            items(tracks, key = { it.id }) { track ->
                                TrackGridCard(
                                    track = track,
                                    isCurrentTrack = currentTrack?.id == track.id,
                                    isPlaying = isPlaying && currentTrack?.id == track.id,
                                    rawArtworkEnabled = rawArtworkEnabled,
                                    onClick = { onTrackClick(track) }
                                )
                            }
                        }
                    } else {
                        val isAlphaSortedTracks = sortOption == LibrarySortOption.TITLE ||
                            sortOption == LibrarySortOption.ARTIST ||
                            sortOption == LibrarySortOption.ALBUM
                        val trackLeadingChars = remember(tracks, sortOption) {
                            tracks.map { t ->
                                val keyStr = when (sortOption) {
                                    LibrarySortOption.ARTIST -> t.artist
                                    LibrarySortOption.ALBUM -> t.album
                                    else -> t.title
                                }.trim()
                                keyStr.firstOrNull() ?: '#'
                            }
                        }
                        val availableTrackLetters = remember(trackLeadingChars) {
                            trackLeadingChars.mapTo(HashSet()) { c ->
                                if (c.isLetter()) c.uppercaseChar() else '#'
                            }
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = categoryListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("tracks_lazy_column"),
                                verticalArrangement = Arrangement.spacedBy(if (my.isActive) (itemSpacing * 0.5f) else 0.dp),
                                contentPadding = PaddingValues(bottom = 24.dp)
                            ) {
                                items(
                                    items = tracks,
                                    key = { it.id }
                                ) { track ->
                                    TrackItem(
                                        track = track,
                                        isCurrentTrack = currentTrack?.id == track.id,
                                        isPlaying = isPlaying && currentTrack?.id == track.id,
                                        rawArtworkEnabled = rawArtworkEnabled,
                                        onClick = { onTrackClick(track) },
                                        onPlayNext = { onPlayNext(track) },
                                        onAddToQueue = { onAddToQueue(track) }
                                    )
                                }
                            }

                            if (isAlphaSortedTracks && (libCfg == null || libCfg.showAlphabetScroller)) {
                                AlphabetScrollerOverlay(
                                    listState = categoryListState,
                                    itemCount = tracks.size,
                                    availableLetters = availableTrackLetters,
                                    letters = alphabet,
                                    onLetterSelected = { char ->
                                        val targetIndex = resolveAlphabetJumpIndex(char, trackLeadingChars, alphabet)
                                        if (targetIndex >= 0) {
                                            coroutineScope.launch {
                                                categoryListState.scrollToItem(targetIndex)
                                            }
                                        }
                                    },
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }
                        }
                    }
                }
            }

            LibraryCategory.ALBUMS -> {
                val albumColsOverride = if (my.isActive) {
                    (libCfg?.albumGridColumns?.takeIf { it in 2..4 } ?: my.config.artwork.albumGrid.gridColumnsOverride.takeIf { it in 2..4 } ?: 0)
                } else 0
                if (smartAlbums.isEmpty()) {
                    EmptyCategoryView(text = "No albums discovered yet.")
                } else if (isGridView) {
                    LazyVerticalGrid(
                        state = categoryGridState,
                        columns = if (albumColsOverride in 2..4) GridCells.Fixed(albumColsOverride) else GridCells.Adaptive(minSize = adaptiveGridMin),
                        horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                        verticalArrangement = Arrangement.spacedBy(itemSpacing),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("albums_lazy_grid")
                    ) {
                        items(smartAlbums, key = { it.albumKey }) { album ->
                            AlbumGridCard(
                                albumTitle = album.albumTitle,
                                artist = album.artist,
                                trackCount = album.tracks.size,
                                artworkDrawable = album.artworkDrawable,
                                artworkUri = album.artworkUri,
                                fallbackTrack = album.tracks.firstOrNull(),
                                rawArtworkEnabled = rawArtworkEnabled,
                                onClick = {
                                    onPushDetail(LibraryDetailScreen.AlbumDetail(album))
                                }
                            )
                        }
                    }
                } else {
                    val isAlphaSortedAlbums = sortOption == LibrarySortOption.TITLE ||
                        sortOption == LibrarySortOption.ALBUM ||
                        sortOption == LibrarySortOption.ARTIST
                    val albumLeadingChars = remember(smartAlbums, sortOption) {
                        smartAlbums.map { alb ->
                            val keyStr = if (sortOption == LibrarySortOption.ARTIST) alb.artist else alb.albumTitle
                            keyStr.trim().firstOrNull() ?: '#'
                        }
                    }
                    val availableAlbumLetters = remember(albumLeadingChars) {
                        albumLeadingChars.mapTo(HashSet()) { c ->
                            if (c.isLetter()) c.uppercaseChar() else '#'
                        }
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = categoryListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("albums_lazy_column"),
                            verticalArrangement = Arrangement.spacedBy(itemSpacing),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(smartAlbums, key = { it.albumKey }) { album ->
                                AlbumRowCard(
                                    album = album,
                                    rawArtworkEnabled = rawArtworkEnabled,
                                    onClick = {
                                        onPushDetail(LibraryDetailScreen.AlbumDetail(album))
                                    }
                                )
                            }
                        }

                        if (isAlphaSortedAlbums && (libCfg == null || libCfg.showAlphabetScroller)) {
                            AlphabetScrollerOverlay(
                                listState = categoryListState,
                                itemCount = smartAlbums.size,
                                availableLetters = availableAlbumLetters,
                                letters = alphabet,
                                onLetterSelected = { char ->
                                    val targetIndex = resolveAlphabetJumpIndex(char, albumLeadingChars, alphabet)
                                    if (targetIndex >= 0) {
                                        coroutineScope.launch {
                                            categoryListState.scrollToItem(targetIndex)
                                        }
                                    }
                                },
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                }
            }

            LibraryCategory.ARTISTS -> {
                val artistsMap = remember(tracks) {
                    tracks.groupBy { it.artist }
                }
                val sortedArtists = remember(artistsMap, sortOption, isSortAscending) {
                    val keys = artistsMap.keys.toList()
                    val sorted = when (sortOption) {
                        LibrarySortOption.SAMPLE_RATE -> keys.sortedBy { name ->
                            artistsMap[name]?.maxOfOrNull { it.sampleRate } ?: 0
                        }
                        LibrarySortOption.DURATION -> keys.sortedBy { name ->
                            artistsMap[name]?.sumOf { it.durationMs } ?: 0L
                        }
                        LibrarySortOption.TRACK_NUMBER -> keys.sortedBy { name ->
                            artistsMap[name]?.size ?: 0
                        }
                        else -> keys.sortedBy { it.lowercase() }
                    }
                    if (isSortAscending) sorted else sorted.reversed()
                }
                val artistColsOverride = if (my.isActive) {
                    (libCfg?.artistGridColumns?.takeIf { it in 2..4 } ?: my.config.artwork.artistGrid.gridColumnsOverride.takeIf { it in 2..4 } ?: 0)
                } else 0
                if (sortedArtists.isEmpty()) {
                    EmptyCategoryView(text = "No artists discovered yet.")
                } else if (isGridView) {
                    LazyVerticalGrid(
                        state = categoryGridState,
                        columns = if (artistColsOverride in 2..4) GridCells.Fixed(artistColsOverride) else GridCells.Adaptive(minSize = adaptiveGridMin),
                        horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                        verticalArrangement = Arrangement.spacedBy(itemSpacing),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("artists_lazy_grid")
                    ) {
                        items(sortedArtists, key = { it }) { artistName ->
                            val artistTracks = artistsMap[artistName] ?: emptyList()
                            val representativeTrack = artistTracks.firstOrNull {
                                !it.artworkUri.isNullOrBlank() || !it.artworkDrawable.isNullOrBlank()
                            } ?: artistTracks.firstOrNull()
                            ArtistGridCard(
                                artistName = artistName,
                                trackCount = artistTracks.size,
                                representativeTrack = representativeTrack,
                                rawArtworkEnabled = rawArtworkEnabled,
                                onClick = {
                                    onPushDetail(LibraryDetailScreen.ArtistDetail(artistName, artistTracks))
                                }
                            )
                        }
                    }
                } else {
                    val isAlphaSortedArtists = sortOption == LibrarySortOption.TITLE ||
                        sortOption == LibrarySortOption.ARTIST ||
                        sortOption == LibrarySortOption.ALBUM
                    val artistLeadingChars = remember(sortedArtists) {
                        sortedArtists.map { it.trim().firstOrNull() ?: '#' }
                    }
                    val availableArtistLetters = remember(artistLeadingChars) {
                        artistLeadingChars.mapTo(HashSet()) { c ->
                            if (c.isLetter()) c.uppercaseChar() else '#'
                        }
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = categoryListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("artists_lazy_column"),
                            verticalArrangement = Arrangement.spacedBy(itemSpacing),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(sortedArtists, key = { it }) { artistName ->
                                val artistTracks = artistsMap[artistName] ?: emptyList()
                                val representativeTrack = artistTracks.firstOrNull {
                                    !it.artworkUri.isNullOrBlank() || !it.artworkDrawable.isNullOrBlank()
                                } ?: artistTracks.firstOrNull()
                                ArtistRowCard(
                                    artistName = artistName,
                                    trackCount = artistTracks.size,
                                    representativeTrack = representativeTrack,
                                    rawArtworkEnabled = rawArtworkEnabled,
                                    onClick = {
                                        onPushDetail(LibraryDetailScreen.ArtistDetail(artistName, artistTracks))
                                    }
                                )
                            }
                        }

                        if (isAlphaSortedArtists && (libCfg == null || libCfg.showAlphabetScroller)) {
                            AlphabetScrollerOverlay(
                                listState = categoryListState,
                                itemCount = sortedArtists.size,
                                availableLetters = availableArtistLetters,
                                letters = alphabet,
                                onLetterSelected = { char ->
                                    val targetIndex = resolveAlphabetJumpIndex(char, artistLeadingChars, alphabet)
                                    if (targetIndex >= 0) {
                                        coroutineScope.launch {
                                            categoryListState.scrollToItem(targetIndex)
                                        }
                                    }
                                },
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                }
            }

            LibraryCategory.PLAYLISTS -> {
                val sortedPlaylists = remember(playlists, sortOption, isSortAscending) {
                    val sorted = when (sortOption) {
                        LibrarySortOption.TRACK_NUMBER, LibrarySortOption.DURATION -> playlists.sortedBy { it.trackCount }
                        else -> playlists.sortedBy { it.name.lowercase() }
                    }
                    if (isSortAscending) sorted else sorted.reversed()
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    com.example.ui.components.SmartPlaylistsCarousel(
                        rules = smartPlaylistRules,
                        allTracks = tracks,
                        onPlaySmartPlaylist = onPlaySmartPlaylist,
                        onCreateSmartPlaylist = onCreateSmartPlaylist,
                        onDeleteSmartPlaylist = onDeleteSmartPlaylist,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    // Create Playlist Button Card
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .cinencciGlassPanel(
                                shape = RoundedCornerShape(18.dp),
                                tintAlpha = if (palette.isDark) 0.68f else 0.72f,
                                borderColor = palette.electricCyan.copy(alpha = 0.35f)
                            )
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
                                .background(palette.electricCyan),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Add Playlist",
                                tint = palette.accentOnPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Column {
                            Text(
                                text = "Create New Playlist",
                                color = palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "Organize custom audiophile collections",
                                color = palette.textSecondary,
                                fontSize = 11.5.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    if (sortedPlaylists.isEmpty()) {
                        EmptyCategoryView(text = "No playlists created yet.\nTap 'Create New Playlist' above to start a collection.")
                    } else if (isGridView) {
                        LazyVerticalGrid(
                            state = categoryGridState,
                            columns = GridCells.Adaptive(minSize = adaptiveGridMin),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(sortedPlaylists, key = { it.id }) { pl ->
                                PlaylistGridCard(
                                    title = pl.name,
                                    songCountDesc = if (pl.trackCount == 1) "1 track" else "${pl.trackCount} tracks",
                                    onDelete = { onDeletePlaylist(pl.id) },
                                    onClick = {
                                        onPushDetail(LibraryDetailScreen.PlaylistDetail(pl))
                                    }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = categoryListState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(sortedPlaylists, key = { it.id }) { pl ->
                                PlaylistRowCard(
                                    title = pl.name,
                                    songCountDesc = if (pl.trackCount == 1) "1 track" else "${pl.trackCount} tracks",
                                    isCustom = true,
                                    onDelete = { onDeletePlaylist(pl.id) },
                                    onClick = {
                                        onPushDetail(LibraryDetailScreen.PlaylistDetail(pl))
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
                            .cinencciGlassPanel(
                                shape = RoundedCornerShape(16.dp),
                                tintAlpha = if (palette.isDark) 0.68f else 0.72f,
                                borderColor = palette.electricCyan.copy(alpha = 0.35f)
                            )
                            .clickable { onScanClick() }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = palette.electricCyan,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "Select Folders to Scan",
                                    color = palette.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                                Text(
                                    text = "Select specific music directories for faster, scoped scanning",
                                    color = palette.textTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.electricCyan.copy(alpha = 0.15f))
                                .border(0.5.dp, palette.electricCyan.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "CONFIGURE",
                                color = palette.electricCyan,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    if (folders.isEmpty()) {
                        EmptyCategoryView(text = "No storage folders discovered")
                    } else if (isGridView) {
                        LazyVerticalGrid(
                            state = categoryGridState,
                            columns = GridCells.Adaptive(minSize = adaptiveGridMin),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(folders, key = { it.folderPath }) { folder ->
                                FolderGridCard(
                                    folderGroup = folder,
                                    onToggleVisibility = { onToggleFolderVisibility(folder.folderPath) },
                                    onClick = {
                                        val folderTracks = tracks.filter {
                                            it.filePath.startsWith(folder.folderPath)
                                        }
                                        onPushDetail(
                                            LibraryDetailScreen.FolderDetail(
                                                folderPath = folder.folderPath,
                                                folderName = folder.folderName,
                                                tracks = folderTracks
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = categoryListState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(folders, key = { it.folderPath }) { folder ->
                                FolderRowCard(
                                    folderGroup = folder,
                                    onToggleVisibility = { onToggleFolderVisibility(folder.folderPath) },
                                    onClick = {
                                        val folderTracks = tracks.filter {
                                            it.filePath.startsWith(folder.folderPath)
                                        }
                                        onPushDetail(
                                            LibraryDetailScreen.FolderDetail(
                                                folderPath = folder.folderPath,
                                                folderName = folder.folderName,
                                                tracks = folderTracks
                                            )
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
}

/* =========================================================================================
   CATEGORY DETAIL SCREENS (ALBUM, ARTIST, FOLDER, PLAYLIST)
   ========================================================================================= */

@Composable
fun AlbumDetailScreen(
    album: AlbumGroup,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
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
    val palette = CinencciColors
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = "ALBUM OVERVIEW",
                color = palette.electricCyan,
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
                .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Album Art 10dp subtle square corners
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.pitchBlack)
                    .border(0.5.dp, palette.glassBorder, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                com.example.data.art.CinencciArtworkImage(
                    artworkUri = album.artworkUri,
                    artworkDrawable = album.artworkDrawable,
                    track = album.tracks.firstOrNull(),
                    targetSizePx = 320,
                    rawArtworkEnabled = rawArtworkEnabled,
                    contentDescription = album.albumTitle,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                    placeholder = {
                        Icon(imageVector = Icons.Default.Album, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(40.dp))
                    }
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                CinencciMarqueeText(
                    text = album.albumTitle,
                    color = palette.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("album_detail_title")
                )
                CinencciMarqueeText(
                    text = album.artist,
                    color = palette.electricCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${album.tracks.size} tracks • ${album.totalDurationFormatted}${if (album.year != null) " • ${album.year}" else ""}",
                    color = palette.textTertiary,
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
        HorizontalDivider(color = palette.glassBorder)

        // Album Tracks list (sorted by disc and track number; multi-disc grouped under Disc 1, Disc 2, ...)
        val orderedTracks = remember(album.tracks) {
            album.tracks.sortedWith(
                compareBy<Track> { if (it.discNumber > 0) it.discNumber else 1 }
                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { it.title.lowercase() }
            )
        }
        val positiveDiscs = remember(orderedTracks) {
            orderedTracks.mapNotNull { it.discNumber.takeIf { d -> d > 0 } }.distinct()
        }
        val hasMultipleDiscs = positiveDiscs.size > 1
        val discGroups = remember(orderedTracks, hasMultipleDiscs) {
            if (!hasMultipleDiscs) emptyList()
            else orderedTracks.groupBy { if (it.discNumber > 0) it.discNumber else 1 }
                .entries
                .sortedBy { it.key }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp, top = 6.dp)
        ) {
            if (hasMultipleDiscs) {
                discGroups.forEach { (discNum, discTracks) ->
                    item(key = "disc_header_$discNum") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 4.dp)
                        ) {
                            Text(
                                text = "Disc $discNum",
                                color = palette.electricCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans,
                                letterSpacing = 0.6.sp,
                                modifier = Modifier
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("disc_section_header_$discNum")
                            )
                            HorizontalDivider(color = palette.glassBorder.copy(alpha = 0.55f))
                        }
                    }
                    items(discTracks, key = { it.id }) { track ->
                        TrackItem(
                            track = track,
                            isCurrentTrack = currentTrack?.id == track.id,
                            isPlaying = isPlaying && currentTrack?.id == track.id,
                            rawArtworkEnabled = rawArtworkEnabled,
                            onClick = { onTrackClick(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) }
                        )
                    }
                }
            } else {
                items(orderedTracks, key = { it.id }) { track ->
                    TrackItem(
                        track = track,
                        isCurrentTrack = currentTrack?.id == track.id,
                        isPlaying = isPlaying && currentTrack?.id == track.id,
                        rawArtworkEnabled = rawArtworkEnabled,
                        onClick = { onTrackClick(track) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) }
                    )
                }
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    artistName: String,
    tracks: List<Track>,
    artistAlbums: List<AlbumGroup> = emptyList(),
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    onBack: () -> Unit,
    onAlbumClick: (AlbumGroup) -> Unit = {},
    onTrackClick: (Track) -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlayNextList: () -> Unit,
    onAddToQueueList: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val durationText = formatAlbumDurationSummary(tracks.sumOf { it.durationMs })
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = "ARTIST OVERVIEW",
                color = palette.electricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val artistAvatarTrack = remember(tracks, artistAlbums) {
                    tracks.firstOrNull { !it.artworkUri.isNullOrBlank() || !it.artworkDrawable.isNullOrBlank() }
                        ?: artistAlbums.firstOrNull { !it.artworkUri.isNullOrBlank() || !it.artworkDrawable.isNullOrBlank() }?.tracks?.firstOrNull()
                        ?: tracks.firstOrNull()
                }
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.pitchBlack)
                        .border(0.75.dp, palette.glassBorder, RoundedCornerShape(10.dp))
                        .testTag("artist_detail_artwork"),
                    contentAlignment = Alignment.Center
                ) {
                    if (artistAvatarTrack != null) {
                        com.example.data.art.CinencciArtworkImage(
                            artworkUri = artistAvatarTrack.artworkUri,
                            artworkDrawable = artistAvatarTrack.artworkDrawable,
                            track = artistAvatarTrack,
                            targetSizePx = 220,
                            rawArtworkEnabled = rawArtworkEnabled,
                            contentDescription = artistName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                            placeholder = {
                                Icon(imageVector = Icons.Default.Person, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(32.dp))
                            }
                        )
                    } else {
                        Icon(imageVector = Icons.Default.Person, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(32.dp))
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    CinencciMarqueeText(
                        text = artistName,
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("artist_detail_name")
                    )
                    Text(text = "$albumCount albums • ${tracks.size} tracks • $durationText", color = palette.textSecondary, fontSize = 12.sp, fontFamily = PlusJakartaSans)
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

        if (artistAlbums.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "ALBUMS",
                color = palette.textTertiary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(artistAlbums, key = { it.albumKey }) { alb ->
                    Box(
                        modifier = Modifier
                            .width(126.dp)
                            .cinencciGlassPanel(shape = RoundedCornerShape(14.dp))
                            .clickable { onAlbumClick(alb) }
                            .padding(8.dp)
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.pitchBlack),
                                contentAlignment = Alignment.Center
                            ) {
                                com.example.data.art.CinencciArtworkImage(
                                    artworkUri = alb.artworkUri,
                                    artworkDrawable = alb.artworkDrawable,
                                    track = alb.tracks.firstOrNull(),
                                    targetSizePx = 220,
                                    rawArtworkEnabled = rawArtworkEnabled,
                                    contentDescription = alb.albumTitle,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                    placeholder = {
                                        Icon(imageVector = Icons.Default.Album, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(28.dp))
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            CinencciMarqueeText(
                                text = alb.albumTitle,
                                color = palette.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${alb.tracks.size} tracks",
                                color = palette.textTertiary,
                                fontSize = 10.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = palette.glassBorder)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp, top = 6.dp)
        ) {
            items(tracks, key = { it.id }) { track ->
                TrackItem(
                    track = track,
                    isCurrentTrack = currentTrack?.id == track.id,
                    isPlaying = isPlaying && currentTrack?.id == track.id,
                    rawArtworkEnabled = rawArtworkEnabled,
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
    rawArtworkEnabled: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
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
    val palette = CinencciColors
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = "STORAGE FOLDER",
                color = palette.electricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(imageVector = Icons.Default.Folder, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(36.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = folderName, color = palette.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    Text(text = folderPath, color = palette.textTertiary, fontSize = 11.sp, fontFamily = PlusJakartaSans, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(text = "${tracks.size} tracks", color = palette.textSecondary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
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
        HorizontalDivider(color = palette.glassBorder)

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp, top = 6.dp)
        ) {
            items(tracks, key = { it.id }) { track ->
                TrackItem(
                    track = track,
                    isCurrentTrack = currentTrack?.id == track.id,
                    isPlaying = isPlaying && currentTrack?.id == track.id,
                    rawArtworkEnabled = rawArtworkEnabled,
                    onClick = { onTrackClick(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaylistDetailScreen(
    playlist: PlaylistWithCount,
    allLibraryTracks: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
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
    val palette = CinencciColors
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
            containerColor = palette.elevatedSurface,
            contentColor = palette.textPrimary,
            dragHandle = null,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ADD TRACKS TO PLAYLIST",
                        color = palette.electricCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    IconButton(onClick = { showAddTracksSheet = false }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = palette.textSecondary)
                    }
                }

                OutlinedTextField(
                    value = pickerQuery,
                    onValueChange = { pickerQuery = it },
                    placeholder = { Text("Search library...", color = palette.textTertiary, fontFamily = PlusJakartaSans) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.secondarySurface,
                        unfocusedContainerColor = palette.secondarySurface,
                        focusedBorderColor = palette.electricCyan,
                        unfocusedBorderColor = palette.glassBorder,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )

                if (candidateTracks.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("No matching tracks to add", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(candidateTracks, key = { it.id }) { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .cinencciGlassPanel(
                                        shape = RoundedCornerShape(14.dp),
                                        tintColor = palette.secondarySurface,
                                        tintAlpha = if (palette.isDark) 0.62f else 0.72f
                                    )
                                    .clickable { onAddTrack(track.id) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = track.title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(text = "${track.artist} • ${track.format}", color = palette.textSecondary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(palette.electricCyan),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Add", tint = palette.accentOnPrimary, modifier = Modifier.size(18.dp))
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
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Text(
                    text = "PLAYLIST",
                    color = palette.electricCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )
            }

            // Add Tracks Button
            Button(
                onClick = { showAddTracksSheet = true },
                colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = palette.accentOnPrimary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Tracks", color = palette.accentOnPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        }

        // Playlist Overview Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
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
                        .background(palette.electricCyan.copy(alpha = 0.15f))
                        .border(1.dp, palette.electricCyan, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(imageVector = Icons.Default.PlaylistPlay, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(32.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(text = playlist.name, color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    Text(text = "${playlistTracks.size} tracks in playlist", color = palette.textSecondary, fontSize = 12.sp, fontFamily = PlusJakartaSans)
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
            placeholder = { Text("Filter playlist tracks...", color = palette.textTertiary, fontSize = 12.5.sp, fontFamily = PlusJakartaSans) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp)) },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = palette.elevatedSurface,
                unfocusedContainerColor = palette.elevatedSurface,
                focusedBorderColor = palette.electricCyan,
                unfocusedBorderColor = palette.glassBorder,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary
            ),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
        )

        HorizontalDivider(color = palette.glassBorder)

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
                    color = palette.textSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontFamily = PlusJakartaSans,
                    fontSize = 13.5.sp
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp, top = 6.dp)
            ) {
                itemsIndexed(filteredPlaylistTracks, key = { _, t -> t.id }) { index, track ->
                    TrackItem(
                        track = track,
                        isCurrentTrack = currentTrack?.id == track.id,
                        isPlaying = isPlaying && currentTrack?.id == track.id,
                        rawArtworkEnabled = rawArtworkEnabled,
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
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val useTwoByTwo = maxWidth < 360.dp || fontScale >= 1.3f
        if (useTwoByTwo) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
    val palette = CinencciColors
    Box(
        modifier = modifier
            .heightIn(min = 40.dp)
            .cinencciGlassPanel(
                shape = RoundedCornerShape(16.dp),
                tintColor = if (isPrimary) palette.electricCyan else palette.elevatedSurface,
                tintAlpha = if (isPrimary) 0.92f else (if (palette.isDark) 0.68f else 0.72f),
                borderColor = if (isPrimary) palette.electricCyan else palette.glassBorder
            )
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isPrimary) palette.accentOnPrimary else palette.electricCyan,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = if (isPrimary) palette.accentOnPrimary else palette.textPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun EmptyCategoryView(text: String) {
    val palette = CinencciColors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = palette.textSecondary,
            fontSize = 13.5.sp,
            fontFamily = PlusJakartaSans,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 20.sp
        )
    }
}

// Album card: 16dp card, 10dp square artwork
@Composable
private fun AlbumGridCard(
    albumTitle: String,
    artist: String,
    trackCount: Int,
    artworkDrawable: String?,
    artworkUri: String?,
    fallbackTrack: Track? = null,
    rawArtworkEnabled: Boolean = false,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = if (my.isActive) my.config.library else null
    val artStyle = if (my.isActive) my.config.artwork.albumGrid else null
    val cardMod = if (libCfg != null) {
        Modifier
            .fillMaxWidth()
            .materialYouLibraryCard(
                style = libCfg.cardStyle,
                cornerRadiusDp = libCfg.cardCornerRadiusDp,
                elevationDp = libCfg.cardElevationDp,
                customContainerArgb = libCfg.customCardContainerArgb
            )
            .clickable { onClick() }
            .padding(if (libCfg.edgeToEdgeArtwork) 0.dp else libCfg.cardPaddingDp.coerceIn(6f, 20f).dp)
            .testTag("album_grid_card_$albumTitle")
    } else {
        Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(8.dp)
            .testTag("album_grid_card_$albumTitle")
    }
    val artShape = artStyle?.toComposeShape() ?: RoundedCornerShape(10.dp)
    val artScale = artStyle?.toContentScale() ?: ContentScale.Fit
    val artPad = if (artStyle != null && !artStyle.edgeToEdge && !(libCfg?.edgeToEdgeArtwork == true)) {
        artStyle.paddingDp.coerceIn(0f, 16f).dp
    } else 0.dp
    val artShadow = artStyle?.shadowElevationDp?.coerceIn(0f, 24f)?.dp ?: 0.dp

    Box(modifier = cardMod) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .let { m -> if (artShadow > 0.dp) m.shadow(artShadow, artShape) else m }
                    .clip(artShape)
                    .background(artStyle?.containerBgArgb?.let { Color(it) } ?: if (my.isActive) scheme.surfaceContainerHighest else palette.pitchBlack)
                    .border(0.5.dp, if (my.isActive) scheme.outlineVariant else palette.glassBorder, artShape)
                    .padding(artPad),
                contentAlignment = Alignment.Center
            ) {
                com.example.data.art.CinencciArtworkImage(
                    artworkUri = artworkUri,
                    artworkDrawable = artworkDrawable,
                    track = fallbackTrack,
                    targetSizePx = 300,
                    rawArtworkEnabled = rawArtworkEnabled,
                    contentDescription = albumTitle,
                    contentScale = artScale,
                    modifier = Modifier.fillMaxSize().let { m -> if (artPad > 0.dp) m.clip(artShape) else m },
                    placeholder = {
                        Icon(
                            imageVector = Icons.Default.Album,
                            contentDescription = null,
                            tint = if (my.isActive) scheme.primary else palette.electricCyan,
                            modifier = Modifier.size(42.dp)
                        )
                    }
                )
            }

            Column(modifier = if (libCfg?.edgeToEdgeArtwork == true) Modifier.padding(10.dp) else Modifier) {
                Spacer(modifier = Modifier.height(8.dp))

                if (libCfg == null || libCfg.showTrackAlbum) {
                    CinencciMarqueeText(
                        text = albumTitle,
                        color = if (my.isActive) scheme.onSurface else palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        typographyRole = TypographyRole.ALBUM_NAMES
                    )
                }

                if (libCfg == null || libCfg.showTrackArtist) {
                    CinencciMarqueeText(
                        text = artist,
                        color = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary,
                        fontSize = 11.5.sp,
                        typographyRole = TypographyRole.ARTIST_NAMES
                    )
                }

                Text(
                    text = "$trackCount tracks",
                    color = if (my.isActive) scheme.onSurfaceVariant.copy(alpha = 0.78f) else palette.textTertiary,
                    fontSize = 10.sp,
                    fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
                )
            }
        }
    }
}

// Artist Card: rounded square artwork matching Cinencci square album presentation
@Composable
private fun ArtistRowCard(
    artistName: String,
    trackCount: Int,
    representativeTrack: Track? = null,
    rawArtworkEnabled: Boolean = false,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = if (my.isActive) my.config.library else null
    val artStyle = if (my.isActive) my.config.artwork.artistGrid else null
    val artShape = artStyle?.toComposeShape() ?: RoundedCornerShape(10.dp)
    val artSize = (54f * (artStyle?.sizeScale?.coerceIn(0.75f, 1.30f) ?: 1f)).dp
    val vPad = libCfg?.density?.verticalPadDp?.dp ?: 10.dp
    val hPad = libCfg?.cardPaddingDp?.coerceIn(6f, 20f)?.dp ?: 12.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { m ->
                if (libCfg != null) {
                    m.materialYouLibraryCard(libCfg.cardStyle, libCfg.cardCornerRadiusDp, libCfg.cardElevationDp, libCfg.customCardContainerArgb)
                } else {
                    m.cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
                }
            }
            .clickable { onClick() }
            .padding(horizontal = hPad, vertical = vPad)
            .testTag("artist_row_card_$artistName"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(artSize)
                .clip(artShape)
                .background(artStyle?.containerBgArgb?.let { Color(it) } ?: if (my.isActive) scheme.surfaceContainerHighest else palette.pitchBlack)
                .border(0.5.dp, if (my.isActive) scheme.outlineVariant else palette.glassBorder, artShape)
                .testTag("artist_row_artwork_$artistName"),
            contentAlignment = Alignment.Center
        ) {
            if (representativeTrack != null) {
                com.example.data.art.CinencciArtworkImage(
                    artworkUri = representativeTrack.artworkUri,
                    artworkDrawable = representativeTrack.artworkDrawable,
                    track = representativeTrack,
                    targetSizePx = 160,
                    rawArtworkEnabled = rawArtworkEnabled,
                    contentDescription = artistName,
                    contentScale = artStyle?.toContentScale() ?: ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                    placeholder = {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = if (my.isActive) scheme.primary else palette.electricCyan,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = if (my.isActive) scheme.primary else palette.electricCyan,
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            CinencciMarqueeText(
                text = artistName,
                color = if (my.isActive) scheme.onSurface else palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                typographyRole = TypographyRole.ARTIST_NAMES
            )
            Text(
                text = "$trackCount tracks",
                color = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary,
                fontSize = 11.5.sp,
                fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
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
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.interactiveSurface)
                .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlaylistPlay,
                contentDescription = null,
                tint = palette.electricCyan,
                modifier = Modifier.size(26.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = songCountDesc,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                fontFamily = PlusJakartaSans
            )
        }

        if (isCustom && onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete Playlist",
                    tint = palette.textTertiary,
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
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
            .clickable(enabled = !folderGroup.isHidden) { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.interactiveSurface)
                .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = if (folderGroup.isHidden) palette.textDisabled else palette.electricCyan,
                modifier = Modifier.size(24.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folderGroup.folderName,
                color = if (folderGroup.isHidden) palette.textDisabled else palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${folderGroup.trackCount} tracks • ${folderGroup.folderPath}",
                color = palette.textTertiary,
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
                tint = if (folderGroup.isHidden) palette.errorRed else palette.electricCyan,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun TrackGridCard(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean = false,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = if (my.isActive) my.config.library else null
    val artStyle = if (my.isActive) my.config.artwork.trackList else null
    val artShape = artStyle?.toComposeShape() ?: RoundedCornerShape(10.dp)
    val artScale = artStyle?.toContentScale() ?: ContentScale.Fit

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .let { m ->
                if (libCfg != null) {
                    m.materialYouLibraryCard(
                        style = libCfg.cardStyle,
                        cornerRadiusDp = libCfg.cardCornerRadiusDp,
                        elevationDp = libCfg.cardElevationDp,
                        customContainerArgb = if (isCurrentTrack) null else libCfg.customCardContainerArgb
                    ).let { styled ->
                        if (isCurrentTrack) styled.background(scheme.primaryContainer.copy(alpha = 0.55f)) else styled
                    }
                } else {
                    m.cinencciGlassPanel(
                        shape = RoundedCornerShape(16.dp),
                        tintColor = if (isCurrentTrack) palette.electricCyan else palette.elevatedSurface,
                        tintAlpha = if (isCurrentTrack) 0.14f else (if (palette.isDark) 0.70f else 0.72f),
                        borderColor = if (isCurrentTrack) palette.electricCyan else palette.glassBorder
                    )
                }
            }
            .clickable { onClick() }
            .padding(if (libCfg?.edgeToEdgeArtwork == true) 0.dp else (libCfg?.cardPaddingDp?.coerceIn(6f, 20f)?.dp ?: 8.dp))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(artShape)
                    .background(artStyle?.containerBgArgb?.let { Color(it) } ?: if (my.isActive) scheme.surfaceContainerHighest else palette.pitchBlack)
                    .border(0.5.dp, if (my.isActive) scheme.outlineVariant else palette.glassBorder, artShape),
                contentAlignment = Alignment.Center
            ) {
                com.example.data.art.CinencciArtworkImage(
                    artworkUri = track.artworkUri,
                    artworkDrawable = track.artworkDrawable,
                    track = track,
                    targetSizePx = 280,
                    rawArtworkEnabled = rawArtworkEnabled,
                    contentDescription = track.title,
                    contentScale = artScale,
                    modifier = Modifier.fillMaxSize(),
                    placeholder = {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = if (my.isActive) scheme.primary else palette.electricCyan,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                )
            }
            Column(modifier = if (libCfg?.edgeToEdgeArtwork == true) Modifier.padding(10.dp) else Modifier) {
                Spacer(modifier = Modifier.height(8.dp))
                if (libCfg == null || libCfg.showTrackTitle) {
                    CinencciMarqueeText(
                        text = track.title,
                        color = if (isCurrentTrack) (if (my.isActive) scheme.primary else palette.electricCyan) else (if (my.isActive) scheme.onSurface else palette.textPrimary),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        typographyRole = TypographyRole.TRACK_TITLES
                    )
                }
                if (libCfg == null || libCfg.showTrackArtist) {
                    CinencciMarqueeText(
                        text = track.artist,
                        color = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary,
                        fontSize = 11.sp,
                        typographyRole = TypographyRole.ARTIST_NAMES
                    )
                }
                val metaParts = buildList {
                    if (libCfg == null || (libCfg.showBitDepth || libCfg.showSampleRate)) {
                        val b = if (libCfg == null || libCfg.showBitDepth) "${track.bitDepth}bit" else null
                        val s = if (libCfg == null || libCfg.showSampleRate) "${track.sampleRate / 1000}kHz" else null
                        val combined = listOfNotNull(b, s).joinToString("/")
                        if (combined.isNotEmpty()) add(combined)
                    }
                    if (libCfg == null || libCfg.showDuration) add(track.durationFormatted)
                    if (isPlaying) add("PLAYING")
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" • "),
                        color = if (track.isHiRes) (if (my.isActive) scheme.tertiary else palette.bitPerfectEmerald) else (if (my.isActive) scheme.onSurfaceVariant.copy(alpha = 0.78f) else palette.textTertiary),
                        fontSize = 10.sp,
                        fontFamily = my.fontFamilyFor(TypographyRole.METADATA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumRowCard(
    album: AlbumGroup,
    rawArtworkEnabled: Boolean = false,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = if (my.isActive) my.config.library else null
    val artStyle = if (my.isActive) my.config.artwork.albumGrid else null
    val artShape = artStyle?.toComposeShape() ?: RoundedCornerShape(10.dp)
    val artSize = (56f * (artStyle?.sizeScale?.coerceIn(0.75f, 1.30f) ?: 1f)).dp
    val vPad = libCfg?.density?.verticalPadDp?.dp ?: 10.dp
    val hPad = libCfg?.cardPaddingDp?.coerceIn(6f, 20f)?.dp ?: 12.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .let { m ->
                if (libCfg != null) {
                    m.materialYouLibraryCard(libCfg.cardStyle, libCfg.cardCornerRadiusDp, libCfg.cardElevationDp, libCfg.customCardContainerArgb)
                } else {
                    m.cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
                }
            }
            .clickable { onClick() }
            .padding(horizontal = hPad, vertical = vPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(artSize)
                .clip(artShape)
                .background(artStyle?.containerBgArgb?.let { Color(it) } ?: if (my.isActive) scheme.surfaceContainerHighest else palette.pitchBlack)
                .border(0.5.dp, if (my.isActive) scheme.outlineVariant else palette.glassBorder, artShape),
            contentAlignment = Alignment.Center
        ) {
            com.example.data.art.CinencciArtworkImage(
                artworkUri = album.artworkUri,
                artworkDrawable = album.artworkDrawable,
                track = album.tracks.firstOrNull(),
                targetSizePx = 180,
                rawArtworkEnabled = rawArtworkEnabled,
                contentDescription = album.albumTitle,
                contentScale = artStyle?.toContentScale() ?: ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                placeholder = {
                    Icon(imageVector = Icons.Default.Album, contentDescription = null, tint = if (my.isActive) scheme.primary else palette.electricCyan, modifier = Modifier.size(26.dp))
                }
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            if (libCfg == null || libCfg.showTrackAlbum) {
                CinencciMarqueeText(
                    text = album.albumTitle,
                    color = if (my.isActive) scheme.onSurface else palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    typographyRole = TypographyRole.ALBUM_NAMES
                )
            }
            if (libCfg == null || libCfg.showTrackArtist) {
                CinencciMarqueeText(
                    text = album.artist,
                    color = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary,
                    fontSize = 12.sp,
                    typographyRole = TypographyRole.ARTIST_NAMES
                )
            }
            Text(
                text = "${album.tracks.size} tracks • ${album.totalDurationFormatted}",
                color = if (my.isActive) scheme.onSurfaceVariant.copy(alpha = 0.78f) else palette.textTertiary,
                fontSize = 10.5.sp,
                fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
            )
        }
    }
}

@Composable
private fun ArtistGridCard(
    artistName: String,
    trackCount: Int,
    representativeTrack: Track? = null,
    rawArtworkEnabled: Boolean = false,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = if (my.isActive) my.config.library else null
    val artStyle = if (my.isActive) my.config.artwork.artistGrid else null
    val artShape = artStyle?.toComposeShape() ?: RoundedCornerShape(10.dp)
    val artScale = artStyle?.toContentScale() ?: ContentScale.Fit
    val artShadow = artStyle?.shadowElevationDp?.coerceIn(0f, 24f)?.dp ?: 0.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .let { m ->
                if (libCfg != null) {
                    m.materialYouLibraryCard(libCfg.cardStyle, libCfg.cardCornerRadiusDp, libCfg.cardElevationDp, libCfg.customCardContainerArgb)
                } else {
                    m.cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
                }
            }
            .clickable { onClick() }
            .padding(if (libCfg?.edgeToEdgeArtwork == true) 0.dp else (libCfg?.cardPaddingDp?.coerceIn(6f, 20f)?.dp ?: 8.dp))
            .testTag("artist_grid_card_$artistName"),
        horizontalAlignment = Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .let { m -> if (artShadow > 0.dp) m.shadow(artShadow, artShape) else m }
                .clip(artShape)
                .background(artStyle?.containerBgArgb?.let { Color(it) } ?: if (my.isActive) scheme.surfaceContainerHighest else palette.pitchBlack)
                .border(0.5.dp, if (my.isActive) scheme.outlineVariant else palette.glassBorder, artShape)
                .testTag("artist_grid_artwork_$artistName"),
            contentAlignment = Alignment.Center
        ) {
            if (representativeTrack != null) {
                com.example.data.art.CinencciArtworkImage(
                    artworkUri = representativeTrack.artworkUri,
                    artworkDrawable = representativeTrack.artworkDrawable,
                    track = representativeTrack,
                    targetSizePx = 300,
                    rawArtworkEnabled = rawArtworkEnabled,
                    contentDescription = artistName,
                    contentScale = artScale,
                    modifier = Modifier.fillMaxSize(),
                    placeholder = {
                        Icon(imageVector = Icons.Default.Person, contentDescription = null, tint = if (my.isActive) scheme.primary else palette.electricCyan, modifier = Modifier.size(40.dp))
                    }
                )
            } else {
                Icon(imageVector = Icons.Default.Person, contentDescription = null, tint = if (my.isActive) scheme.primary else palette.electricCyan, modifier = Modifier.size(40.dp))
            }
        }
        Column(modifier = if (libCfg?.edgeToEdgeArtwork == true) Modifier.padding(10.dp) else Modifier) {
            Spacer(modifier = Modifier.height(8.dp))
            CinencciMarqueeText(
                text = artistName,
                color = if (my.isActive) scheme.onSurface else palette.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                typographyRole = TypographyRole.ARTIST_NAMES
            )
            Text(
                text = "$trackCount tracks",
                color = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary,
                fontSize = 11.sp,
                fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
            )
        }
    }
}

@Composable
private fun PlaylistGridCard(
    title: String,
    songCountDesc: String,
    onDelete: () -> Unit,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.interactiveSurface)
                    .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = Icons.Default.PlaylistPlay, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(24.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                Icon(imageVector = Icons.Default.DeleteOutline, contentDescription = "Delete Playlist", tint = palette.textTertiary, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = songCountDesc,
            color = palette.textSecondary,
            fontSize = 11.sp,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun FolderGridCard(
    folderGroup: FolderGroup,
    onToggleVisibility: () -> Unit,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
            .clickable(enabled = !folderGroup.isHidden) { onClick() }
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.interactiveSurface)
                    .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = if (folderGroup.isHidden) palette.textDisabled else palette.electricCyan,
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(onClick = onToggleVisibility, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = if (folderGroup.isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (folderGroup.isHidden) "Show folder" else "Hide folder",
                    tint = if (folderGroup.isHidden) palette.errorRed else palette.electricCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = folderGroup.folderName,
            color = if (folderGroup.isHidden) palette.textDisabled else palette.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${folderGroup.trackCount} tracks",
            color = palette.textTertiary,
            fontSize = 11.sp,
            fontFamily = PlusJakartaSans
        )
    }
}
