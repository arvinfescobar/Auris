package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.example.audio.engine.AudiophileSettings
import com.example.ui.components.AudioEngineeringGlossaryCatalog
import com.example.ui.components.computeEngineTypeMetrics
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CinencciTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h892dp-xxhdpi")
class EngineTypographyAndGlossaryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun adaptiveTypography_compensatesSmallFontAndDampsLargeFont() {
        val small = computeEngineTypeMetrics(0.8f)
        val normal = computeEngineTypeMetrics(1.0f)
        val large = computeEngineTypeMetrics(1.8f)

        assertTrue(small.isSmallFont)
        assertFalse(small.isLargeFont)
        assertFalse(normal.isSmallFont)
        assertFalse(normal.isLargeFont)
        assertFalse(normal.useStackedRows)

        assertTrue(large.isLargeFont)
        assertTrue(large.useStackedRows)
        assertTrue(large.isCompactToggle)
        assertEquals(1, large.minChipsPerRow)
        assertTrue(large.toggleScale < 1.0f)

        val uncompensatedSmallPx = normal.rowTitleSize.value * 0.8f
        val effectiveSmallPx = small.rowTitleSize.value * small.fontScale
        assertTrue(
            "Small font should boost readability above raw scaled size ($effectiveSmallPx vs $uncompensatedSmallPx)",
            effectiveSmallPx > uncompensatedSmallPx + 1.5f
        )

        val effectiveNormalPx = normal.rowTitleSize.value * normal.fontScale
        val effectiveLargePx = large.rowTitleSize.value * large.fontScale
        val uncompensatedLargePx = normal.rowTitleSize.value * 1.8f
        assertTrue(
            "Large font must remain noticeably larger than normal ($effectiveLargePx vs $effectiveNormalPx)",
            effectiveLargePx > effectiveNormalPx + 2.0f
        )
        assertTrue(
            "Large font should damp runaway blow-up ($effectiveLargePx vs $uncompensatedLargePx)",
            effectiveLargePx < uncompensatedLargePx
        )
    }

    @Test
    fun glossaryCatalog_containsAllRequiredEngineFeatureEntries() {
        val requiredIds = listOf(
            "audio_transport_transfer_engine",
            "library_startup_scanner",
            "raw_cover_art_mode",
            "audio_routing_preferences",
            "dsd_playback_engine",
            "adaptive_noise_shaping"
        )
        requiredIds.forEach { id ->
            val entry = AudioEngineeringGlossaryCatalog.entries.firstOrNull { it.id == id }
            assertNotNull("Missing required glossary entry: $id", entry)
            requireNotNull(entry)
            assertTrue("Entry $id must document purpose", entry.technicalExplanation.contains("Purpose:", ignoreCase = true))
            assertTrue("Entry $id must document operation", entry.technicalExplanation.contains("Operation:", ignoreCase = true))
            assertTrue("Entry $id must document limitations", entry.technicalExplanation.contains("Limitations:", ignoreCase = true))
            assertTrue("Entry $id relationToCinencci must not be blank", entry.relationToCinencci.isNotBlank())
        }
    }

    @Test
    fun settingsScreen_directGlossaryLinkOpensPreExpandedEntry() {
        composeTestRule.setContent {
            CinencciTheme {
                SettingsScreen(
                    settings = AudiophileSettings(),
                    onOutputEngineChange = {},
                    onToggleBitPerfect = {},
                    onToggleMmapExclusive = {},
                    onToggleBypassDsp = {},
                    onToggleGapless = {},
                    onLatencyProfileChange = {},
                    onToggleBypassVolume = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("glossary_link_dsd_playback_engine")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("audio_glossary_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("glossary_entry_dsd_playback_engine").assertIsDisplayed()
        composeTestRule.onNodeWithText("TECHNICAL EXPLANATION", substring = false).assertIsDisplayed()
        composeTestRule.onNodeWithText("RELATION TO CINENCCI", substring = false).assertIsDisplayed()
    }

    @Test
    fun settingsScreen_rendersCleanlyAtSmallFontScale() {
        assertSettingsControlsVisibleAtFontScale(0.85f)
    }

    @Test
    fun settingsScreen_rendersCleanlyAtLargeFontScale() {
        assertSettingsControlsVisibleAtFontScale(1.8f)
    }

    private fun assertSettingsControlsVisibleAtFontScale(scale: Float) {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = scale)) {
                CinencciTheme {
                    SettingsScreen(
                        settings = AudiophileSettings(),
                        onOutputEngineChange = {},
                        onToggleBitPerfect = {},
                        onToggleMmapExclusive = {},
                        onToggleBypassDsp = {},
                        onToggleGapless = {},
                        onLatencyProfileChange = {},
                        onToggleBypassVolume = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("settings_simple_mode_switch").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_raw_cover_art").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("engine_aaudio_mmap").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_transfer_engine").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dsd_mode_option_auto").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("noise_shaping_option_off").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("open_latency_profile_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("backup_export_button").performScrollTo().assertIsDisplayed()
    }
}
