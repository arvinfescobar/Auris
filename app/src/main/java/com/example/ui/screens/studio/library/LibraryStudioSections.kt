package com.example.ui.screens.studio.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.screens.studio.StudioChoiceChips
import com.example.ui.screens.studio.StudioColorSwatchRow
import com.example.ui.screens.studio.StudioLabeledSlider
import com.example.ui.screens.studio.StudioSectionCard
import com.example.ui.screens.studio.StudioToggleRow
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.LibraryArchetype
import com.example.ui.theme.materialyou.LibraryCardStyle
import com.example.ui.theme.materialyou.LibraryDensity
import com.example.ui.theme.materialyou.LibraryDestination
import com.example.ui.theme.materialyou.LibraryNavBarStyle
import com.example.ui.theme.materialyou.LibrarySectionLayout
import com.example.ui.theme.materialyou.LibraryTypographyRole
import com.example.ui.theme.materialyou.MaterialYouLibraryConfig
import com.example.ui.theme.materialyou.MaterialYouSwitch
import com.example.ui.theme.materialyou.TypographyAxisSpec
import com.example.ui.theme.materialyou.defaultLibraryCategoryOrder
import com.example.ui.theme.materialyou.defaultLibraryHomeSections
import kotlin.math.roundToInt

enum class LibraryStudioCategory(val label: String) {
    ARCHETYPES("Archetypes"),
    HOME_SECTIONS("Home"),
    NAVIGATION("Navigation"),
    LAYOUT_DENSITY("Density"),
    CARDS_SURFACES("Cards"),
    ARTWORK_DISPLAY("Artwork"),
    TYPOGRAPHY("Typography"),
    COLORS_CONTRAST("Colors"),
    INTERACTIONS_CONTROLS("Controls"),
    LIBRARY_TEMPLATES("Templates")
}

@Composable
fun LibraryStudioCategoryBody(
    category: LibraryStudioCategory,
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    when (category) {
        LibraryStudioCategory.ARCHETYPES -> LibraryArchetypesInspector(config, onChange)
        LibraryStudioCategory.HOME_SECTIONS -> LibraryHomeSectionsInspector(config, onChange)
        LibraryStudioCategory.NAVIGATION -> LibraryNavigationInspector(config, onChange)
        LibraryStudioCategory.LAYOUT_DENSITY -> LibraryDensityInspector(config, onChange)
        LibraryStudioCategory.CARDS_SURFACES -> LibraryCardsInspector(config, onChange)
        LibraryStudioCategory.ARTWORK_DISPLAY -> LibraryArtworkMetadataInspector(config, onChange)
        LibraryStudioCategory.TYPOGRAPHY -> LibraryTypographyInspector(config, onChange)
        LibraryStudioCategory.COLORS_CONTRAST -> LibraryColorsInspector(config, onChange)
        LibraryStudioCategory.INTERACTIONS_CONTROLS -> LibraryControlsInspector(config, onChange)
        LibraryStudioCategory.LIBRARY_TEMPLATES -> LibraryTemplatesInspector(config, onChange)
    }
}

