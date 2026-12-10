package com.example

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.audio.dsp.DspPreferencesStore
import com.example.audio.engine.AppThemeMode
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.AudioRoutingPreference
import com.example.data.art.ArtworkManager
import com.example.ui.components.SplashScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.studio.MaterialYouStudioSheet
import com.example.ui.theme.AurisColors
import com.example.ui.theme.AurisTheme
import com.example.ui.theme.DarkAurisPalette
import com.example.ui.theme.LightAurisPalette
import com.example.ui.theme.materialyou.AppIconSwitcher
import com.example.ui.theme.materialyou.AppIconVariant
import com.example.ui.theme.materialyou.ArtworkShape
import com.example.ui.theme.materialyou.AurisMaterialYou
import com.example.ui.theme.materialyou.LibraryCardStyle
import com.example.ui.theme.materialyou.MaterialYouColorConfig
import com.example.ui.theme.materialyou.MaterialYouColorSource
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouRepository
import com.example.ui.theme.materialyou.MaterialYouSchemeMode
import com.example.ui.theme.materialyou.MaterialYouTypographyConfig
import com.example.ui.theme.materialyou.ProfileImportResult
import com.example.ui.theme.materialyou.ProgressBarStyle
import com.example.ui.theme.materialyou.TypographyAxisSpec
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.buildMaterialYouColorScheme
import com.example.ui.theme.materialyou.ensureContrastForeground
import com.example.ui.widget.AurisMusicWidgetProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MaterialYouStudioTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(MaterialYouRepository.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("auris_widget_state_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
        AurisMusicWidgetProvider.flushPendingArtworkJobsForTest()
        AurisMusicWidgetProvider.resetInMemoryStateForTest()
        ArtworkManager.clearMemoryCache()
        clearFileProviderStaticCacheForTest()
    }

    @After
    fun tearDown() {
        AurisMusicWidgetProvider.flushPendingArtworkJobsForTest()
        AurisMusicWidgetProvider.resetInMemoryStateForTest()
        ArtworkManager.clearMemoryCache()
        clearFileProviderStaticCacheForTest()
    }

    private fun clearFileProviderStaticCacheForTest() {
        try {
            val field = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
            field.isAccessible = true
            (field.get(null) as? MutableMap<*, *>)?.clear()
        } catch (_: Throwable) {
        }
    }

    @Test
    fun `json export import round trip preserves all categories and rejects invalid payloads`() {
        val repo = MaterialYouRepository(context)
        val engineStore = EnginePreferencesStore(context)
        engineStore.saveSettings(
            AudiophileSettings(
                isBitPerfectEnabled = true,
                routingPreference = AudioRoutingPreference.PREFER_USB_DAC
            )
        )

        val custom = MaterialYouConfig(
            color = MaterialYouColorConfig(
                sourceMode = MaterialYouColorSource.CUSTOM_PALETTE,
                schemeMode = MaterialYouSchemeMode.CUSTOM_DARK,
                customPrimaryArgb = 0xFF4F8FF7L,
                tonalIntensity = 1.25f
            ),
            typography = MaterialYouTypographyConfig(
                globalAxes = TypographyAxisSpec(
                    weight = 620f,
                    width = 112f,
                    slant = -4f,
                    opticalSize = 28f,
                    grade = 40f,
                    roundness = 75f
                )
            ),
            progressBar = com.example.ui.theme.materialyou.MaterialYouProgressBarConfig(
                style = ProgressBarStyle.WAVEFORM_INSPIRED,
                showWaveformTicks = true
            ),
            library = com.example.ui.theme.materialyou.MaterialYouLibraryConfig(
                cardStyle = LibraryCardStyle.OUTLINED,
                albumGridColumns = 3,
                showDynamicRange = false
            )
        )

        repo.updateActiveConfig(custom)
        val saved = repo.saveCurrentAsNewProfile("Midnight Reference")
        assertFalse(saved.isBuiltIn)

        val json = repo.exportActiveAsJson("Midnight Reference")
        assertTrue(json.contains("\"schemaVersion\": 1"))

        repo.restoreDefaultConfig()
        assertEquals(ProgressBarStyle.EXPRESSIVE_SLIDER, repo.activeConfig.value.progressBar.style)

        val imported = repo.importAndApplyJson(json)
        assertTrue(imported is ProfileImportResult.Success)
        assertEquals(ProgressBarStyle.WAVEFORM_INSPIRED, repo.activeConfig.value.progressBar.style)
        assertEquals(3, repo.activeConfig.value.library.albumGridColumns)
        assertFalse(repo.activeConfig.value.library.showDynamicRange)
        assertEquals(620f, repo.activeConfig.value.typography.globalAxes.weight, 0.5f)
        assertEquals(75f, repo.activeConfig.value.typography.globalAxes.roundness, 0.5f)

        // Malformed or invalid schema version must fail safely without mutating active config
        assertTrue(repo.importAndApplyJson("{bad json") is ProfileImportResult.Error)
        assertTrue(repo.importAndApplyJson("""{"schemaVersion": 999, "config": {}}""") is ProfileImportResult.Error)
        assertEquals(ProgressBarStyle.WAVEFORM_INSPIRED, repo.activeConfig.value.progressBar.style)

        // Audio Engine preferences remain strictly untouched
        val reloadedEngine = engineStore.loadSettings()
        assertTrue(reloadedEngine.isBitPerfectEnabled)
        assertEquals(AudioRoutingPreference.PREFER_USB_DAC, reloadedEngine.routingPreference)
    }

    @Test
    fun `profile CRUD duplicate rename delete and sanitization clamp out of bounds axes`() {
        val repo = MaterialYouRepository(context)
        val dirty = MaterialYouConfig(
            typography = MaterialYouTypographyConfig(
                globalAxes = TypographyAxisSpec(
                    weight = 9999f,
                    width = 5f,
                    slant = -99f,
                    opticalSize = 400f,
                    grade = 999f,
                    roundness = -20f
                )
            )
        )
        repo.updateActiveConfig(dirty)
        val sanitized = repo.activeConfig.value.typography.globalAxes
        assertEquals(1000f, sanitized.weight, 0.01f)
        assertEquals(25f, sanitized.width, 0.01f)
        assertEquals(-10f, sanitized.slant, 0.01f)
        assertEquals(144f, sanitized.opticalSize, 0.01f)
        assertEquals(150f, sanitized.grade, 0.01f)
        assertEquals(0f, sanitized.roundness, 0.01f)

        val p1 = repo.saveCurrentAsNewProfile("Stage One")
        val dup = repo.duplicateProfile(p1.id, "Stage Two")
        assertNotNull(dup)
        assertTrue(repo.renameUserProfile(dup!!.id, "Stage Two Renamed"))
        assertTrue(repo.profiles.value.any { it.id == dup.id && it.name == "Stage Two Renamed" })
        assertTrue(repo.deleteUserProfile(dup.id))
        assertFalse(repo.profiles.value.any { it.id == dup.id })
        // Built-in profiles cannot be deleted
        assertFalse(repo.deleteUserProfile(MaterialYouRepository.BUILTIN_DYNAMIC_ID))
    }

    @Test
    fun `contrast safeguard enforces readable foreground on arbitrary custom backgrounds`() {
        val brightYellow = Color(0xFFFFEE58)
        val darkInk = ensureContrastForeground(brightYellow)
        val ratioBright = contrastRatio(darkInk, brightYellow)
        assertTrue("Expected >= 4.5 contrast on bright yellow, got $ratioBright", ratioBright >= 4.5f)

        val deepIndigo = Color(0xFF10172A)
        val lightInk = ensureContrastForeground(deepIndigo)
        val ratioDark = contrastRatio(lightInk, deepIndigo)
        assertTrue("Expected >= 4.5 contrast on deep indigo, got $ratioDark", ratioDark >= 4.5f)

        val (customLight, _) = buildMaterialYouColorScheme(
            colorConfig = MaterialYouColorConfig(
                sourceMode = MaterialYouColorSource.CUSTOM_PALETTE,
                schemeMode = MaterialYouSchemeMode.CUSTOM_LIGHT,
                customPrimaryArgb = 0xFF3E6BA8L,
                customBackgroundArgb = 0xFF0A0A0AL
            ),
            systemDark = true
        )
        assertTrue("Custom Light polarity should calibrate background to light", customLight.background.luminance() > 0.5f)
    }

    @Test
    fun `obsidian dark and misty white themes stay isolated from material you runtime`() {
        var mode by mutableIntStateOf(0)
        var observedActive = false
        var observedAccent = Color.Transparent
        var observedSurface = Color.Transparent

        composeTestRule.setContent {
            val isDark = mode != 1
            val isMy = mode == 2
            AurisTheme(
                darkTheme = isDark,
                isMaterialYou = isMy,
                materialYouConfig = MaterialYouConfig()
            ) {
                observedActive = AurisMaterialYou.isActive
                observedAccent = AurisColors.electricCyan
                observedSurface = AurisColors.elevatedSurface
            }
        }
        composeTestRule.waitForIdle()
        assertFalse(observedActive)
        assertEquals(DarkAurisPalette.electricCyan, observedAccent)

        mode = 1
        composeTestRule.waitForIdle()
        assertFalse(observedActive)
        assertEquals(LightAurisPalette.elevatedSurface, observedSurface)

        mode = 2
        composeTestRule.waitForIdle()
        assertTrue(observedActive)
    }

    @Test
    fun `material you studio sheet renders live preview, switches tabs, and supports undo`() {
        var latestConfig = MaterialYouConfig()
        var studioDismissed = false

        composeTestRule.setContent {
            AurisTheme(darkTheme = true, isMaterialYou = true, materialYouConfig = latestConfig) {
                MaterialYouStudioSheet(
                    activeConfig = latestConfig,
                    profiles = MaterialYouRepository.builtInProfiles(),
                    activeProfileId = MaterialYouRepository.BUILTIN_DYNAMIC_ID,
                    currentTrack = null,
                    isPlaying = true,
                    onConfigChange = { latestConfig = it },
                    onRestoreDefault = { latestConfig = MaterialYouConfig() },
                    onApplyProfile = {},
                    onSaveProfile = { _, _ -> },
                    onUpdateProfile = { _, _ -> },
                    onDuplicateProfile = { _, _ -> },
                    onRenameProfile = { _, _ -> },
                    onDeleteProfile = {},
                    onExportJson = { "{}" },
                    onImportJson = { ProfileImportResult.Error("none") },
                    onSelectAppIcon = {},
                    onRefreshWidgets = {},
                    onDismiss = { studioDismissed = true }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("material_you_studio_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_live_preview_card").assertIsDisplayed()

        // Toggle artwork shape inside Artwork tab and verify live apply + Undo
        composeTestRule.onNodeWithTag("studio_tab_artwork").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("artwork_shape_circle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(ArtworkShape.CIRCLE, latestConfig.artwork.nowPlaying.shape)

        composeTestRule.onNodeWithTag("studio_undo_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(ArtworkShape.ROUNDED_SQUARE, latestConfig.artwork.nowPlaying.shape)

        // Visit Widgets & Profiles tabs cleanly
        composeTestRule.onNodeWithTag("studio_tab_widgets").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("push_widget_update_button").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("studio_tab_profiles").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("close_studio_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(studioDismissed)
    }

    @Test
    fun `settings screen shows material you appearance card and launches studio`() {
        var openStudioCount = 0
        val settings = AudiophileSettings(themeMode = AppThemeMode.MATERIAL_YOU)

        composeTestRule.setContent {
            AurisTheme(darkTheme = true, isMaterialYou = true, materialYouConfig = MaterialYouConfig()) {
                SettingsScreen(
                    settings = settings,
                    onOutputEngineChange = {},
                    onToggleBitPerfect = {},
                    onToggleMmapExclusive = {},
                    onToggleBypassDsp = {},
                    onToggleGapless = {},
                    onLatencyProfileChange = {},
                    onToggleBypassVolume = {},
                    onOpenMaterialYouStudio = { openStudioCount++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("open_material_you_studio_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, openStudioCount)
    }

    @Test
    fun `splash screen renders material you variant when active and original when inactive`() {
        composeTestRule.setContent {
            AurisTheme(darkTheme = true, isMaterialYou = true, materialYouConfig = MaterialYouConfig()) {
                SplashScreen(onSplashFinished = {})
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auris_material_you_splash").assertIsDisplayed()
    }

    @Test
    fun `widget uses adaptive device-aware artwork resolution without upscaling or forcing 1080p and switches app icon aliases`() {
        val tempDir = File(context.cacheDir, "my_widget_adaptive_test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val largeBmp = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888).apply {
                eraseColor(AndroidColor.rgb(42, 92, 168))
            }
            val bytes = ByteArrayOutputStream().use { out ->
                largeBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
            largeBmp.recycle()
            val coverFile = File(tempDir, "cover.png").apply { writeBytes(bytes) }
            val originalBytesCopy = coverFile.readBytes()
            val trackFile = File(tempDir, "master.flac").apply { writeBytes(byteArrayOf(1, 2, 3)) }

            AurisMusicWidgetProvider.updatePlaybackState(
                context = context,
                title = "Studio Master Adaptive",
                artist = "Auris Ensemble",
                album = "Reference Sessions",
                isPlaying = true,
                artworkDrawable = null,
                artworkUri = coverFile.absolutePath,
                positionMs = 15_000L,
                durationMs = 180_000L,
                repeatMode = PlaybackRepeatMode.REPEAT_ALL,
                trackUri = trackFile.toURI().toString(),
                trackFilePath = trackFile.absolutePath,
                trackSignatureHash = "adaptive_sig"
            )
            AurisMusicWidgetProvider.flushPendingArtworkJobsForTest()

            val boundedBmp = AurisMusicWidgetProvider.getLastDecodedArtworkBitmapForTest()
            assertNotNull(boundedBmp)
            assertTrue(boundedBmp!!.width <= 288 && boundedBmp.height <= 288)
            assertEquals(boundedBmp.width, boundedBmp.height)

            val studioGeom = AurisMusicWidgetProvider.resolveGeometryForKindForTest(
                context = context,
                kind = com.example.ui.theme.materialyou.AurisWidgetKind.STUDIO
            )
            val compactGeom = AurisMusicWidgetProvider.resolveGeometryForKindForTest(
                context = context,
                kind = com.example.ui.theme.materialyou.AurisWidgetKind.COMPACT
            )
            assertTrue(
                "Studio widget resolution (${studioGeom.targetResolutionPx}) should exceed Compact pill (${compactGeom.targetResolutionPx})",
                studioGeom.targetResolutionPx > compactGeom.targetResolutionPx
            )
            assertTrue(
                "Default device geometry must adapt rather than forcing 1080p when screen/widget is smaller",
                studioGeom.targetResolutionPx <= 1080
            )

            // Larger resized widget options increase target resolution proportionally
            val enlargedOpts = android.os.Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 340)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 380)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 340)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 380)
            }
            val smallOpts = android.os.Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 200)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
            }
            val enlargedGeom = AurisMusicWidgetProvider.resolveGeometryForKindForTest(
                context = context,
                kind = com.example.ui.theme.materialyou.AurisWidgetKind.STUDIO,
                options = enlargedOpts
            )
            val compactStudioGeom = AurisMusicWidgetProvider.resolveGeometryForKindForTest(
                context = context,
                kind = com.example.ui.theme.materialyou.AurisWidgetKind.STUDIO,
                options = smallOpts
            )
            assertTrue(enlargedGeom.targetResolutionPx > compactStudioGeom.targetResolutionPx)

            val adaptiveUri = AurisMusicWidgetProvider.getLastHdArtworkUriForTest()
            assertNotNull("Expected adaptive FileProvider URI for widget", adaptiveUri)
            val stream = context.contentResolver.openInputStream(adaptiveUri!!)
            assertNotNull(stream)
            val decodedAdaptive = BitmapFactory.decodeStream(stream)
            stream?.close()
            assertNotNull(decodedAdaptive)
            assertEquals("Widget cover output must stay 1:1 square", decodedAdaptive!!.width, decodedAdaptive.height)
            assertTrue(decodedAdaptive.width <= 1080)
            decodedAdaptive.recycle()

            // Original media library artwork must remain byte-for-byte untouched
            assertTrue(coverFile.readBytes().contentEquals(originalBytesCopy))

            // Small original artwork (96x96) must NEVER be upscaled past its native dimensions
            val smallBmp = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888).apply {
                eraseColor(AndroidColor.rgb(180, 70, 90))
            }
            val smallFile = File(tempDir, "small_wide.png")
            smallFile.outputStream().use { smallBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            smallBmp.recycle()

            AurisMusicWidgetProvider.updatePlaybackState(
                context = context,
                title = "Small Wide Track",
                artist = "Auris Ensemble",
                album = "Pocket EP",
                isPlaying = false,
                artworkDrawable = null,
                artworkUri = smallFile.absolutePath,
                trackUri = trackFile.toURI().toString(),
                trackFilePath = trackFile.absolutePath,
                trackSignatureHash = "small_wide_sig"
            )
            AurisMusicWidgetProvider.flushPendingArtworkJobsForTest()
            val smallUri = AurisMusicWidgetProvider.getLastHdArtworkUriForTest()
            assertNotNull(smallUri)
            val smallDecoded = context.contentResolver.openInputStream(smallUri!!)?.use { BitmapFactory.decodeStream(it) }
            assertNotNull(smallDecoded)
            assertEquals(smallDecoded!!.width, smallDecoded.height)
            assertTrue("Must not upscale small cover art (${smallDecoded.width}px)", smallDecoded.width <= 96)
            smallDecoded.recycle()

            // Resize notification & refresh trigger work cleanly
            AurisMusicWidgetProvider.refreshAllWidgets(context)
            val mgr = AppWidgetManager.getInstance(context)
            AurisMusicWidgetProvider().onUpdate(context, mgr, intArrayOf(42))
            AurisMusicWidgetProvider().onAppWidgetOptionsChanged(context, mgr, 42, enlargedOpts)
            AurisMusicWidgetProvider.flushPendingArtworkJobsForTest()

            // Switch App Icon variant and verify component enabled state
            val switched = AppIconSwitcher.applyVariant(context, AppIconVariant.MATERIAL_YOU)
            assertTrue(switched)
            assertEquals(AppIconVariant.MATERIAL_YOU, AppIconSwitcher.getCurrentVariant(context))
            val pm = context.packageManager
            assertEquals(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                pm.getComponentEnabledSetting(ComponentName(context.packageName, AppIconVariant.MATERIAL_YOU.aliasClassName))
            )
            assertEquals(
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                pm.getComponentEnabledSetting(ComponentName(context.packageName, AppIconVariant.DEFAULT.aliasClassName))
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun contrastRatio(a: Color, b: Color): Float {
        val la = a.luminance() + 0.05f
        val lb = b.luminance() + 0.05f
        return max(la, lb) / min(la, lb)
    }
}
