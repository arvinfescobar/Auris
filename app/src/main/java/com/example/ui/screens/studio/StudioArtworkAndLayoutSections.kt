package com.example.ui.screens.studio

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.ui.theme.materialyou.ArtworkShape
import com.example.ui.theme.materialyou.ArtworkSurface
import com.example.ui.theme.materialyou.LibraryCardStyle
import com.example.ui.theme.materialyou.LibraryDensity
import com.example.ui.theme.materialyou.MaterialYouArtworkConfig
import com.example.ui.theme.materialyou.MaterialYouLibraryConfig
import kotlin.math.roundToInt

@Composable
fun StudioArtworkSection(
    config: MaterialYouArtworkConfig,
    onChange: (MaterialYouArtworkConfig) -> Unit
) {
    var surface by remember { mutableStateOf(ArtworkSurface.NOW_PLAYING) }
    val style = config.forSurface(surface)
    val scheme = MaterialTheme.colorScheme

    StudioSectionCard(
        title = "Album & Artist Artwork Geometry",
        subtitle = "Customize every artwork surface independently without cropping original proportions",
        onResetSection = { onChange(MaterialYouArtworkConfig()) },
        resetTestTag = "studio_reset_artwork"
    ) {
        StudioChoiceChips(
            label = "Artwork Surface",
            items = ArtworkSurface.entries,
            selected = surface,
            itemLabel = { it.label },
            onSelect = { surface = it },
            scrollable = true,
            tagPrefix = "artwork_surface"
        )

        StudioChoiceChips(
            label = "Container Shape",
            items = ArtworkShape.entries,
            selected = style.shape,
            itemLabel = { it.label },
            onSelect = { shape ->
                onChange(config.updateSurface(surface) { it.copy(shape = shape) })
            },
            tagPrefix = "artwork_shape"
        )

        StudioLabeledSlider(
            label = "Artwork Size Scale",
            value = style.sizeScale,
            valueRange = 0.70f..1.35f,
            valueText = "${(style.sizeScale * 100f).roundToInt()}%",
            onValueChange = { v -> onChange(config.updateSurface(surface) { it.copy(sizeScale = v) }) },
            testTag = "artwork_size_scale_slider"
        )

        if (style.shape == ArtworkShape.ROUNDED_SQUARE) {
            StudioLabeledSlider(
                label = "Corner Radius",
                value = style.cornerRadiusDp,
                valueRange = 0f..36f,
                valueText = "${style.cornerRadiusDp.roundToInt()} dp",
                onValueChange = { v -> onChange(config.updateSurface(surface) { it.copy(cornerRadiusDp = v) }) },
                testTag = "artwork_corner_radius_slider"
            )
        }

        StudioLabeledSlider(
            label = "Shadow Elevation",
            value = style.shadowElevationDp,
            valueRange = 0f..28f,
            valueText = "${style.shadowElevationDp.roundToInt()} dp",
            onValueChange = { v -> onChange(config.updateSurface(surface) { it.copy(shadowElevationDp = v) }) }
        )

        StudioLabeledSlider(
            label = "Inner Container Padding",
            value = style.paddingDp,
            valueRange = 0f..20f,
            valueText = "${style.paddingDp.roundToInt()} dp",
            onValueChange = { v -> onChange(config.updateSurface(surface) { it.copy(paddingDp = v) }) }
        )

        StudioToggleRow(
            title = "Preserve Original Aspect Ratio",
            subtitle = "Keep full album art uncropped inside container",
            checked = style.preserveAspectRatio,
            onCheckedChange = { checked ->
                onChange(config.updateSurface(surface) { it.copy(preserveAspectRatio = checked) })
            }
        )

        StudioToggleRow(
            title = "Edge-to-Edge Artwork",
            subtitle = "Remove inner frame padding around cover artwork",
            checked = style.edgeToEdge,
            onCheckedChange = { checked ->
                onChange(config.updateSurface(surface) { it.copy(edgeToEdge = checked) })
            }
        )

        if (surface == ArtworkSurface.ALBUM_GRID || surface == ArtworkSurface.ARTIST_GRID) {
            StudioChoiceChips(
                label = "Grid Columns",
                items = listOf(0, 2, 3, 4),
                selected = style.gridColumnsOverride,
                itemLabel = { if (it == 0) "Auto" else "$it Columns" },
                onSelect = { cols ->
                    onChange(config.updateSurface(surface) { it.copy(gridColumnsOverride = cols) })
                },
                tagPrefix = "artwork_grid_cols"
            )
        }

        StudioColorSwatchRow(
            label = "Artwork Container Background",
            argb = style.containerBgArgb,
            fallbackColor = scheme.surfaceContainerHigh,
            allowClear = true,
            onColorSelected = { argb ->
                onChange(config.updateSurface(surface) { it.copy(containerBgArgb = argb) })
            }
        )
    }
}

