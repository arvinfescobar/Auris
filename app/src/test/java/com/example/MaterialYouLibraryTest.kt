package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.PlaylistWithCount
import com.example.data.model.Track
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.librarymy.groupGenresFromTracks
import com.example.ui.screens.librarymy.resolveHiResMasters
import com.example.ui.screens.librarymy.resolveRecentlyPlayedTracks
import com.example.ui.screens.studio.library.MaterialYouLibraryStudioSheet
import com.example.ui.theme.CinencciTheme
import com.example.ui.theme.materialyou.LibraryArchetype
import com.example.ui.theme.materialyou.LibraryDestination
import com.example.ui.theme.materialyou.LibraryHomeSectionConfig
import com.example.ui.theme.materialyou.LibraryHomeSectionType
import com.example.ui.theme.materialyou.LibraryNavBarStyle
import com.example.ui.theme.materialyou.LibrarySectionLayout
import com.example.ui.theme.materialyou.LibraryTypographyRole
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouLibraryConfig
import com.example.ui.theme.materialyou.MaterialYouProfile
import com.example.ui.theme.materialyou.MaterialYouRepository
import com.example.ui.theme.materialyou.ProfileImportResult
import com.example.ui.theme.materialyou.TypographyAxisSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MaterialYouLibraryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private val sampleTracks = listOf(
        Track(
            id = 101L,
            uri = "content://local/101",
            filePath = "/storage/Music/Ambient/Dawn.flac",
            title = "Morning Light",
            artist = "Clara Jensen",
            album = "Quiet Studies",
            durationMs = 245_000L,
            sampleRate = 96000,
            bitDepth = 24,
            bitrateKbps = 2900,
            format = "FLAC",
            fileSizeBytes = 42_000_000L,
            signatureHash = "s101",
            genre = "Ambient"
        ),
        Track(
            id = 102L,
            uri = "content://local/102",
            filePath = "/storage/Music/Jazz/BlueNote.aiff",
            title = "Midnight Brass",
            artist = "Miles Quartet",
            album = "Velvet Sessions",
            durationMs = 310_000L,
            sampleRate = 192000,
            bitDepth = 24,
            bitrateKbps = 5200,
            format = "AIFF",
            fileSizeBytes = 68_000_000L,
            signatureHash = "s102",
            genre = "Jazz"
        ),
        Track(
            id = 103L,
            uri = "content://local/103",
            filePath = "/storage/Music/Pop/Walk.m4a",
            title = "City Rain",
            artist = "Clara Jensen",
            album = "Quiet Studies",
            durationMs = 190_000L,
            sampleRate = 44100,
            bitDepth = 16,
            bitrateKbps = 256,
            format = "AAC",
            fileSizeBytes = 6_000_000L,
            signatureHash = "s103",
            isHiRes = false,
            genre = "Ambient"
        )
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(MaterialYouRepository.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `library helpers derive real genres hi-res masters and recent history without mock entries`() {
        val genres = groupGenresFromTracks(sampleTracks)
        assertEquals(2, genres.size)
        assertEquals("Ambient", genres[0].name)
        assertEquals(2, genres[0].tracks.size)
        assertEquals("Jazz", genres[1].name)

        val hiRes = resolveHiResMasters(sampleTracks)
        assertEquals(listOf(102L, 101L), hiRes.map { it.id })

        val recent = resolveRecentlyPlayedTracks(sampleTracks, recentTrackIds = listOf(103L, 101L), currentTrack = null)
        assertEquals(listOf(103L, 101L), recent.map { it.id })
    }

    @Test
    fun `repository exports and imports new library redesign schema v1 accurately`() {
        val repo = MaterialYouRepository(context)
        val customLib = MaterialYouLibraryConfig(
            archetype = LibraryArchetype.VISUAL,
            defaultDestination = LibraryDestination.ALBUMS,
            navBarStyle = LibraryNavBarStyle.VERTICAL_SIDE_RAIL,
            categoryOrder = listOf(LibraryDestination.ALBUMS, LibraryDestination.HOME, LibraryDestination.GENRES),
            homeSections = listOf(
                LibraryHomeSectionConfig(LibraryHomeSectionType.GENRES, visible = true, layout = LibrarySectionLayout.TWO_COL_GRID, maxItems = 6)
            ),
            typographySpecs = mapOf(
                LibraryTypographyRole.SCREEN_HEADER to TypographyAxisSpec(weight = 820f, roundness = 75f, sizeMultiplier = 1.22f, useGlobalAxes = false)
            ),
            enableEditorialHero = false,
            showRecentSearches = false
        )
        repo.updateActiveConfig(MaterialYouConfig(library = customLib))

        val json = repo.exportActiveAsJson("Studio Visual")
        assertTrue(json.contains("\"schemaVersion\": ${MaterialYouProfile.CURRENT_PROFILE_SCHEMA_VERSION}"))

        val freshRepo = MaterialYouRepository(context)
        val result = freshRepo.importAndApplyJson(json)
        assertTrue(result is ProfileImportResult.Success)
        val imported = freshRepo.activeConfig.value.library
        assertEquals(LibraryArchetype.VISUAL, imported.archetype)
        assertEquals(LibraryDestination.ALBUMS, imported.defaultDestination)
        assertEquals(LibraryNavBarStyle.VERTICAL_SIDE_RAIL, imported.navBarStyle)
        assertEquals(LibraryDestination.ALBUMS, imported.categoryOrder.first())
        assertEquals(LibrarySectionLayout.TWO_COL_GRID, imported.homeSections.first().layout)
        assertEquals(820f, imported.typographySpecs[LibraryTypographyRole.SCREEN_HEADER]?.weight ?: 0f, 0.01f)
        assertEquals(false, imported.enableEditorialHero)
        assertEquals(false, imported.showRecentSearches)
    }

    @Test
    fun `obsidian dark and misty white isolate and never render material you library experience`() {
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true, isMaterialYou = false) {
                LibraryScreen(
                    tracks = sampleTracks,
                    playlists = emptyList(),
                    currentTrack = null,
                    isPlaying = false,
                    searchQuery = "",
                    onSearchChange = {},
                    onTrackClick = {},
                    onCreatePlaylist = {},
                    onDeletePlaylist = {},
                    onPlayTrackList = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("material_you_library_root").assertCountEquals(0)
        composeTestRule.onNodeWithTag("library_search_field").assertIsDisplayed()
    }

    @Test
    fun `material you renders redesigned library with editorial hero genres and real search history`() {
        var studioOpened = false
        composeTestRule.setContent {
            CinencciTheme(
                darkTheme = true,
                isMaterialYou = true,
                materialYouConfig = MaterialYouConfig(
                    library = MaterialYouLibraryConfig(
                        archetype = LibraryArchetype.EDITORIAL,
                        navBarStyle = LibraryNavBarStyle.FLOATING_CAPSULE,
                        defaultDestination = LibraryDestination.HOME
                    )
                )
            ) {
                LibraryScreen(
                    tracks = sampleTracks,
                    playlists = listOf(PlaylistWithCount(1L, "Evening Mix", 0L, 2)),
                    currentTrack = sampleTracks.first(),
                    isPlaying = true,
                    searchQuery = "",
                    recentTrackIds = listOf(102L),
                    recentSearchQueries = listOf("Clara"),
                    onSearchChange = {},
                    onTrackClick = {},
                    onCreatePlaylist = {},
                    onDeletePlaylist = {},
                    onPlayTrackList = { _, _ -> },
                    onOpenLibraryStudio = { studioOpened = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("material_you_library_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("my_library_editorial_hero").assertIsDisplayed()
        composeTestRule.onNodeWithTag("library_open_studio_button").performClick()
        assertTrue(studioOpened)

        composeTestRule.onNodeWithTag("my_nav_dest_genres").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("my_genres_grid").assertIsDisplayed()
        composeTestRule.onNodeWithText("Jazz").assertIsDisplayed()

        composeTestRule.onNodeWithTag("my_nav_dest_search").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("my_recent_search_clara").assertIsDisplayed()
    }

    @Test
    fun `dedicated 10-category library studio updates config and switches phone tablet live preview`() {
        var latestConfig by mutableStateOf(MaterialYouConfig())
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true, isMaterialYou = true, materialYouConfig = latestConfig) {
                MaterialYouLibraryStudioSheet(
                    activeConfig = latestConfig,
                    sampleTracks = sampleTracks,
                    onConfigChange = { latestConfig = it },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("material_you_library_studio_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Live Preview (Phone)").assertIsDisplayed()

        composeTestRule.onNodeWithTag("library_studio_preview_device_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Live Preview (Tablet)").assertIsDisplayed()

        composeTestRule.onNodeWithTag("library_archetype_expressive").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(LibraryArchetype.EXPRESSIVE, latestConfig.library.archetype)

        composeTestRule.onNodeWithTag("library_studio_tab_navigation").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_nav_style_vertical_side_rail").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(LibraryNavBarStyle.VERTICAL_SIDE_RAIL, latestConfig.library.navBarStyle)
    }
}