@Composable
private fun LibraryArchetypesInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    StudioSectionCard(
        title = "Library Archetype Identity",
        subtitle = "Switch complete spatial proportions, rhythm, and editorial framing"
    ) {
        LibraryArchetype.entries.forEach { arch ->
            val selected = config.archetype == arch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh)
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable { onChange(config.copy(archetype = arch)) }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("library_archetype_${arch.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = arch.label,
                        color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = arch.subtitle,
                        color = if (selected) scheme.onPrimaryContainer.copy(alpha = 0.85f) else scheme.onSurfaceVariant,
                        fontSize = 11.5.sp
                    )
                }
                if (selected) {
                    Text("ACTIVE", color = scheme.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LibraryHomeSectionsInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    StudioSectionCard(
        title = "Editorial Home Banner",
        subtitle = "Customize spotlight card & genre discovery ribbon"
    ) {
        StudioToggleRow("Show Editorial Spotlight Banner", "Dynamic featured album/track hero card", config.enableEditorialHero, {
            onChange(config.copy(enableEditorialHero = it))
        }, testTag = "library_toggle_editorial_hero")
        StudioToggleRow("Show Genre Discovery Ribbon", "Quick genre filter pills on Home", config.showGenreChips, {
            onChange(config.copy(showGenreChips = it))
        })
        StudioLabeledSlider(
            label = "Hero Corner Radius",
            value = config.heroCornerRadiusDp,
            valueRange = 10f..36f,
            valueText = "${config.heroCornerRadiusDp.roundToInt()} dp",
            onValueChange = { onChange(config.copy(heroCornerRadiusDp = it)) }
        )
    }

    StudioSectionCard(
        title = "Modular Home Sections",
        subtitle = "Reorder shelves, toggle visibility, and pick layout styles",
        onResetSection = { onChange(config.copy(homeSections = defaultLibraryHomeSections())) }
    ) {
        val sections = config.homeSections.ifEmpty { defaultLibraryHomeSections() }
        sections.forEachIndexed { idx, sec ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceContainerLow)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = sec.type.label,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (idx > 0) {
                                    val m = sections.toMutableList()
                                    val tmp = m[idx - 1]
                                    m[idx - 1] = m[idx]
                                    m[idx] = tmp
                                    onChange(config.copy(homeSections = m))
                                }
                            },
                            enabled = idx > 0,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("home_sec_up_${sec.type.name.lowercase()}")
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Move ${sec.type.label} Up")
                        }
                        IconButton(
                            onClick = {
                                if (idx < sections.lastIndex) {
                                    val m = sections.toMutableList()
                                    val tmp = m[idx + 1]
                                    m[idx + 1] = m[idx]
                                    m[idx] = tmp
                                    onChange(config.copy(homeSections = m))
                                }
                            },
                            enabled = idx < sections.lastIndex,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("home_sec_down_${sec.type.name.lowercase()}")
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = "Move ${sec.type.label} Down")
                        }
                        MaterialYouSwitch(
                            checked = sec.visible,
                            onCheckedChange = { vis ->
                                val m = sections.toMutableList()
                                m[idx] = sec.copy(visible = vis)
                                onChange(config.copy(homeSections = m))
                            },
                            modifier = Modifier.testTag("home_sec_toggle_${sec.type.name.lowercase()}")
                        )
                    }
                }
                if (sec.visible) {
                    StudioChoiceChips(
                        items = LibrarySectionLayout.entries,
                        selected = sec.layout,
                        itemLabel = { it.label },
                        scrollable = true,
                        onSelect = { lay ->
                            val m = sections.toMutableList()
                            m[idx] = sec.copy(layout = lay)
                            onChange(config.copy(homeSections = m))
                        },
                        tagPrefix = "sec_layout_${sec.type.name.lowercase()}"
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryNavigationInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    StudioSectionCard(
        title = "Library Navigation Style",
        subtitle = "Switch between floating pill, segmented tabs, bottom bar, drawer, or side rail"
    ) {
        StudioChoiceChips(
            label = "Navigation Chrome",
            items = LibraryNavBarStyle.entries,
            selected = config.navBarStyle,
            itemLabel = { it.label },
            onSelect = { onChange(config.copy(navBarStyle = it)) },
            tagPrefix = "library_nav_style"
        )
        StudioChoiceChips(
            label = "Default Landing View",
            items = LibraryDestination.entries,
            selected = config.defaultDestination,
            itemLabel = { it.label },
            scrollable = true,
            onSelect = { onChange(config.copy(defaultDestination = it)) },
            tagPrefix = "library_default_dest"
        )
        StudioToggleRow("Show Category Navigation", null, config.showCategoryTabs, {
            onChange(config.copy(showCategoryTabs = it))
        })
    }

    StudioSectionCard(
        title = "Category Order",
        subtitle = "Arrange the order of Library destinations",
        onResetSection = { onChange(config.copy(categoryOrder = defaultLibraryCategoryOrder())) }
    ) {
        val order = config.categoryOrder.ifEmpty { defaultLibraryCategoryOrder() }
        order.forEachIndexed { idx, dest ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${idx + 1}. ${dest.label}", fontSize = 13.sp, color = scheme.onSurface, modifier = Modifier.weight(1f))
                Row {
                    IconButton(
                        onClick = {
                            if (idx > 0) {
                                val m = order.toMutableList()
                                val tmp = m[idx - 1]; m[idx - 1] = m[idx]; m[idx] = tmp
                                onChange(config.copy(categoryOrder = m))
                            }
                        },
                        enabled = idx > 0,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) { Icon(Icons.Default.ArrowUpward, contentDescription = "Move ${dest.label} Earlier") }
                    IconButton(
                        onClick = {
                            if (idx < order.lastIndex) {
                                val m = order.toMutableList()
                                val tmp = m[idx + 1]; m[idx + 1] = m[idx]; m[idx] = tmp
                                onChange(config.copy(categoryOrder = m))
                            }
                        },
                        enabled = idx < order.lastIndex,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) { Icon(Icons.Default.ArrowDownward, contentDescription = "Move ${dest.label} Later") }
                }
            }
        }
    }
}