@Composable
fun StudioLayoutSection(
    config: MaterialYouLibraryConfig,
    onChange: (MaterialYouLibraryConfig) -> Unit,
    onOpenLibraryStudio: () -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme

    StudioSectionCard(
        title = "10-Category Library Design Studio",
        subtitle = "Customize Library Archetypes, Home Sections, Navigation, 8 Typography Roles & Templates"
    ) {
        Button(
            onClick = onOpenLibraryStudio,
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("studio_open_library_studio_button")
        ) {
            Text("Open Library Design Studio")
        }
    }

    StudioSectionCard(
        title = "Library Grid, Cards & Density",
        subtitle = "Adjust spacing, card containers, and column density",
        onResetSection = { onChange(MaterialYouLibraryConfig()) },
        resetTestTag = "studio_reset_layout"
    ) {
        StudioChoiceChips(
            label = "List Row Density",
            items = LibraryDensity.entries,
            selected = config.density,
            itemLabel = { it.label },
            onSelect = { onChange(config.copy(density = it)) },
            tagPrefix = "library_density"
        )

        StudioChoiceChips(
            label = "Library Card Style",
            items = LibraryCardStyle.entries,
            selected = config.cardStyle,
            itemLabel = { it.label },
            onSelect = { onChange(config.copy(cardStyle = it)) },
            tagPrefix = "library_card_style"
        )

        StudioChoiceChips(
            label = "Album Grid Columns",
            items = listOf(0, 2, 3, 4),
            selected = config.albumGridColumns,
            itemLabel = { if (it == 0) "Auto" else "${it}x" },
            onSelect = { onChange(config.copy(albumGridColumns = it)) }
        )

        StudioChoiceChips(
            label = "Artists Grid Columns",
            items = listOf(0, 2, 3, 4),
            selected = config.artistGridColumns,
            itemLabel = { if (it == 0) "Auto" else "${it}x" },
            onSelect = { onChange(config.copy(artistGridColumns = it)) }
        )

        StudioLabeledSlider("Item Spacing", config.itemSpacingDp, 2f..18f, "${config.itemSpacingDp.roundToInt()} dp", {
            onChange(config.copy(itemSpacingDp = it))
        })

        StudioLabeledSlider("Card Padding", config.cardPaddingDp, 6f..20f, "${config.cardPaddingDp.roundToInt()} dp", {
            onChange(config.copy(cardPaddingDp = it))
        })

        StudioLabeledSlider("Card Corner Radius", config.cardCornerRadiusDp, 4f..28f, "${config.cardCornerRadiusDp.roundToInt()} dp", {
            onChange(config.copy(cardCornerRadiusDp = it))
        })

        StudioLabeledSlider("Card Elevation", config.cardElevationDp, 0f..16f, "${config.cardElevationDp.roundToInt()} dp", {
            onChange(config.copy(cardElevationDp = it))
        })

        StudioToggleRow("Full-Bleed Edge Artwork on Grid Cards", null, config.edgeToEdgeArtwork, {
            onChange(config.copy(edgeToEdgeArtwork = it))
        })

        StudioColorSwatchRow(
            label = "Custom Card Container Color",
            argb = config.customCardContainerArgb,
            fallbackColor = scheme.surfaceContainerHigh,
            allowClear = true,
            onColorSelected = { onChange(config.copy(customCardContainerArgb = it)) }
        )
    }

    StudioSectionCard(
        title = "Metadata & Interface Visibility",
        subtitle = "Show or hide individual metadata tags and library chrome"
    ) {
        StudioToggleRow("Track Titles", null, config.showTrackTitle, { onChange(config.copy(showTrackTitle = it)) })
        StudioToggleRow("Artist Names", null, config.showTrackArtist, { onChange(config.copy(showTrackArtist = it)) })
        StudioToggleRow("Album Names", null, config.showTrackAlbum, { onChange(config.copy(showTrackAlbum = it)) })
        StudioToggleRow("Duration", null, config.showDuration, { onChange(config.copy(showDuration = it)) })
        StudioToggleRow("Sample Rate (kHz)", null, config.showSampleRate, { onChange(config.copy(showSampleRate = it)) })
        StudioToggleRow("Bit Depth (16/24/32-bit)", null, config.showBitDepth, { onChange(config.copy(showBitDepth = it)) })
        StudioToggleRow("Audio Format / Codec", null, config.showCodec, { onChange(config.copy(showCodec = it)) })
        StudioToggleRow("Dynamic Range (DR) Badge", null, config.showDynamicRange, { onChange(config.copy(showDynamicRange = it)) })
        StudioToggleRow("Library Search Bar", null, config.showSearchBar, { onChange(config.copy(showSearchBar = it)) })
        StudioToggleRow("Category Tabs", null, config.showCategoryTabs, { onChange(config.copy(showCategoryTabs = it)) })
        StudioToggleRow("Sort & Hi-Res Filter Controls", null, config.showSortFilterControls, { onChange(config.copy(showSortFilterControls = it)) })
        StudioToggleRow("Alphabet Fast-Scroller", null, config.showAlphabetScroller, { onChange(config.copy(showAlphabetScroller = it)) })
        StudioToggleRow("Grid / List Switch", null, config.showLayoutSwitch, { onChange(config.copy(showLayoutSwitch = it)) })
        StudioToggleRow("Section Headings", null, config.showSectionHeadings, { onChange(config.copy(showSectionHeadings = it)) })
    }
}
