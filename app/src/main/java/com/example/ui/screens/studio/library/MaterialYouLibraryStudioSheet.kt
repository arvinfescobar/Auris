package com.example.ui.screens.studio.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.example.data.model.Track
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.LibraryNavBarStyle
import com.example.ui.theme.materialyou.LibraryTypographyRole
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouLibraryConfig
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.materialYouLibraryCard

@Composable
fun MaterialYouLibraryStudioSheet(
    activeConfig: MaterialYouConfig,
    sampleTracks: List<Track>,
    onConfigChange: (MaterialYouConfig) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme

    var draftLib by remember { mutableStateOf(activeConfig.library) }
    var selectedCategory by remember { mutableStateOf(LibraryStudioCategory.ARCHETYPES) }
    var previewExpanded by remember { mutableStateOf(true) }
    var tabletPreview by remember { mutableStateOf(false) }
    val undoStack = remember { mutableStateListOf<MaterialYouLibraryConfig>() }
    val bodyScroll = rememberScrollState()

    LaunchedEffect(activeConfig.library) {
        if (draftLib != activeConfig.library) {
            draftLib = activeConfig.library
        }
    }

    LaunchedEffect(selectedCategory) {
        bodyScroll.scrollTo(0)
    }

    fun commitLibrary(next: MaterialYouLibraryConfig) {
        if (next == draftLib) return
        if (undoStack.size >= 24) undoStack.removeAt(0)
        undoStack.add(draftLib)
        draftLib = next
        onConfigChange(activeConfig.copy(library = next))
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("material_you_library_studio_sheet"),
        color = scheme.background
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.TopCenter
        ) {
            val isCompactHeight = maxHeight < 580.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 780.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = scheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Library Design Studio",
                            color = scheme.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${draftLib.archetype.label} • ${draftLib.navBarStyle.label}",
                            color = scheme.onSurfaceVariant,
                            fontSize = 11.5.sp,
                            fontFamily = my.fontFamilyFor(TypographyRole.METADATA),
                            maxLines = 1
                        )
                    }

                    IconButton(
                        onClick = {
                            if (undoStack.isNotEmpty()) {
                                val prev = undoStack.removeAt(undoStack.lastIndex)
                                draftLib = prev
                                onConfigChange(activeConfig.copy(library = prev))
                            }
                        },
                        enabled = undoStack.isNotEmpty(),
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("library_studio_undo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo library change")
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("close_library_studio_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close Library Studio")
                    }
                }

                // Live Preview Header + Phone / Tablet Switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { previewExpanded = !previewExpanded }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (tabletPreview) "Live Preview (Tablet)" else "Live Preview (Phone)",
                            color = scheme.primary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = if (previewExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Live Preview",
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHigh)
                            .clickable { tabletPreview = !tabletPreview }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("library_studio_preview_device_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (tabletPreview) Icons.Default.TabletAndroid else Icons.Default.PhoneAndroid,
                            contentDescription = "Switch Phone/Tablet Preview",
                            tint = scheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (tabletPreview) "Tablet" else "Phone",
                            color = scheme.onSurface,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (!isCompactHeight) {
                    AnimatedVisibility(
                        visible = previewExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        LibraryStudioLivePreviewCard(
                            draftLib = draftLib,
                            sampleTrack = sampleTracks.firstOrNull(),
                            isTablet = tabletPreview,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }

                // 10-Category Horizontal Studio Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LibraryStudioCategory.entries.forEach { cat ->
                        val selected = selectedCategory == cat
                        Box(
                            modifier = Modifier
                                .testTag("library_studio_tab_${cat.name.lowercase()}")
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
                                .border(
                                    width = 1.dp,
                                    color = if (selected) scheme.primary else scheme.outlineVariant,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { selectedCategory = cat }
                                .padding(horizontal = 13.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cat.label,
                                color = if (selected) scheme.onPrimary else scheme.onSurface,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.55f))

                // Active Category Controls
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(bodyScroll)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isCompactHeight && previewExpanded) {
                        LibraryStudioLivePreviewCard(
                            draftLib = draftLib,
                            sampleTrack = sampleTracks.firstOrNull(),
                            isTablet = tabletPreview
                        )
                    }
                    LibraryStudioCategoryBody(
                        category = selectedCategory,
                        config = draftLib,
                        onChange = { commitLibrary(it) }
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }

                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.55f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(scheme.surfaceContainerLow)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { commitLibrary(MaterialYouLibraryConfig()) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("library_studio_reset_button")
                    ) {
                        Text("Reset Library Defaults")
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("library_studio_done_button")
                    ) {
                        Text("Done")
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryStudioLivePreviewCard(
    draftLib: MaterialYouLibraryConfig,
    sampleTrack: Track?,
    isTablet: Boolean,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val visibleSections = draftLib.homeSections.filter { it.visible }.take(3)
    val navPreviewOrder = draftLib.categoryOrder.take(if (isTablet) 5 else 4)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            .padding(12.dp)
            .testTag("library_studio_live_preview"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (draftLib.navBarStyle == LibraryNavBarStyle.VERTICAL_SIDE_RAIL && draftLib.showCategoryTabs) {
                Column(
                    modifier = Modifier
                        .width(if (isTablet) 68.dp else 54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainer)
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    navPreviewOrder.forEach { d ->
                        Text(
                            text = d.label,
                            style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 9.5f),
                            color = if (d == draftLib.defaultDestination) scheme.primary else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (draftLib.showCategoryTabs && draftLib.navBarStyle != LibraryNavBarStyle.VERTICAL_SIDE_RAIL) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHigh)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        navPreviewOrder.forEach { d ->
                            val active = d == draftLib.defaultDestination
                            Text(
                                text = d.label,
                                style = my.libraryRoleStyle(LibraryTypographyRole.NAV_LABELS, 10f),
                                color = if (active) scheme.primary else scheme.onSurfaceVariant,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (draftLib.enableEditorialHero) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(draftLib.heroCornerRadiusDp.coerceIn(10f, 24f).dp))
                            .background(scheme.primaryContainer)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "${draftLib.archetype.label} Archive",
                            style = my.libraryRoleStyle(LibraryTypographyRole.BADGES_TAGS, 9.5f),
                            color = scheme.primary
                        )
                        Text(
                            text = sampleTrack?.title ?: "Local Studio Archive",
                            style = my.libraryRoleStyle(LibraryTypographyRole.SCREEN_HEADER, 14.5f),
                            color = scheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (draftLib.showTrackArtist) {
                            Text(
                                text = sampleTrack?.artist ?: "High-Resolution Library",
                                style = my.libraryRoleStyle(LibraryTypographyRole.ARTIST_NAMES, 10.5f),
                                color = scheme.onPrimaryContainer.copy(alpha = 0.8f),
                                maxLines = 1
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    visibleSections.forEach { sec ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .materialYouLibraryCard(
                                    style = draftLib.cardStyle,
                                    cornerRadiusDp = draftLib.cardCornerRadiusDp,
                                    elevationDp = draftLib.cardElevationDp,
                                    customContainerArgb = draftLib.customCardContainerArgb
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = sec.type.label,
                                style = my.libraryRoleStyle(LibraryTypographyRole.SECTION_TITLES, 10.5f),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = sec.layout.label,
                                style = my.libraryRoleStyle(LibraryTypographyRole.SECONDARY_METADATA, 9f),
                                color = scheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
