package com.example.ui.screens.librarymy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.PlaylistWithCount
import com.example.data.model.Track
import com.example.ui.LibraryFilter
import com.example.ui.LibrarySortOption
import com.example.ui.screens.AlbumGroup
import com.example.ui.screens.FolderGroup
import com.example.ui.screens.LibraryCategory
import com.example.ui.screens.LibraryDetailScreen
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.LibraryDestination
import com.example.ui.theme.materialyou.LibraryNavBarStyle
import com.example.ui.theme.materialyou.LibraryTypographyRole
import com.example.ui.theme.materialyou.defaultLibraryCategoryOrder

@Composable
fun MaterialYouLibraryExperience(
    tracks: List<Track>,
    smartAlbums: List<AlbumGroup>,
    folders: List<FolderGroup>,
    playlists: List<PlaylistWithCount>,
    recentTrackIds: List<Long>,
    recentSearchQueries: List<String>,
    currentTrack: Track?,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean,
    searchQuery: String,
    sortOption: LibrarySortOption,
    isSortAscending: Boolean,
    libraryFilter: LibraryFilter,
    categoryGridLayouts: Map<LibraryCategory, Boolean>,
    getCategoryListState: ((LibraryCategory) -> LazyListState)?,
    getCategoryGridState: ((LibraryCategory) -> LazyGridState)?,
    onSearchChange: (String) -> Unit,
    onRecordSearchQuery: (String) -> Unit,
    onClearSearchHistory: () -> Unit,
    onSortOptionChange: (LibrarySortOption) -> Unit,
    onToggleSortDirection: () -> Unit,
    onLibraryFilterChange: (LibraryFilter) -> Unit,
    onToggleCategoryLayout: (LibraryCategory) -> Unit,
    onPushDetail: (LibraryDetailScreen) -> Unit,
    onToggleFormatFilterClick: () -> Unit,
    onToggleFolderVisibility: (String) -> Unit,
    onTrackClick: (Track) -> Unit,
    onPlayTrackList: (List<Track>, Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onScanClick: () -> Unit,
    onOpenLibraryStudio: () -> Unit,
    smartPlaylistRules: List<com.example.data.model.SmartPlaylistRule> = emptyList(),
    onPlaySmartPlaylist: (com.example.data.model.SmartPlaylistRule, List<Track>) -> Unit = { _, _ -> },
    onCreateSmartPlaylist: (com.example.data.model.SmartPlaylistRule) -> Unit = {},
    onDeleteSmartPlaylist: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val libCfg = my.config.library

    var activeDestination by rememberSaveable { mutableStateOf(libCfg.defaultDestination) }
    var lastStudioDefault by rememberSaveable { mutableStateOf(libCfg.defaultDestination) }
    LaunchedEffect(libCfg.defaultDestination) {
        if (libCfg.defaultDestination != lastStudioDefault) {
            lastStudioDefault = libCfg.defaultDestination
            activeDestination = libCfg.defaultDestination
        }
    }

    var selectedGenreName by rememberSaveable { mutableStateOf<String?>(null) }
    var drawerExpanded by rememberSaveable { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    val orderedDestinations = remember(libCfg.categoryOrder) {
        val unique = libCfg.categoryOrder.distinct()
        val missing = defaultLibraryCategoryOrder().filter { !unique.contains(it) }
        unique + missing
    }

    val artists = remember(tracks) { groupArtistsFromTracks(tracks) }
    val genres = remember(tracks) { groupGenresFromTracks(tracks) }
    val recentTracks = remember(tracks, recentTrackIds, currentTrack) {
        resolveRecentlyPlayedTracks(tracks, recentTrackIds, currentTrack)
    }

    val fallbackHomeListState = rememberLazyListState()
    val fallbackTracksListState = rememberLazyListState()
    val fallbackTracksGridState = rememberLazyGridState()
    val fallbackAlbumsListState = rememberLazyListState()
    val fallbackAlbumsGridState = rememberLazyGridState()
    val fallbackArtistsListState = rememberLazyListState()
    val fallbackArtistsGridState = rememberLazyGridState()

    val openGenre: (GenreGroup) -> Unit = { genre ->
        selectedGenreName = genre.name
        activeDestination = LibraryDestination.GENRES
    }

    val activeMappedCategory: LibraryCategory? = when (activeDestination) {
        LibraryDestination.TRACKS -> LibraryCategory.TRACKS
        LibraryDestination.ALBUMS -> LibraryCategory.ALBUMS
        LibraryDestination.ARTISTS -> LibraryCategory.ARTISTS
        else -> null
    }
    val isCurrentGrid = activeMappedCategory?.let {
        categoryGridLayouts[it] ?: (it == LibraryCategory.ALBUMS)
    } ?: false

    val hasBottomMiniPlayerPadding = if (currentTrack != null) 152f else 92f

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("material_you_library_root")
    ) {
        val isTabletWidth = maxWidth >= 660.dp
        val showSideRail = libCfg.navBarStyle == LibraryNavBarStyle.VERTICAL_SIDE_RAIL

        val mainColumn: @Composable (Modifier) -> Unit = { colMod ->
            Column(modifier = colMod.fillMaxSize()) {
                // Header row with Archetype badge, active title, search shortcut & Library Studio trigger
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (libCfg.navBarStyle == LibraryNavBarStyle.COLLAPSIBLE_DRAWER) {
                        IconButton(
                            onClick = { drawerExpanded = !drawerExpanded },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("my_library_drawer_toggle")
                        ) {
                            Icon(Icons.Default.Menu, contentDescription = "Toggle Library Navigation Drawer")
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${libCfg.archetype.label.uppercase()} LIBRARY",
                            style = my.libraryRoleStyle(LibraryTypographyRole.BADGES_TAGS, 10f, baseLetterSpacingSp = 1.2f),
                            color = scheme.primary
                        )
                        Text(
                            text = activeDestination.label,
                            style = my.libraryRoleStyle(LibraryTypographyRole.SCREEN_HEADER, 24f),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (libCfg.showSearchBar && activeDestination != LibraryDestination.SEARCH) {
                        IconButton(
                            onClick = { activeDestination = LibraryDestination.SEARCH },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("my_library_quick_search_btn")
                        ) {
                            Icon(Icons.Default.Search, contentDescription = "Open Search", tint = scheme.onSurfaceVariant)
                        }
                    }

                    Surface(
                        onClick = onOpenLibraryStudio,
                        shape = RoundedCornerShape(999.dp),
                        color = scheme.secondaryContainer,
                        contentColor = scheme.onSecondaryContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("library_open_studio_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Studio",
                                style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 12f)
                            )
                        }
                    }
                }

                if (libCfg.navBarStyle == LibraryNavBarStyle.COLLAPSIBLE_DRAWER) {
                    AnimatedVisibility(visible = drawerExpanded) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(scheme.surfaceContainerHigh)
                                .horizontalScroll(rememberScrollState())
                                .padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            orderedDestinations.forEach { dest ->
                                MyNavDestinationChip(
                                    destination = dest,
                                    selected = activeDestination == dest,
                                    onClick = {
                                        activeDestination = dest
                                        selectedGenreName = null
                                        drawerExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                // Top Navigation Chrome when configured
                if (libCfg.showCategoryTabs &&
                    (libCfg.navBarStyle == LibraryNavBarStyle.FLOATING_CAPSULE ||
                        libCfg.navBarStyle == LibraryNavBarStyle.TOP_SEGMENTED ||
                        libCfg.navBarStyle == LibraryNavBarStyle.SCROLLABLE_CHIPS)
                ) {
                    MyTopNavigationBar(
                        style = libCfg.navBarStyle,
                        destinations = orderedDestinations,
                        selected = activeDestination,
                        onSelect = {
                            activeDestination = it
                            selectedGenreName = null
                        }
                    )
                }

                // Quick filter / sort / layout bar
                if ((libCfg.showQuickFilterChips || libCfg.showSortFilterControls) &&
                    activeDestination != LibraryDestination.SEARCH
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (libCfg.showQuickFilterChips) {
                            MyQuickUtilityChip(
                                label = if (libraryFilter == LibraryFilter.HI_RES_ONLY) "Hi-Res Only ✓" else "All Quality",
                                active = libraryFilter == LibraryFilter.HI_RES_ONLY,
                                onClick = {
                                    onLibraryFilterChange(
                                        if (libraryFilter == LibraryFilter.HI_RES_ONLY) LibraryFilter.ALL
                                        else LibraryFilter.HI_RES_ONLY
                                    )
                                },
                                testTag = "my_filter_hires_chip"
                            )
                            MyQuickUtilityChip(
                                label = "Formats",
                                active = false,
                                icon = Icons.Default.FilterList,
                                onClick = onToggleFormatFilterClick,
                                testTag = "my_filter_formats_chip"
                            )
                        }
                        if (libCfg.showSortFilterControls) {
                            Box {
                                MyQuickUtilityChip(
                                    label = "Sort: ${sortOption.label} ${if (isSortAscending) "↑" else "↓"}",
                                    active = false,
                                    icon = Icons.Default.Sort,
                                    onClick = { showSortMenu = true },
                                    testTag = "my_sort_chip"
                                )
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false }
                                ) {
                                    LibrarySortOption.entries.forEach { opt ->
                                        DropdownMenuItem(
                                            text = { Text(opt.label) },
                                            onClick = {
                                                onSortOptionChange(opt)
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(if (isSortAscending) "Switch to Descending" else "Switch to Ascending") },
                                        onClick = {
                                            onToggleSortDirection()
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }
                        }
                        if (libCfg.showLayoutSwitch && activeMappedCategory != null) {
                            MyQuickUtilityChip(
                                label = if (isCurrentGrid) "Grid" else "List",
                                active = isCurrentGrid,
                                icon = if (isCurrentGrid) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                                onClick = { onToggleCategoryLayout(activeMappedCategory) },
                                testTag = "my_layout_switch_chip"
                            )
                        }
                    }
                }

                // Main Content Area
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeDestination) {
                        LibraryDestination.HOME -> MaterialYouLibraryHomeFeed(
                            tracks = tracks,
                            smartAlbums = smartAlbums,
                            artists = artists,
                            playlists = playlists,
                            genres = genres,
                            folders = folders,
                            recentTracks = recentTracks,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            rawArtworkEnabled = rawArtworkEnabled,
                            listState = fallbackHomeListState,
                            bottomPaddingDp = hasBottomMiniPlayerPadding,
                            onNavigateDestination = {
                                activeDestination = it
                                selectedGenreName = null
                            },
                            onTrackClick = onTrackClick,
                            onPlayTrackList = onPlayTrackList,
                            onOpenAlbum = { onPushDetail(LibraryDetailScreen.AlbumDetail(it)) },
                            onOpenArtist = { onPushDetail(LibraryDetailScreen.ArtistDetail(it.name, it.tracks)) },
                            onOpenPlaylist = { onPushDetail(LibraryDetailScreen.PlaylistDetail(it)) },
                            onOpenFolder = { fld ->
                                val fldTracks = tracks.filter { it.filePath.startsWith(fld.folderPath) }
                                onPushDetail(LibraryDetailScreen.FolderDetail(fld.folderPath, fld.folderName, fldTracks))
                            },
                            onOpenGenre = openGenre,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onScanClick = onScanClick
                        )
                        LibraryDestination.TRACKS -> MyTracksCollectionView(
                            tracks = tracks,
                            isGrid = isCurrentGrid,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            rawArtworkEnabled = rawArtworkEnabled,
                            listState = getCategoryListState?.invoke(LibraryCategory.TRACKS) ?: fallbackTracksListState,
                            gridState = getCategoryGridState?.invoke(LibraryCategory.TRACKS) ?: fallbackTracksGridState,
                            bottomPaddingDp = hasBottomMiniPlayerPadding,
                            onTrackClick = onTrackClick,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue
                        )
                        LibraryDestination.ALBUMS -> MyAlbumsCollectionView(
                            albums = smartAlbums,
                            isGrid = isCurrentGrid,
                            rawArtworkEnabled = rawArtworkEnabled,
                            listState = getCategoryListState?.invoke(LibraryCategory.ALBUMS) ?: fallbackAlbumsListState,
                            gridState = getCategoryGridState?.invoke(LibraryCategory.ALBUMS) ?: fallbackAlbumsGridState,
                            bottomPaddingDp = hasBottomMiniPlayerPadding,
                            onOpenAlbum = { onPushDetail(LibraryDetailScreen.AlbumDetail(it)) }
                        )
                        LibraryDestination.ARTISTS -> MyArtistsCollectionView(
                            artists = artists,
                            isGrid = isCurrentGrid,
                            rawArtworkEnabled = rawArtworkEnabled,
                            listState = getCategoryListState?.invoke(LibraryCategory.ARTISTS) ?: fallbackArtistsListState,
                            gridState = getCategoryGridState?.invoke(LibraryCategory.ARTISTS) ?: fallbackArtistsGridState,
                            bottomPaddingDp = hasBottomMiniPlayerPadding,
                            onOpenArtist = { onPushDetail(LibraryDetailScreen.ArtistDetail(it.name, it.tracks)) }
                        )
                        LibraryDestination.PLAYLISTS -> MyPlaylistsCollectionView(
                            playlists = playlists,
                            bottomPaddingDp = hasBottomMiniPlayerPadding,
                            onCreatePlaylistClick = onCreatePlaylistClick,
                            onOpenPlaylist = { onPushDetail(LibraryDetailScreen.PlaylistDetail(it)) },
                            onDeletePlaylist = onDeletePlaylist,
                            smartPlaylistRules = smartPlaylistRules,
                            allTracks = tracks,
                            onPlaySmartPlaylist = onPlaySmartPlaylist,
                            onCreateSmartPlaylist = onCreateSmartPlaylist,
                            onDeleteSmartPlaylist = onDeleteSmartPlaylist
                        )
                        LibraryDestination.GENRES -> MyGenresCollectionView(
                            genres = genres,
                            selectedGenreName = selectedGenreName,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            rawArtworkEnabled = rawArtworkEnabled,
                            bottomPaddingDp = hasBottomMiniPlayerPadding,
                            onSelectGenre = { selectedGenreName = it },
                            onPlayTrackList = onPlayTrackList,
                            onTrackClick = onTrackClick,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue
                        )
                        LibraryDestination.FOLDERS -> MyFoldersCollectionView(
                            folders = folders,
                            bottomPaddingDp = hasBottomMiniPlayerPadding,
                            onOpenFolder = { fld ->
                                val fldTracks = tracks.filter { it.filePath.startsWith(fld.folderPath) }
                                onPushDetail(LibraryDetailScreen.FolderDetail(fld.folderPath, fld.folderName, fldTracks))
                            },
                            onToggleFolderVisibility = onToggleFolderVisibility
                        )
                        LibraryDestination.SEARCH -> MySearchDestinationView(
                            query = searchQuery,
                            tracks = tracks,
                            albums = smartAlbums,
                            artists = artists,
                            genres = genres,
                            recentQueries = recentSearchQueries,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            rawArtworkEnabled = rawArtworkEnabled,
                            bottomPaddingDp = hasBottomMiniPlayerPadding,
                            onQueryChange = onSearchChange,
                            onRecordQuery = onRecordSearchQuery,
                            onClearHistory = onClearSearchHistory,
                            onTrackClick = onTrackClick,
                            onOpenAlbum = { onPushDetail(LibraryDetailScreen.AlbumDetail(it)) },
                            onOpenArtist = { onPushDetail(LibraryDetailScreen.ArtistDetail(it.name, it.tracks)) },
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue
                        )
                    }

                    // Bottom bar navigation when configured
                    if (libCfg.showCategoryTabs && libCfg.navBarStyle == LibraryNavBarStyle.BOTTOM_BAR) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            MyTopNavigationBar(
                                style = LibraryNavBarStyle.FLOATING_CAPSULE,
                                destinations = orderedDestinations,
                                selected = activeDestination,
                                onSelect = {
                                    activeDestination = it
                                    selectedGenreName = null
                                }
                            )
                        }
                    }

                    // Play All FAB
                    if (libCfg.showPlayAllFab && tracks.isNotEmpty() && activeDestination != LibraryDestination.SEARCH) {
                        val bottomFabOffset = if (libCfg.navBarStyle == LibraryNavBarStyle.BOTTOM_BAR) 76.dp else 14.dp
                        ExtendedFloatingActionButton(
                            onClick = { onPlayTrackList(tracks, 0) },
                            icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                            text = { Text("Play All", style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 13f)) },
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer,
                            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 16.dp, bottom = bottomFabOffset)
                                .testTag("my_library_play_all_fab")
                        )
                    }
                }
            }
        }

        if (showSideRail && libCfg.showCategoryTabs) {
            Row(modifier = Modifier.fillMaxSize()) {
                MyVerticalLibraryRail(
                    destinations = orderedDestinations,
                    selected = activeDestination,
                    compactWidth = !isTabletWidth,
                    onSelect = {
                        activeDestination = it
                        selectedGenreName = null
                    }
                )
                mainColumn(Modifier.weight(1f))
            }
        } else {
            mainColumn(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun MyTopNavigationBar(
    style: LibraryNavBarStyle,
    destinations: List<LibraryDestination>,
    selected: LibraryDestination,
    onSelect: (LibraryDestination) -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val outerShape = when (style) {
        LibraryNavBarStyle.FLOATING_CAPSULE -> CircleShape
        LibraryNavBarStyle.TOP_SEGMENTED -> RoundedCornerShape(16.dp)
        else -> RoundedCornerShape(12.dp)
    }
    val containerModifier = when (style) {
        LibraryNavBarStyle.FLOATING_CAPSULE -> Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .shadow(4.dp, outerShape, clip = false)
            .clip(outerShape)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.94f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), outerShape)
            .padding(horizontal = 6.dp, vertical = 5.dp)
        LibraryNavBarStyle.TOP_SEGMENTED -> Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(outerShape)
            .background(scheme.surfaceContainer)
            .padding(4.dp)
        else -> Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
    }

    Row(
        modifier = containerModifier
            .horizontalScroll(rememberScrollState())
            .testTag("my_library_nav_${style.name.lowercase()}"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        destinations.forEach { dest ->
            MyNavDestinationChip(
                destination = dest,
                selected = selected == dest,
                onClick = { onSelect(dest) }
            )
        }
    }
}

@Composable
private fun MyVerticalLibraryRail(
    destinations: List<LibraryDestination>,
    selected: LibraryDestination,
    compactWidth: Boolean,
    onSelect: (LibraryDestination) -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .width(if (compactWidth) 68.dp else 88.dp)
            .fillMaxHeight()
            .background(scheme.surfaceContainerLow)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 10.dp, horizontal = 4.dp)
            .testTag("my_library_nav_vertical_side_rail"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        destinations.forEach { dest ->
            val active = selected == dest
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (active) scheme.secondaryContainer else scheme.surfaceContainerLow)
                    .clickable { onSelect(dest) }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .testTag("my_nav_dest_${dest.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = iconForDestination(dest),
                    contentDescription = dest.label,
                    tint = if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = dest.label,
                    style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 10f),
                    color = if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MyNavDestinationChip(
    destination: LibraryDestination,
    selected: Boolean,
    onClick: () -> Unit
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .heightIn(min = 42.dp)
            .clip(CircleShape)
            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerLow.copy(alpha = 0.6f))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag("my_nav_dest_${destination.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = iconForDestination(destination),
            contentDescription = destination.label,
            tint = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = destination.label,
            style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 12f),
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun MyQuickUtilityChip(
    label: String,
    active: Boolean,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    testTag: String
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) scheme.primaryContainer else scheme.surfaceContainer)
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = label,
            style = my.libraryRoleStyle(LibraryTypographyRole.BADGES_TAGS, 11.5f),
            color = if (active) scheme.onPrimaryContainer else scheme.onSurface
        )
    }
}

private fun iconForDestination(dest: LibraryDestination): ImageVector = when (dest) {
    LibraryDestination.HOME -> Icons.Default.Home
    LibraryDestination.TRACKS -> Icons.Default.MusicNote
    LibraryDestination.ALBUMS -> Icons.Default.Album
    LibraryDestination.ARTISTS -> Icons.Default.Person
    LibraryDestination.PLAYLISTS -> Icons.Default.PlaylistPlay
    LibraryDestination.GENRES -> Icons.Default.GraphicEq
    LibraryDestination.FOLDERS -> Icons.Default.Folder
    LibraryDestination.SEARCH -> Icons.Default.Search
}
