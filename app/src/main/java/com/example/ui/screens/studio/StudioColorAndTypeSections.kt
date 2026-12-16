package com.example.ui.screens.studio

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.CuratedMaterialPresets
import com.example.ui.theme.materialyou.MaterialYouColorConfig
import com.example.ui.theme.materialyou.MaterialYouColorSource
import com.example.ui.theme.materialyou.MaterialYouSchemeMode
import com.example.ui.theme.materialyou.MaterialYouTypographyConfig
import com.example.ui.theme.materialyou.TypographyAxisSpec
import com.example.ui.theme.materialyou.TypographyRole
import kotlin.math.roundToInt

private enum class TypeEditTarget(val label: String) {
    GLOBAL("Global"),
    HEADINGS("Headings"),
    TRACK_TITLES("Track Titles"),
    ARTIST_NAMES("Artists"),
    ALBUM_NAMES("Albums"),
    METADATA("Metadata"),
    CONTROLS("Controls")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioColorsSection(
    config: MaterialYouColorConfig,
    onChange: (MaterialYouColorConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    val supportsWallpaperDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    StudioSectionCard(
        title = "Color Source & Polarity",
        subtitle = if (supportsWallpaperDynamic) {
            "Android ${Build.VERSION.RELEASE} supports native wallpaper tonal extraction"
        } else {
            "Pre-Android 12 device: curated tonal seeds & custom palettes active"
        },
        onResetSection = { onChange(MaterialYouColorConfig()) },
        resetTestTag = "studio_reset_colors"
    ) {
        StudioChoiceChips(
            label = "Palette Source",
            items = MaterialYouColorSource.entries,
            selected = config.sourceMode,
            itemLabel = { it.label },
            onSelect = { onChange(config.copy(sourceMode = it)) },
            tagPrefix = "color_source"
        )

        StudioChoiceChips(
            label = "Color Scheme Mode",
            items = MaterialYouSchemeMode.entries,
            selected = config.schemeMode,
            itemLabel = { it.label },
            onSelect = { onChange(config.copy(schemeMode = it)) },
            tagPrefix = "scheme_mode"
        )

        StudioLabeledSlider(
            label = "Tonal Intensity",
            value = config.tonalIntensity,
            valueRange = 0.5f..1.5f,
            valueText = "${(config.tonalIntensity * 100f).roundToInt()}%",
            onValueChange = { onChange(config.copy(tonalIntensity = it)) },
            testTag = "tonal_intensity_slider"
        )

        StudioToggleRow(
            title = "Auto-sync Wallpaper Palette",
            subtitle = "Refresh tonal scheme automatically on resume or wallpaper change",
            checked = config.autoSyncWallpaper,
            onCheckedChange = { onChange(config.copy(autoSyncWallpaper = it)) },
            testTag = "auto_sync_wallpaper_switch"
        )
    }

    if (config.sourceMode == MaterialYouColorSource.CURATED_PRESET ||
        (config.sourceMode == MaterialYouColorSource.DYNAMIC_WALLPAPER && !supportsWallpaperDynamic)
    ) {
        StudioSectionCard(
            title = "Curated Material You Seeds",
            subtitle = "Coordinated tonal palettes with automatic WCAG contrast"
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CuratedMaterialPresets.forEach { preset ->
                    val selected = config.presetSeedId == preset.id
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) scheme.primary else scheme.outlineVariant,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onChange(config.copy(presetSeedId = preset.id)) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("preset_seed_${preset.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(preset.primaryHex))
                        )
                        Text(
                            text = preset.name,
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                        )
                    }
                }
            }
        }
    }

    StudioSectionCard(
        title = "Custom Semantic Color Roles",
        subtitle = "Tap any swatch to customize RGB/Hex with live surface contrast check"
    ) {
        if (config.sourceMode != MaterialYouColorSource.CUSTOM_PALETTE &&
            config.schemeMode != MaterialYouSchemeMode.CUSTOM_LIGHT &&
            config.schemeMode != MaterialYouSchemeMode.CUSTOM_DARK
        ) {
            Text(
                text = "Tip: Choose 'Custom Palette' or 'Custom Light/Dark' above to activate custom semantic colors.",
                color = scheme.primary,
                fontSize = 11.5.sp,
                fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
            )
        }
        StudioColorSwatchRow("Primary", config.customPrimaryArgb, scheme.primary, false, { v ->
            v?.let { onChange(config.copy(customPrimaryArgb = it, sourceMode = MaterialYouColorSource.CUSTOM_PALETTE)) }
        }, testTag = "swatch_primary")
        StudioColorSwatchRow("Secondary", config.customSecondaryArgb, scheme.secondary, false, { v ->
            v?.let { onChange(config.copy(customSecondaryArgb = it, sourceMode = MaterialYouColorSource.CUSTOM_PALETTE)) }
        })
        StudioColorSwatchRow("Tertiary", config.customTertiaryArgb, scheme.tertiary, false, { v ->
            v?.let { onChange(config.copy(customTertiaryArgb = it, sourceMode = MaterialYouColorSource.CUSTOM_PALETTE)) }
        })
        StudioColorSwatchRow("Background", config.customBackgroundArgb, scheme.background, false, { v ->
            v?.let { onChange(config.copy(customBackgroundArgb = it, sourceMode = MaterialYouColorSource.CUSTOM_PALETTE)) }
        })
        StudioColorSwatchRow("Surface", config.customSurfaceArgb, scheme.surface, false, { v ->
            v?.let { onChange(config.copy(customSurfaceArgb = it, sourceMode = MaterialYouColorSource.CUSTOM_PALETTE)) }
        })
        StudioColorSwatchRow("Surface Variant", config.customSurfaceVariantArgb, scheme.surfaceVariant, false, { v ->
            v?.let { onChange(config.copy(customSurfaceVariantArgb = it, sourceMode = MaterialYouColorSource.CUSTOM_PALETTE)) }
        })
        StudioColorSwatchRow("Outline", config.customOutlineArgb, scheme.outline, false, { v ->
            v?.let { onChange(config.copy(customOutlineArgb = it, sourceMode = MaterialYouColorSource.CUSTOM_PALETTE)) }
        })
        StudioColorSwatchRow("Error", config.customErrorArgb, scheme.error, false, { v ->
            v?.let { onChange(config.copy(customErrorArgb = it, sourceMode = MaterialYouColorSource.CUSTOM_PALETTE)) }
        })
        StudioColorSwatchRow("Accent Highlight", config.customAccentArgb, scheme.primary, false, { v ->
            v?.let { onChange(config.copy(customAccentArgb = it)) }
        })
    }
}