@Composable
private fun LibraryDensityInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    StudioSectionCard(title = "Grid Columns & Row Spacing") {
        StudioChoiceChips("Row Density", LibraryDensity.entries, config.density, { it.label }, {
            onChange(config.copy(density = it))
        }, tagPrefix = "lib_studio_density")
        StudioChoiceChips("Album Grid Columns", listOf(0, 2, 3, 4), config.albumGridColumns, { if (it == 0) "Auto" else "${it}x" }, {
            onChange(config.copy(albumGridColumns = it))
        })
        StudioChoiceChips("Artist Grid Columns", listOf(0, 2, 3, 4), config.artistGridColumns, { if (it == 0) "Auto" else "${it}x" }, {
            onChange(config.copy(artistGridColumns = it))
        })
        StudioLabeledSlider("Item Spacing", config.itemSpacingDp, 2f..18f, "${config.itemSpacingDp.roundToInt()} dp", {
            onChange(config.copy(itemSpacingDp = it))
        })
    }
}

@Composable
private fun LibraryCardsInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    StudioSectionCard(title = "Card Containers & Surface Style") {
        StudioChoiceChips("Card Style", LibraryCardStyle.entries, config.cardStyle, { it.label }, {
            onChange(config.copy(cardStyle = it))
        }, tagPrefix = "lib_studio_card_style")
        StudioLabeledSlider("Card Padding", config.cardPaddingDp, 6f..20f, "${config.cardPaddingDp.roundToInt()} dp", {
            onChange(config.copy(cardPaddingDp = it))
        })
        StudioLabeledSlider("Card Corner Radius", config.cardCornerRadiusDp, 4f..28f, "${config.cardCornerRadiusDp.roundToInt()} dp", {
            onChange(config.copy(cardCornerRadiusDp = it))
        })
        StudioLabeledSlider("Card Elevation", config.cardElevationDp, 0f..16f, "${config.cardElevationDp.roundToInt()} dp", {
            onChange(config.copy(cardElevationDp = it))
        })
        StudioColorSwatchRow("Custom Card Container Color", config.customCardContainerArgb, scheme.surfaceContainerHigh, true, {
            onChange(config.copy(customCardContainerArgb = it))
        })
    }
}

