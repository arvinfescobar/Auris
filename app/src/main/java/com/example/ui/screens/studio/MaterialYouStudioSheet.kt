package com.example.ui.screens.studio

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.ui.theme.materialyou.AppIconVariant
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouProfile
import com.example.ui.theme.materialyou.ProfileImportResult
import com.example.ui.theme.materialyou.TypographyRole

private enum class StudioTab(val label: String, val defaultPreview: StudioPreviewMode) {
    COLORS("Colors", StudioPreviewMode.NOW_PLAYING),
    TYPOGRAPHY("Typography", StudioPreviewMode.NOW_PLAYING),
    ARTWORK("Artwork", StudioPreviewMode.NOW_PLAYING),
    COMPONENTS("Components", StudioPreviewMode.CONTROLS),
    LAYOUT("Layout", StudioPreviewMode.GRID),
    APP_ICON("App Icon", StudioPreviewMode.APP_ICON),
    SPLASH("Splash", StudioPreviewMode.SPLASH),
    WIDGETS("Widgets", StudioPreviewMode.WIDGET),
    PROFILES("Profiles", StudioPreviewMode.NOW_PLAYING)
}

@Composable
fun MaterialYouStudioSheet(
    activeConfig: MaterialYouConfig,
    profiles: List<MaterialYouProfile>,
    activeProfileId: String,
    currentTrack: Track?,
    isPlaying: Boolean,
    onConfigChange: (MaterialYouConfig) -> Unit,
    onRestoreDefault: () -> Unit,
    onApplyProfile: (String) -> Unit,
    onSaveProfile: (String, MaterialYouConfig) -> Unit,
    onUpdateProfile: (String, MaterialYouConfig) -> Unit,
    onDuplicateProfile: (String, String?) -> Unit,
    onRenameProfile: (String, String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onExportJson: (String) -> String,
    onImportJson: (String) -> ProfileImportResult,
    onSelectAppIcon: (AppIconVariant) -> Unit,
    onRefreshWidgets: () -> Unit,
    onOpenLibraryStudio: () -> Unit = {},
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou

    val sessionSnapshot = remember { activeConfig }
    var draftConfig by remember { mutableStateOf(activeConfig) }
    var liveApply by remember { mutableStateOf(true) }
    var previewExpanded by remember { mutableStateOf(true) }
    var selectedTab by remember { mutableStateOf(StudioTab.COLORS) }
    var previewMode by remember { mutableStateOf(StudioPreviewMode.NOW_PLAYING) }
    val undoStack = remember { mutableStateListOf<MaterialYouConfig>() }
    val bodyScrollState = rememberScrollState()

    LaunchedEffect(activeConfig) {
        if (liveApply && draftConfig != activeConfig) {
            draftConfig = activeConfig
        }
    }

    LaunchedEffect(selectedTab) {
        bodyScrollState.scrollTo(0)
    }

    fun commitDraft(next: MaterialYouConfig) {
        if (next == draftConfig) return
        if (undoStack.size >= 24) {
            undoStack.removeAt(0)
        }
        undoStack.add(draftConfig)
        draftConfig = next
        if (liveApply) {
            onConfigChange(next)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("material_you_studio_sheet"),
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
                    .widthIn(max = 760.dp)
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
                            imageVector = Icons.Default.Palette,
                            contentDescription = null,
                            tint = scheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Material You Studio",
                            color = scheme.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val activeProfileName = profiles.firstOrNull { it.id == activeProfileId }?.name ?: "Custom"
                        Text(
                            text = "Profile: $activeProfileName",
                            color = scheme.onSurfaceVariant,
                            fontSize = 11.5.sp,
                            fontFamily = my.fontFamilyFor(TypographyRole.METADATA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = {
                            if (undoStack.isNotEmpty()) {
                                val prev = undoStack.removeAt(undoStack.lastIndex)
                                draftConfig = prev
                                if (liveApply) {
                                    onConfigChange(prev)
                                }
                            }
                        },
                        enabled = undoStack.isNotEmpty(),
                        modifier = Modifier.testTag("studio_undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo last change"
                        )
                    }

                    IconButton(
                        onClick = {
                            commitDraft(sessionSnapshot)
                            onConfigChange(sessionSnapshot)
                        },
                        enabled = draftConfig != sessionSnapshot,
                        modifier = Modifier.testTag("studio_revert_session_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Restore,
                            contentDescription = "Revert session changes"
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_studio_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Material You Studio"
                        )
                    }
                }

                // Live Preview Bar (always pinned)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .testTag("toggle_studio_preview_button")
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { previewExpanded = !previewExpanded }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Live Preview",
                            color = scheme.primary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS)
                        )
                        Icon(
                            imageVector = if (previewExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (previewExpanded) "Collapse preview" else "Expand preview",
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    FilterChip(
                        selected = liveApply,
                        onClick = {
                            liveApply = !liveApply
                            if (liveApply) {
                                onConfigChange(draftConfig)
                            }
                        },
                        label = {
                            Text(
                                text = if (liveApply) "Live Apply On" else "Draft Mode",
                                fontSize = 11.5.sp
                            )
                        },
                        leadingIcon = if (liveApply) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        } else null,
                        modifier = Modifier.testTag("studio_live_apply_chip")
                    )
                }

                if (!isCompactHeight) {
                    AnimatedVisibility(
                        visible = previewExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            StudioLivePreviewCard(
                                draftConfig = draftConfig,
                                currentTrack = currentTrack,
                                isPlaying = isPlaying,
                                previewMode = previewMode,
                                onSelectPreviewMode = { previewMode = it }
                            )
                        }
                    }
                }

                // 9-Category Studio Tab Rail (always pinned and independently horizontally scrollable)
                val tabScrollState = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(tabScrollState)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioTab.entries.forEach { tab ->
                        val selected = selectedTab == tab
                        Box(
                            modifier = Modifier
                                .testTag("studio_tab_${tab.name.lowercase()}")
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
                                .border(
                                    width = 1.dp,
                                    color = if (selected) scheme.primary else scheme.outlineVariant,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    selectedTab = tab
                                    previewMode = tab.defaultPreview
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                color = if (selected) scheme.onPrimary else scheme.onSurface,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                            )
                        }
                    }
                }

                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.55f))

                // Scrollable Inspector Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(bodyScrollState)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isCompactHeight && previewExpanded) {
                        StudioLivePreviewCard(
                            draftConfig = draftConfig,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            previewMode = previewMode,
                            onSelectPreviewMode = { previewMode = it }
                        )
                    }

                    when (selectedTab) {
                        StudioTab.COLORS -> {
                            StudioColorsSection(
                                config = draftConfig.color,
                                onChange = { commitDraft(draftConfig.copy(color = it)) }
                            )
                        }
                        StudioTab.TYPOGRAPHY -> {
                            StudioTypographySection(
                                config = draftConfig.typography,
                                onChange = { commitDraft(draftConfig.copy(typography = it)) }
                            )
                        }
                        StudioTab.ARTWORK -> {
                            StudioArtworkSection(
                                config = draftConfig.artwork,
                                onChange = { commitDraft(draftConfig.copy(artwork = it)) }
                            )
                        }
                        StudioTab.COMPONENTS -> {
                            StudioComponentsSection(
                                compConfig = draftConfig.components,
                                progressConfig = draftConfig.progressBar,
                                onCompChange = { commitDraft(draftConfig.copy(components = it)) },
                                onProgressChange = { commitDraft(draftConfig.copy(progressBar = it)) }
                            )
                        }
                        StudioTab.LAYOUT -> {
                            StudioLayoutSection(
                                config = draftConfig.library,
                                onChange = { commitDraft(draftConfig.copy(library = it)) },
                                onOpenLibraryStudio = onOpenLibraryStudio
                            )
                        }
                        StudioTab.APP_ICON -> {
                            StudioAppIconSection(
                                config = draftConfig.appIcon,
                                onConfigChange = { commitDraft(draftConfig.copy(appIcon = it)) },
                                onSelectAppIcon = onSelectAppIcon
                            )
                        }
                        StudioTab.SPLASH -> {
                            StudioSplashSection(
                                config = draftConfig.splash,
                                onChange = { commitDraft(draftConfig.copy(splash = it)) }
                            )
                        }
                        StudioTab.WIDGETS -> {
                            StudioWidgetsSection(
                                config = draftConfig.widgets,
                                onChange = { commitDraft(draftConfig.copy(widgets = it)) },
                                onRefreshWidgets = onRefreshWidgets
                            )
                        }
                        StudioTab.PROFILES -> {
                            StudioProfilesSection(
                                profiles = profiles,
                                activeProfileId = activeProfileId,
                                draftConfig = draftConfig,
                                onApplyProfile = { id ->
                                    onApplyProfile(id)
                                    val found = profiles.firstOrNull { it.id == id }?.config
                                    if (found != null) {
                                        draftConfig = found
                                    }
                                },
                                onSaveProfile = onSaveProfile,
                                onUpdateProfile = onUpdateProfile,
                                onDuplicateProfile = onDuplicateProfile,
                                onRenameProfile = onRenameProfile,
                                onDeleteProfile = onDeleteProfile,
                                onRestoreDefault = {
                                    onRestoreDefault()
                                    draftConfig = MaterialYouConfig()
                                },
                                onExportJson = onExportJson,
                                onImportJson = onImportJson
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // Bottom footer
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
                        onClick = {
                            onRestoreDefault()
                            draftConfig = MaterialYouConfig()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("studio_restore_defaults_button")
                    ) {
                        Text("Restore Defaults")
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!liveApply && draftConfig != activeConfig) {
                            Button(
                                onClick = { onConfigChange(draftConfig) },
                                modifier = Modifier.testTag("studio_apply_draft_button")
                            ) {
                                Text("Apply Changes")
                            }
                        }
                        Button(
                            onClick = {
                                if (!liveApply) {
                                    onConfigChange(draftConfig)
                                }
                                onDismiss()
                            },
                            modifier = Modifier.testTag("studio_done_button")
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}
