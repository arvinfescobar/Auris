package com.example.ui.screens.studio

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.example.ui.theme.materialyou.MaterialYouButtonStyle
import com.example.ui.theme.materialyou.MaterialYouComponentConfig
import com.example.ui.theme.materialyou.MaterialYouNavIndicatorShape
import com.example.ui.theme.materialyou.MaterialYouNavLabelMode
import com.example.ui.theme.materialyou.MaterialYouNavStyle
import com.example.ui.theme.materialyou.MaterialYouPlayShape
import com.example.ui.theme.materialyou.MaterialYouProgressBarConfig
import com.example.ui.theme.materialyou.MaterialYouSliderStyle
import com.example.ui.theme.materialyou.MaterialYouTransportStyle
import com.example.ui.theme.materialyou.ProgressBarStyle
import com.example.ui.theme.materialyou.ProgressColorSource
import com.example.ui.theme.materialyou.ProgressThumbShape
import kotlin.math.roundToInt

@Composable
fun StudioComponentsSection(
    compConfig: MaterialYouComponentConfig,
    progressConfig: MaterialYouProgressBarConfig,
    onCompChange: (MaterialYouComponentConfig) -> Unit,
    onProgressChange: (MaterialYouProgressBarConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    StudioSectionCard(
        title = "Playback Progress Bar",
        subtitle = "7 seekbar expressions, thumb geometries, thickness & adaptive artwork tinting",
        onResetSection = { onProgressChange(MaterialYouProgressBarConfig()) },
        resetTestTag = "studio_reset_progressbar"
    ) {
        StudioChoiceChips(
            label = "Progress Bar Style",
            items = ProgressBarStyle.entries,
            selected = progressConfig.style,
            itemLabel = { it.label },
            onSelect = { onProgressChange(progressConfig.copy(style = it)) },
            scrollable = true,
            tagPrefix = "progress_style"
        )

        StudioChoiceChips(
            label = "Active Accent Source",
            items = ProgressColorSource.entries,
            selected = progressConfig.colorSource,
            itemLabel = { it.label },
            onSelect = { onProgressChange(progressConfig.copy(colorSource = it)) },
            tagPrefix = "progress_color_source"
        )

        StudioChoiceChips(
            label = "Thumb Shape",
            items = ProgressThumbShape.entries,
            selected = progressConfig.thumbShape,
            itemLabel = { it.label },
            onSelect = { onProgressChange(progressConfig.copy(thumbShape = it)) },
            scrollable = true,
            tagPrefix = "progress_thumb"
        )

        StudioLabeledSlider("Thumb Size", progressConfig.thumbSizeDp, 8f..28f, "${progressConfig.thumbSizeDp.roundToInt()} dp", {
            onProgressChange(progressConfig.copy(thumbSizeDp = it))
        })

        StudioLabeledSlider("Track Thickness", progressConfig.trackThicknessDp, 2f..14f, "${progressConfig.trackThicknessDp.roundToInt()} dp", {
            onProgressChange(progressConfig.copy(trackThicknessDp = it))
        })

        StudioLabeledSlider("Track Corner Radius", progressConfig.cornerRadiusDp, 0f..12f, "${progressConfig.cornerRadiusDp.roundToInt()} dp", {
            onProgressChange(progressConfig.copy(cornerRadiusDp = it))
        })

        StudioToggleRow(
            title = "Show Precision Reference Ticks",
            subtitle = "Render studio scrub tick marks along linear tracks",
            checked = progressConfig.showWaveformTicks,
            onCheckedChange = { onProgressChange(progressConfig.copy(showWaveformTicks = it)) }
        )

        if (progressConfig.colorSource == ProgressColorSource.CUSTOM) {
            StudioColorSwatchRow("Custom Active Fill", progressConfig.customActiveArgb, scheme.primary, false, { v ->
                v?.let { onProgressChange(progressConfig.copy(customActiveArgb = it)) }
            })
            StudioColorSwatchRow("Custom Inactive Track", progressConfig.customInactiveArgb, scheme.surfaceContainerHighest, false, { v ->
                v?.let { onProgressChange(progressConfig.copy(customInactiveArgb = it)) }
            })
        }
    }

    StudioSectionCard(
        title = "Playback Transport Controls & Sliders",
        subtitle = "Style Play/Pause container geometry, transport icons & DSP sliders",
        onResetSection = { onCompChange(MaterialYouComponentConfig()) },
        resetTestTag = "studio_reset_components"
    ) {
        StudioChoiceChips(
            label = "Transport Style",
            items = MaterialYouTransportStyle.entries,
            selected = compConfig.transportStyle,
            itemLabel = { it.label },
            onSelect = { onCompChange(compConfig.copy(transportStyle = it)) },
            tagPrefix = "transport_style"
        )

        StudioChoiceChips(
            label = "Play / Pause Button Shape",
            items = MaterialYouPlayShape.entries,
            selected = compConfig.playButtonShape,
            itemLabel = { it.label },
            onSelect = { onCompChange(compConfig.copy(playButtonShape = it)) },
            tagPrefix = "play_shape"
        )

        StudioLabeledSlider("Play Button Size", compConfig.playButtonSizeDp, 52f..80f, "${compConfig.playButtonSizeDp.roundToInt()} dp", {
            onCompChange(compConfig.copy(playButtonSizeDp = it))
        })

        StudioLabeledSlider("Skip Icon Size", compConfig.transportIconSizeDp, 20f..36f, "${compConfig.transportIconSizeDp.roundToInt()} dp", {
            onCompChange(compConfig.copy(transportIconSizeDp = it))
        })

        StudioLabeledSlider("Control Spacing", compConfig.transportSpacingDp, 0f..18f, if (compConfig.transportSpacingDp <= 0.5f) "Spread" else "${compConfig.transportSpacingDp.roundToInt()} dp", {
            onCompChange(compConfig.copy(transportSpacingDp = it))
        })

        StudioColorSwatchRow("Transport Active Color", compConfig.customTransportActiveArgb, scheme.primary, true, {
            onCompChange(compConfig.copy(customTransportActiveArgb = it))
        })

        StudioColorSwatchRow("Transport Inactive Color", compConfig.customTransportInactiveArgb, scheme.onSurfaceVariant, true, {
            onCompChange(compConfig.copy(customTransportInactiveArgb = it))
        })

        StudioChoiceChips(
            label = "Slider Expression",
            items = MaterialYouSliderStyle.entries,
            selected = compConfig.sliderStyle,
            itemLabel = { it.label },
            onSelect = { onCompChange(compConfig.copy(sliderStyle = it)) }
        )
    }

    StudioSectionCard(
        title = "Navigation Bar & Navigation Rail",
        subtitle = "Switch between docked Material 3 bar and floating pill chrome"
    ) {
        StudioChoiceChips(
            label = "Navigation Container Style",
            items = MaterialYouNavStyle.entries,
            selected = compConfig.navStyle,
            itemLabel = { it.label },
            onSelect = { onCompChange(compConfig.copy(navStyle = it)) },
            tagPrefix = "nav_style"
        )

        StudioChoiceChips(
            label = "Active Indicator Shape",
            items = MaterialYouNavIndicatorShape.entries,
            selected = compConfig.navIndicatorShape,
            itemLabel = { it.label },
            onSelect = { onCompChange(compConfig.copy(navIndicatorShape = it)) }
        )

        StudioChoiceChips(
            label = "Tab Labels",
            items = MaterialYouNavLabelMode.entries,
            selected = compConfig.navLabelMode,
            itemLabel = { it.label },
            onSelect = { onCompChange(compConfig.copy(navLabelMode = it)) }
        )

        StudioLabeledSlider("Nav Icon Size", compConfig.navIconSizeDp, 18f..28f, "${compConfig.navIconSizeDp.roundToInt()} dp", {
            onCompChange(compConfig.copy(navIconSizeDp = it))
        })

        StudioColorSwatchRow("Nav Background", compConfig.customNavBgArgb, scheme.surfaceContainer, true, {
            onCompChange(compConfig.copy(customNavBgArgb = it))
        })
        StudioColorSwatchRow("Nav Indicator Pill", compConfig.customNavIndicatorArgb, scheme.secondaryContainer, true, {
            onCompChange(compConfig.copy(customNavIndicatorArgb = it))
        })
        StudioColorSwatchRow("Nav Active Ink", compConfig.customNavActiveArgb, scheme.onSecondaryContainer, true, {
            onCompChange(compConfig.copy(customNavActiveArgb = it))
        })
        StudioColorSwatchRow("Nav Inactive Ink", compConfig.customNavInactiveArgb, scheme.onSurfaceVariant, true, {
            onCompChange(compConfig.copy(customNavInactiveArgb = it))
        })
    }

    StudioSectionCard(
        title = "Buttons, Switches & Search Field",
        subtitle = "Customize Material 3 controls and search chrome"
    ) {
        StudioChoiceChips(
            label = "Primary Button Style",
            items = MaterialYouButtonStyle.entries,
            selected = compConfig.buttonStyle,
            itemLabel = { it.label },
            onSelect = { onCompChange(compConfig.copy(buttonStyle = it)) }
        )
        StudioLabeledSlider("Button Corner Radius", compConfig.buttonCornerRadiusDp, 4f..28f, "${compConfig.buttonCornerRadiusDp.roundToInt()} dp", {
            onCompChange(compConfig.copy(buttonCornerRadiusDp = it))
        })
        StudioLabeledSlider("Button Elevation", compConfig.buttonElevationDp, 0f..12f, "${compConfig.buttonElevationDp.roundToInt()} dp", {
            onCompChange(compConfig.copy(buttonElevationDp = it))
        })
        StudioColorSwatchRow("Custom Button Fill", compConfig.customButtonBgArgb, scheme.primaryContainer, true, {
            onCompChange(compConfig.copy(customButtonBgArgb = it))
        })
        StudioColorSwatchRow("Custom Button Text", compConfig.customButtonFgArgb, scheme.onPrimaryContainer, true, {
            onCompChange(compConfig.copy(customButtonFgArgb = it))
        })

        StudioToggleRow("Show Checkmark Inside Checked Switches", null, compConfig.switchShowThumbIcon, {
            onCompChange(compConfig.copy(switchShowThumbIcon = it))
        })
        StudioColorSwatchRow("Switch Checked Track", compConfig.customSwitchCheckedTrackArgb, scheme.primary, true, {
            onCompChange(compConfig.copy(customSwitchCheckedTrackArgb = it))
        })
        StudioColorSwatchRow("Switch Checked Thumb", compConfig.customSwitchCheckedThumbArgb, scheme.onPrimary, true, {
            onCompChange(compConfig.copy(customSwitchCheckedThumbArgb = it))
        })
        StudioColorSwatchRow("Switch Unchecked Track", compConfig.customSwitchUncheckedTrackArgb, scheme.surfaceContainerHighest, true, {
            onCompChange(compConfig.copy(customSwitchUncheckedTrackArgb = it))
        })

        StudioLabeledSlider("Search Bar Corner Radius", compConfig.searchCornerRadiusDp, 6f..32f, "${compConfig.searchCornerRadiusDp.roundToInt()} dp", {
            onCompChange(compConfig.copy(searchCornerRadiusDp = it))
        })
        StudioColorSwatchRow("Search Container Fill", compConfig.customSearchBgArgb, scheme.surfaceContainerHigh, true, {
            onCompChange(compConfig.copy(customSearchBgArgb = it))
        })
        StudioColorSwatchRow("Search Outline Border", compConfig.customSearchBorderArgb, scheme.outlineVariant, true, {
            onCompChange(compConfig.copy(customSearchBorderArgb = it))
        })
        StudioColorSwatchRow("Search Text Color", compConfig.customSearchTextArgb, scheme.onSurface, true, {
            onCompChange(compConfig.copy(customSearchTextArgb = it))
        })
        StudioColorSwatchRow("Search Icon Tint", compConfig.customSearchIconArgb, scheme.onSurfaceVariant, true, {
            onCompChange(compConfig.copy(customSearchIconArgb = it))
        })
    }
}