@Composable
fun StudioTypographySection(
    config: MaterialYouTypographyConfig,
    onChange: (MaterialYouTypographyConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    var target by remember { mutableStateOf(TypeEditTarget.GLOBAL) }

    val currentSpec = when (target) {
        TypeEditTarget.GLOBAL -> config.globalAxes
        TypeEditTarget.HEADINGS -> config.headings
        TypeEditTarget.TRACK_TITLES -> config.trackTitles
        TypeEditTarget.ARTIST_NAMES -> config.artistNames
        TypeEditTarget.ALBUM_NAMES -> config.albumNames
        TypeEditTarget.METADATA -> config.metadata
        TypeEditTarget.CONTROLS -> config.controls
    }

    val updateSpec: (TypographyAxisSpec) -> Unit = { updated ->
        onChange(
            when (target) {
                TypeEditTarget.GLOBAL -> config.copy(globalAxes = updated)
                TypeEditTarget.HEADINGS -> config.copy(headings = updated)
                TypeEditTarget.TRACK_TITLES -> config.copy(trackTitles = updated)
                TypeEditTarget.ARTIST_NAMES -> config.copy(artistNames = updated)
                TypeEditTarget.ALBUM_NAMES -> config.copy(albumNames = updated)
                TypeEditTarget.METADATA -> config.copy(metadata = updated)
                TypeEditTarget.CONTROLS -> config.copy(controls = updated)
            }
        )
    }

    StudioSectionCard(
        title = "Google Sans Flex Variable Typography",
        subtitle = "True OpenType variable font axes (wght, wdth, slnt, opsz, GRAD, ROND) • SIL OFL 1.1",
        onResetSection = { onChange(MaterialYouTypographyConfig()) },
        resetTestTag = "studio_reset_typography"
    ) {
        StudioChoiceChips(
            label = "Target Typography Role",
            items = TypeEditTarget.entries,
            selected = target,
            itemLabel = { it.label },
            onSelect = { target = it },
            scrollable = true,
            tagPrefix = "typo_role"
        )

        if (target != TypeEditTarget.GLOBAL) {
            StudioToggleRow(
                title = "Inherit Global Variable Axes",
                subtitle = "Turn off for independent weight, width, slant, grade & roundness",
                checked = currentSpec.useGlobalAxes,
                onCheckedChange = { updateSpec(currentSpec.copy(useGlobalAxes = it)) },
                testTag = "typo_inherit_global_switch"
            )
        }

        // Live Google Sans Flex Variable Specimen
        val previewRole = when (target) {
            TypeEditTarget.HEADINGS -> TypographyRole.HEADINGS
            TypeEditTarget.TRACK_TITLES, TypeEditTarget.GLOBAL -> TypographyRole.TRACK_TITLES
            TypeEditTarget.ARTIST_NAMES -> TypographyRole.ARTIST_NAMES
            TypeEditTarget.ALBUM_NAMES -> TypographyRole.ALBUM_NAMES
            TypeEditTarget.METADATA -> TypographyRole.METADATA
            TypeEditTarget.CONTROLS -> TypographyRole.CONTROLS
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Cinencci Studio Reference • 24-bit/192kHz",
                    style = my.roleStyle(previewRole, baseSizeSp = 18f)
                )
                Text(
                    text = "Google Sans Flex (${currentSpec.weight.roundToInt()} wght • ${currentSpec.width.roundToInt()}% wdth • ${currentSpec.roundness.roundToInt()} ROND)",
                    color = scheme.onSurfaceVariant,
                    style = my.roleStyle(TypographyRole.METADATA, baseSizeSp = 11.5f)
                )
            }
        }

        StudioLabeledSlider("Weight (wght)", currentSpec.weight, 100f..1000f, "${currentSpec.weight.roundToInt()}", {
            updateSpec(currentSpec.copy(weight = it))
        }, testTag = "typo_weight_slider")

        StudioLabeledSlider("Width (wdth)", currentSpec.width, 25f..150f, "${currentSpec.width.roundToInt()}%", {
            updateSpec(currentSpec.copy(width = it))
        }, testTag = "typo_width_slider")

        StudioLabeledSlider("Slant (slnt)", currentSpec.slant, -10f..0f, "${"%.1f".format(currentSpec.slant)}°", {
            updateSpec(currentSpec.copy(slant = it))
        }, testTag = "typo_slant_slider")

        StudioLabeledSlider("Optical Size (opsz)", currentSpec.opticalSize, 8f..144f, "${currentSpec.opticalSize.roundToInt()}", {
            updateSpec(currentSpec.copy(opticalSize = it))
        })

        StudioLabeledSlider("Grade (GRAD)", currentSpec.grade, -50f..150f, "${currentSpec.grade.roundToInt()}", {
            updateSpec(currentSpec.copy(grade = it))
        })

        StudioLabeledSlider("Roundness (ROND)", currentSpec.roundness, 0f..100f, "${currentSpec.roundness.roundToInt()}", {
            updateSpec(currentSpec.copy(roundness = it))
        }, testTag = "typo_roundness_slider")

        Spacer(modifier = Modifier.height(2.dp))

        StudioLabeledSlider("Font Scale", currentSpec.sizeMultiplier, 0.75f..1.50f, "${(currentSpec.sizeMultiplier * 100f).roundToInt()}%", {
            updateSpec(currentSpec.copy(sizeMultiplier = it))
        })

        StudioLabeledSlider("Line Height", currentSpec.lineHeightMultiplier, 1.0f..1.75f, "${"%.2f".format(currentSpec.lineHeightMultiplier)}x", {
            updateSpec(currentSpec.copy(lineHeightMultiplier = it))
        })

        StudioLabeledSlider("Letter Spacing", currentSpec.letterSpacingSp, -0.5f..3.0f, "${"%.2f".format(currentSpec.letterSpacingSp)}sp", {
            updateSpec(currentSpec.copy(letterSpacingSp = it))
        })
    }
}