@Composable
private fun LibraryArtworkMetadataInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    StudioSectionCard(title = "Artwork Presentation & Metadata Tags") {
        StudioToggleRow("Full-Bleed Edge Artwork on Cards", null, config.edgeToEdgeArtwork, { onChange(config.copy(edgeToEdgeArtwork = it)) })
        StudioToggleRow("Track Titles", null, config.showTrackTitle, { onChange(config.copy(showTrackTitle = it)) })
        StudioToggleRow("Artist Names", null, config.showTrackArtist, { onChange(config.copy(showTrackArtist = it)) })
        StudioToggleRow("Album Titles", null, config.showTrackAlbum, { onChange(config.copy(showTrackAlbum = it)) })
        StudioToggleRow("Track Duration", null, config.showDuration, { onChange(config.copy(showDuration = it)) })
        StudioToggleRow("Sample Rate (kHz)", null, config.showSampleRate, { onChange(config.copy(showSampleRate = it)) })
        StudioToggleRow("Bit Depth (16/24/32-bit)", null, config.showBitDepth, { onChange(config.copy(showBitDepth = it)) })
        StudioToggleRow("Audio Format / Codec", null, config.showCodec, { onChange(config.copy(showCodec = it)) })
        StudioToggleRow("Dynamic Range (DR) Badge", null, config.showDynamicRange, { onChange(config.copy(showDynamicRange = it)) })
        StudioToggleRow("Recent Search History Chips", null, config.showRecentSearches, { onChange(config.copy(showRecentSearches = it)) })
    }
}

@Composable
private fun LibraryTypographyInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    val my = CinencciMaterialYou
    var selectedRole by remember { mutableStateOf(LibraryTypographyRole.SCREEN_HEADER) }
    val activeSpec = config.typographySpecs[selectedRole] ?: my.libraryAxisSpecFor(selectedRole)

    fun updateRole(transform: (TypographyAxisSpec) -> TypographyAxisSpec) {
        val updatedMap = config.typographySpecs.toMutableMap()
        updatedMap[selectedRole] = transform(activeSpec).copy(useGlobalAxes = false)
        onChange(config.copy(typographySpecs = updatedMap))
    }

    StudioSectionCard(
        title = "Google Sans Flex Library Typography",
        subtitle = "Independent variable axes for all 8 Library text roles"
    ) {
        StudioChoiceChips(
            label = "Library Text Role",
            items = LibraryTypographyRole.entries,
            selected = selectedRole,
            itemLabel = { it.label },
            scrollable = true,
            onSelect = { selectedRole = it },
            tagPrefix = "lib_typo_role"
        )
        StudioLabeledSlider("Weight", activeSpec.weight, 100f..1000f, "${activeSpec.weight.roundToInt()}", { v ->
            updateRole { it.copy(weight = v) }
        }, testTag = "lib_typo_weight_slider")
        StudioLabeledSlider("Optical Size", activeSpec.opticalSize, 8f..144f, "${activeSpec.opticalSize.roundToInt()}", { v ->
            updateRole { it.copy(opticalSize = v) }
        })
        StudioLabeledSlider("Roundness (ROND)", activeSpec.roundness, 0f..100f, "${activeSpec.roundToInt()}", { v ->
            updateRole { it.copy(roundness = v) }
        })
        StudioLabeledSlider("Text Scale", activeSpec.sizeMultiplier, 0.75f..1.50f, "${(activeSpec.sizeMultiplier * 100).roundToInt()}%", { v ->
            updateRole { it.copy(sizeMultiplier = v) }
        })
        StudioLabeledSlider("Letter Spacing", activeSpec.letterSpacingSp, -0.5f..3.0f, "%.2f sp".format(activeSpec.letterSpacingSp), { v ->
            updateRole { it.copy(letterSpacingSp = v) }
        })
        TextButton(onClick = {
            val updated = config.typographySpecs.toMutableMap()
            updated.remove(selectedRole)
            onChange(config.copy(typographySpecs = updated))
        }) {
            Text("Reset ${selectedRole.label} to Inherit Global Axes")
        }
    }
}

private fun TypographyAxisSpec.roundToInt(): Int = roundness.roundToInt()

@Composable
private fun LibraryColorsInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    StudioSectionCard(
        title = "Library Tonal Surface & Dynamic Cover Tint",
        subtitle = "Blend editorial backdrops with live album cover hues"
    ) {
        StudioToggleRow("Real Album Cover Dynamic Tint", "Tint editorial hero from active local cover art", config.useRealDynamicCoverTint, {
            onChange(config.copy(useRealDynamicCoverTint = it))
        })
        StudioColorSwatchRow("Override Card Surface Color", config.customCardContainerArgb, scheme.surfaceContainerHigh, true, {
            onChange(config.copy(customCardContainerArgb = it))
        })
    }
}

@Composable
private fun LibraryControlsInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    StudioSectionCard(title = "Interactive Controls & Quick Chrome") {
        StudioToggleRow("Library Search Shortcut & Tab", null, config.showSearchBar, { onChange(config.copy(showSearchBar = it)) })
        StudioToggleRow("Quick Hi-Res & Format Filter Chips", null, config.showQuickFilterChips, { onChange(config.copy(showQuickFilterChips = it)) })
        StudioToggleRow("Sort & Direction Selector", null, config.showSortFilterControls, { onChange(config.copy(showSortFilterControls = it)) })
        StudioToggleRow("List / Grid Toggle Chip", null, config.showLayoutSwitch, { onChange(config.copy(showLayoutSwitch = it)) })
        StudioToggleRow("Play All Floating Action Button", null, config.showPlayAllFab, { onChange(config.copy(showPlayAllFab = it)) })
        StudioToggleRow("Alphabet Fast-Scroller", null, config.showAlphabetScroller, { onChange(config.copy(showAlphabetScroller = it)) })
        StudioToggleRow("Section Headings", null, config.showSectionHeadings, { onChange(config.copy(showSectionHeadings = it)) })
    }
}

@Composable
private fun LibraryTemplatesInspector(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit
) {
    StudioSectionCard(
        title = "Curated Library Presets",
        subtitle = "Apply one-tap combinations of archetype, navigation, density & surface"
    ) {
        Button(
            onClick = {
                onChange(
                    config.copy(
                        archetype = LibraryArchetype.EDITORIAL,
                        navBarStyle = LibraryNavBarStyle.FLOATING_CAPSULE,
                        density = LibraryDensity.COMFORTABLE,
                        cardStyle = LibraryCardStyle.TONAL,
                        enableEditorialHero = true,
                        showPlayAllFab = true
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("lib_template_editorial")
        ) { Text("Editorial Showcase (Default)") }

        Button(
            onClick = {
                onChange(
                    config.copy(
                        archetype = LibraryArchetype.COMPACT,
                        navBarStyle = LibraryNavBarStyle.TOP_SEGMENTED,
                        density = LibraryDensity.COMPACT,
                        cardStyle = LibraryCardStyle.OUTLINED,
                        enableEditorialHero = true,
                        itemSpacingDp = 4f
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("lib_template_dense_flac")
        ) { Text("Dense Audiophile FLAC Index") }

        Button(
            onClick = {
                onChange(
                    config.copy(
                        archetype = LibraryArchetype.VISUAL,
                        navBarStyle = LibraryNavBarStyle.VERTICAL_SIDE_RAIL,
                        density = LibraryDensity.SPACIOUS,
                        cardStyle = LibraryCardStyle.ELEVATED,
                        edgeToEdgeArtwork = true,
                        cardCornerRadiusDp = 24f
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("lib_template_visual_rail")
        ) { Text("Visual Gallery + Side Rail") }

        Button(
            onClick = {
                onChange(
                    config.copy(
                        archetype = LibraryArchetype.MINIMAL,
                        navBarStyle = LibraryNavBarStyle.COLLAPSIBLE_DRAWER,
                        density = LibraryDensity.SPACIOUS,
                        cardStyle = LibraryCardStyle.TRANSPARENT,
                        enableEditorialHero = false,
                        showGenreChips = false
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("lib_template_minimal")
        ) { Text("Minimalist Swiss Drawer") }
    }
}
