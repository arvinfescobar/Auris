package com.example.ui.theme.materialyou

import androidx.compose.runtime.Immutable

enum class MaterialYouColorSource(val label: String) {
    DYNAMIC_WALLPAPER("Wallpaper Dynamic"),
    CURATED_PRESET("Curated Palette"),
    CUSTOM_PALETTE("Custom Palette")
}

enum class MaterialYouSchemeMode(val label: String) {
    FOLLOW_SYSTEM("Follow System"),
    LIGHT("Light"),
    DARK("Dark"),
    CUSTOM_LIGHT("Custom Light"),
    CUSTOM_DARK("Custom Dark")
}

enum class TypographyRole {
    HEADINGS,
    TRACK_TITLES,
    ARTIST_NAMES,
    ALBUM_NAMES,
    METADATA,
    CONTROLS
}

enum class ArtworkSurface(val label: String) {
    NOW_PLAYING("Now Playing"),
    TRACK_LIST("Track Lists"),
    ALBUM_GRID("Album Grid"),
    ARTIST_GRID("Artists Grid"),
    MINI_PLAYER("Mini-Player"),
    NEXT_TRACK_PREVIEW("Next Track Preview")
}

enum class ArtworkShape(val label: String) {
    SQUARE("Square"),
    ROUNDED_SQUARE("Rounded Square"),
    CIRCLE("Circle")
}

enum class ArtworkAlignment(val label: String) {
    START("Leading"),
    CENTER("Centered")
}

enum class ProgressBarStyle(val label: String) {
    THIN_LINEAR("Thin Linear"),
    THICK_LINEAR("Thick Linear"),
    ROUNDED_BAR("Rounded Bar"),
    M3_SLIDER("M3 Slider"),
    EXPRESSIVE_SLIDER("Expressive Slider"),
    SEGMENTED_INDICATOR("Segmented"),
    WAVEFORM_INSPIRED("Waveform")
}

enum class ProgressColorSource(val label: String) {
    THEME_PRIMARY("Theme"),
    ALBUM_ART_DERIVED("Album Art"),
    CUSTOM("Custom")
}

enum class ProgressThumbShape(val label: String) {
    PILL("Pill"),
    CIRCLE("Circle"),
    VERTICAL_BAR("Bar"),
    DIAMOND("Diamond"),
    NONE("Hidden")
}

enum class LibraryDensity(val label: String, val verticalPadDp: Float) {
    COMPACT("Compact", 6f),
    COMFORTABLE("Comfortable", 10f),
    SPACIOUS("Spacious", 15f)
}

enum class LibraryCardStyle(val label: String) {
    TONAL("Tonal"),
    OUTLINED("Outlined"),
    ELEVATED("Elevated"),
    TRANSPARENT("Transparent")
}

enum class LibraryArchetype(val label: String, val subtitle: String) {
    EDITORIAL("Editorial", "Expressive hero spotlight & curated shelves"),
    COMPACT("Compact", "High-density fast list & crisp spec chips"),
    VISUAL("Visual", "Art-forward masonry cards & wide rails"),
    MODULAR("Modular", "Segmented bento blocks & tonal sections"),
    MINIMAL("Minimal", "Quiet Swiss spacing with clean typography"),
    EXPRESSIVE("Expressive", "Bold pill ribbons & asymmetric showcases")
}

enum class LibraryDestination(val label: String) {
    HOME("Home"),
    TRACKS("Tracks"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    PLAYLISTS("Playlists"),
    GENRES("Genres"),
    FOLDERS("Folders"),
    SEARCH("Search")
}

enum class LibraryHomeSectionType(val label: String) {
    RECENTLY_PLAYED("Recently Played"),
    FEATURED_DISCOVERY("Local Discovery"),
    ALBUMS("Albums Showcase"),
    ARTISTS("Artists Spotlight"),
    PLAYLISTS("Playlists & Mixes"),
    GENRES("Genres Explorer"),
    FOLDERS("Storage Folders"),
    HI_RES_MASTERS("Hi-Res Masters"),
    TRACKS("Quick Tracks")
}

enum class LibrarySectionLayout(val label: String) {
    HORIZONTAL_CAROUSEL("Carousel"),
    HERO_CARD("Hero"),
    COMPACT_ROW("Compact Row"),
    TWO_COL_GRID("2-Col Grid"),
    LIST_STACK("List")
}

enum class LibraryNavBarStyle(val label: String) {
    FLOATING_CAPSULE("Floating Capsule"),
    TOP_SEGMENTED("Top Segmented"),
    SCROLLABLE_CHIPS("M3 Chips"),
    BOTTOM_BAR("Bottom Bar"),
    COLLAPSIBLE_DRAWER("Drawer Menu"),
    VERTICAL_SIDE_RAIL("Side Rail")
}

enum class LibraryTypographyRole(val label: String) {
    SCREEN_HEADER("Screen Header"),
    SECTION_TITLES("Section Titles"),
    ALBUM_TITLES("Album Titles"),
    ARTIST_NAMES("Artist Names"),
    TRACK_TITLES("Track Titles"),
    SECONDARY_METADATA("Metadata Specs"),
    BADGES_TAGS("Badges & Tags"),
    NAV_LABELS("Nav Labels")
}

@Immutable
data class LibraryHomeSectionConfig(
    val type: LibraryHomeSectionType,
    val visible: Boolean = true,
    val layout: LibrarySectionLayout = LibrarySectionLayout.HORIZONTAL_CAROUSEL,
    val maxItems: Int = 10
)

fun defaultLibraryHomeSections(): List<LibraryHomeSectionConfig> = listOf(
    LibraryHomeSectionConfig(LibraryHomeSectionType.RECENTLY_PLAYED, true, LibrarySectionLayout.HORIZONTAL_CAROUSEL, 8),
    LibraryHomeSectionConfig(LibraryHomeSectionType.FEATURED_DISCOVERY, true, LibrarySectionLayout.HERO_CARD, 6),
    LibraryHomeSectionConfig(LibraryHomeSectionType.ALBUMS, true, LibrarySectionLayout.TWO_COL_GRID, 8),
    LibraryHomeSectionConfig(LibraryHomeSectionType.ARTISTS, true, LibrarySectionLayout.HORIZONTAL_CAROUSEL, 10),
    LibraryHomeSectionConfig(LibraryHomeSectionType.HI_RES_MASTERS, true, LibrarySectionLayout.COMPACT_ROW, 6),
    LibraryHomeSectionConfig(LibraryHomeSectionType.GENRES, true, LibrarySectionLayout.HORIZONTAL_CAROUSEL, 10),
    LibraryHomeSectionConfig(LibraryHomeSectionType.PLAYLISTS, true, LibrarySectionLayout.LIST_STACK, 8),
    LibraryHomeSectionConfig(LibraryHomeSectionType.FOLDERS, false, LibrarySectionLayout.LIST_STACK, 6),
    LibraryHomeSectionConfig(LibraryHomeSectionType.TRACKS, true, LibrarySectionLayout.LIST_STACK, 10)
)

fun defaultLibraryCategoryOrder(): List<LibraryDestination> = listOf(
    LibraryDestination.HOME,
    LibraryDestination.TRACKS,
    LibraryDestination.ALBUMS,
    LibraryDestination.ARTISTS,
    LibraryDestination.PLAYLISTS,
    LibraryDestination.GENRES,
    LibraryDestination.FOLDERS,
    LibraryDestination.SEARCH
)

enum class MaterialYouButtonStyle(val label: String) {
    FILLED("Filled"),
    TONAL("Tonal"),
    OUTLINED("Outlined"),
    TEXT("Text-Only")
}

enum class MaterialYouNavStyle(val label: String) {
    FLOATING_PILL("Floating Pill"),
    DOCKED_M3_BAR("Docked M3 Bar")
}

enum class MaterialYouNavIndicatorShape(val label: String) {
    PILL("M3 Pill"),
    ROUNDED_SQUARE("Rounded"),
    CIRCLE("Circle")
}

enum class MaterialYouNavLabelMode(val label: String) {
    ALWAYS("Always"),
    SELECTED_ONLY("Selected"),
    ICONS_ONLY("Icons Only")
}

enum class MaterialYouTransportStyle(val label: String) {
    FILLED("Filled"),
    TONAL("Tonal"),
    OUTLINED("Outlined"),
    MINIMAL("Minimal")
}

enum class MaterialYouPlayShape(val label: String) {
    CIRCLE("Circle"),
    SQUIRCLE("Squircle"),
    ROUNDED_SQUARE("Rounded Square")
}

enum class MaterialYouSliderStyle(val label: String) {
    M3_STANDARD("M3 Standard"),
    EXPRESSIVE_WAVY("Expressive"),
    THICK_PILL("Thick Pill")
}

enum class AppIconVariant(
    val label: String,
    val subtitle: String,
    val aliasClassName: String
) {
    DEFAULT(
        label = "Cinencci Signature",
        subtitle = "Original obsidian emblem launcher icon",
        aliasClassName = "com.example.LauncherActivity"
    ),
    MATERIAL_YOU(
        label = "Material You Tonal",
        subtitle = "Dynamic tonal adaptive emblem & monochrome support",
        aliasClassName = "com.example.LauncherMaterialYou"
    ),
    MONOCHROME(
        label = "Minimal Monochrome",
        subtitle = "Clean high-contrast geometric glyph emblem",
        aliasClassName = "com.example.LauncherMonochrome"
    ),
    SAPPHIRE_STUDIO(
        label = "Studio Cobalt",
        subtitle = "Deep studio cobalt backdrop with platinum crest",
        aliasClassName = "com.example.LauncherStudioCobalt"
    )
}

enum class SplashLogoStyle(val label: String) {
    ORIGINAL("Original"),
    MATERIAL_YOU("Material You"),
    MONOCHROME("Monochrome"),
    CUSTOM_TINT("Custom Tint")
}

enum class SplashAlignment(val label: String) {
    CENTER("Centered"),
    UPPER_THIRD("Upper"),
    LOWER_THIRD("Lower")
}

enum class SplashBackgroundMode(val label: String) {
    THEME_SURFACE("Theme Surface"),
    DYNAMIC_ACCENT("Dynamic Tonal"),
    SOLID_DARK("Solid Dark"),
    SOLID_LIGHT("Solid Light"),
    CUSTOM("Custom Color")
}

enum class CinencciWidgetKind(val label: String, val description: String) {
    STUDIO("Studio Deck", "Editorial expanded deck with device-aware adaptive artwork"),
    GLASS("Expanded Now Playing", "Full glass deck with album line, shuffle & repeat"),
    COMPACT("Compact Playback", "Low-profile horizontal control strip"),
    COVER("Album Artwork", "Edge-to-edge cover art widget with scrim overlay"),
    FROST("Minimal Control", "Light frosted deck with high-contrast controls")
}

enum class WidgetButtonStyle(val label: String) {
    M3_TONAL("M3 Tonal"),
    FILLED("Filled Accent"),
    OUTLINED("Outlined")
}

enum class WidgetProgressStyle(val label: String) {
    ROUNDED("Rounded Bar"),
    HAIRLINE("Hairline"),
    HIDDEN("Hidden")
}

enum class WidgetArtworkFitMode(val label: String) {
    CROP("Fill Square (Crop)"),
    FIT("Fit Inside (No Crop)")
}

@Immutable
data class MaterialYouColorConfig(
    val sourceMode: MaterialYouColorSource = MaterialYouColorSource.DYNAMIC_WALLPAPER,
    val schemeMode: MaterialYouSchemeMode = MaterialYouSchemeMode.FOLLOW_SYSTEM,
    val presetSeedId: String = "cinencci_sapphire",
    val customPrimaryArgb: Long = 0xFF3B6B9EL,
    val customSecondaryArgb: Long = 0xFF54637AL,
    val customTertiaryArgb: Long = 0xFF7B578CL,
    val customBackgroundArgb: Long = 0xFF0E141CL,
    val customSurfaceArgb: Long = 0xFF161E28L,
    val customSurfaceVariantArgb: Long = 0xFF232E3BL,
    val customOutlineArgb: Long = 0xFF536378L,
    val customErrorArgb: Long = 0xFFE55353L,
    val customAccentArgb: Long = 0xFF7EC8FFL,
    val tonalIntensity: Float = 1.0f,
    val autoSyncWallpaper: Boolean = true
)

@Immutable
data class TypographyAxisSpec(
    val weight: Float = 500f,          // 100..1000
    val width: Float = 100f,           // 25..150
    val slant: Float = 0f,             // -10..0
    val opticalSize: Float = 16f,      // 8..144
    val grade: Float = 0f,             // -50..150
    val roundness: Float = 35f,        // 0..100
    val sizeMultiplier: Float = 1.0f,  // 0.75..1.50
    val lineHeightMultiplier: Float = 1.28f, // 1.0..1.75
    val letterSpacingSp: Float = 0f,   // -0.5..3.0
    val useGlobalAxes: Boolean = true
)

@Immutable
data class MaterialYouTypographyConfig(
    val globalAxes: TypographyAxisSpec = TypographyAxisSpec(),
    val headings: TypographyAxisSpec = TypographyAxisSpec(weight = 700f, opticalSize = 24f, roundness = 50f),
    val trackTitles: TypographyAxisSpec = TypographyAxisSpec(weight = 650f, opticalSize = 20f, roundness = 45f),
    val artistNames: TypographyAxisSpec = TypographyAxisSpec(weight = 450f, opticalSize = 14f, roundness = 30f),
    val albumNames: TypographyAxisSpec = TypographyAxisSpec(weight = 450f, opticalSize = 14f, roundness = 30f),
    val metadata: TypographyAxisSpec = TypographyAxisSpec(weight = 520f, opticalSize = 11f, roundness = 25f),
    val controls: TypographyAxisSpec = TypographyAxisSpec(weight = 620f, opticalSize = 14f, roundness = 40f)
) {
    fun specFor(role: TypographyRole): TypographyAxisSpec {
        val roleSpec = when (role) {
            TypographyRole.HEADINGS -> headings
            TypographyRole.TRACK_TITLES -> trackTitles
            TypographyRole.ARTIST_NAMES -> artistNames
            TypographyRole.ALBUM_NAMES -> albumNames
            TypographyRole.METADATA -> metadata
            TypographyRole.CONTROLS -> controls
        }
        return if (roleSpec.useGlobalAxes) {
            globalAxes.copy(
                weight = (globalAxes.weight + (roleSpec.weight - 500f) * 0.45f).coerceIn(100f, 1000f),
                opticalSize = roleSpec.opticalSize,
                sizeMultiplier = (globalAxes.sizeMultiplier * roleSpec.sizeMultiplier).coerceIn(0.75f, 1.50f)
            )
        } else {
            roleSpec
        }
    }
}

@Immutable
data class ArtworkSurfaceStyle(
    val sizeScale: Float = 1.0f,          // 0.70..1.35
    val shape: ArtworkShape = ArtworkShape.ROUNDED_SQUARE,
    val cornerRadiusDp: Float = 16f,      // 0..36
    val shadowElevationDp: Float = 8f,    // 0..28
    val containerBgArgb: Long? = null,
    val edgeToEdge: Boolean = false,
    val gridColumnsOverride: Int = 0,     // 0 = Auto, 2..4
    val paddingDp: Float = 4f,            // 0..20
    val alignment: ArtworkAlignment = ArtworkAlignment.CENTER,
    val preserveAspectRatio: Boolean = true
)

@Immutable
data class MaterialYouArtworkConfig(
    val nowPlaying: ArtworkSurfaceStyle = ArtworkSurfaceStyle(cornerRadiusDp = 24f, shadowElevationDp = 16f, paddingDp = 0f),
    val trackList: ArtworkSurfaceStyle = ArtworkSurfaceStyle(cornerRadiusDp = 12f, shadowElevationDp = 2f, paddingDp = 0f),
    val albumGrid: ArtworkSurfaceStyle = ArtworkSurfaceStyle(cornerRadiusDp = 16f, shadowElevationDp = 4f, gridColumnsOverride = 0, paddingDp = 0f),
    val artistGrid: ArtworkSurfaceStyle = ArtworkSurfaceStyle(shape = ArtworkShape.ROUNDED_SQUARE, cornerRadiusDp = 16f, shadowElevationDp = 4f, gridColumnsOverride = 0, paddingDp = 0f),
    val miniPlayer: ArtworkSurfaceStyle = ArtworkSurfaceStyle(cornerRadiusDp = 12f, shadowElevationDp = 2f, paddingDp = 0f),
    val nextTrackPreview: ArtworkSurfaceStyle = ArtworkSurfaceStyle(cornerRadiusDp = 14f, shadowElevationDp = 3f, paddingDp = 0f)
) {
    fun forSurface(surface: ArtworkSurface): ArtworkSurfaceStyle = when (surface) {
        ArtworkSurface.NOW_PLAYING -> nowPlaying
        ArtworkSurface.TRACK_LIST -> trackList
        ArtworkSurface.ALBUM_GRID -> albumGrid
        ArtworkSurface.ARTIST_GRID -> artistGrid
        ArtworkSurface.MINI_PLAYER -> miniPlayer
        ArtworkSurface.NEXT_TRACK_PREVIEW -> nextTrackPreview
    }

    fun updateSurface(surface: ArtworkSurface, transform: (ArtworkSurfaceStyle) -> ArtworkSurfaceStyle): MaterialYouArtworkConfig =
        when (surface) {
            ArtworkSurface.NOW_PLAYING -> copy(nowPlaying = transform(nowPlaying))
            ArtworkSurface.TRACK_LIST -> copy(trackList = transform(trackList))
            ArtworkSurface.ALBUM_GRID -> copy(albumGrid = transform(albumGrid))
            ArtworkSurface.ARTIST_GRID -> copy(artistGrid = transform(artistGrid))
            ArtworkSurface.MINI_PLAYER -> copy(miniPlayer = transform(miniPlayer))
            ArtworkSurface.NEXT_TRACK_PREVIEW -> copy(nextTrackPreview = transform(nextTrackPreview))
        }
}

@Immutable
data class MaterialYouProgressBarConfig(
    val style: ProgressBarStyle = ProgressBarStyle.EXPRESSIVE_SLIDER,
    val colorSource: ProgressColorSource = ProgressColorSource.THEME_PRIMARY,
    val customActiveArgb: Long = 0xFF6750A4L,
    val customInactiveArgb: Long = 0x4479747EL,
    val thumbSizeDp: Float = 18f,          // 8..28
    val thumbShape: ProgressThumbShape = ProgressThumbShape.PILL,
    val trackThicknessDp: Float = 6f,      // 2..14
    val cornerRadiusDp: Float = 6f,        // 0..12
    val showWaveformTicks: Boolean = false
)

@Immutable
data class MaterialYouLibraryConfig(
    val albumGridColumns: Int = 0,         // 0 = Auto, 2..4
    val artistGridColumns: Int = 0,        // 0 = Auto, 2..4
    val itemSpacingDp: Float = 8f,         // 2..18
    val cardPaddingDp: Float = 12f,        // 6..20
    val density: LibraryDensity = LibraryDensity.COMFORTABLE,
    val cardStyle: LibraryCardStyle = LibraryCardStyle.TONAL,
    val cardCornerRadiusDp: Float = 20f,   // 4..28
    val cardElevationDp: Float = 2f,       // 0..16
    val customCardContainerArgb: Long? = null,
    val edgeToEdgeArtwork: Boolean = false,
    val showTrackTitle: Boolean = true,
    val showTrackArtist: Boolean = true,
    val showTrackAlbum: Boolean = true,
    val showDuration: Boolean = true,
    val showSampleRate: Boolean = true,
    val showBitDepth: Boolean = true,
    val showCodec: Boolean = true,
    val showDynamicRange: Boolean = true,
    val showSearchBar: Boolean = true,
    val showCategoryTabs: Boolean = true,
    val showSortFilterControls: Boolean = true,
    val showAlphabetScroller: Boolean = true,
    val showLayoutSwitch: Boolean = true,
    val showSectionHeadings: Boolean = true,
    val archetype: LibraryArchetype = LibraryArchetype.EDITORIAL,
    val defaultDestination: LibraryDestination = LibraryDestination.HOME,
    val navBarStyle: LibraryNavBarStyle = LibraryNavBarStyle.FLOATING_CAPSULE,
    val categoryOrder: List<LibraryDestination> = defaultLibraryCategoryOrder(),
    val homeSections: List<LibraryHomeSectionConfig> = defaultLibraryHomeSections(),
    val useRealDynamicCoverTint: Boolean = true,
    val enableEditorialHero: Boolean = true,
    val heroCornerRadiusDp: Float = 28f,
    val showPlayAllFab: Boolean = true,
    val showQuickFilterChips: Boolean = true,
    val showGenreChips: Boolean = true,
    val showRecentSearches: Boolean = true,
    val typographySpecs: Map<LibraryTypographyRole, TypographyAxisSpec> = emptyMap()
)

@Immutable
data class MaterialYouComponentConfig(
    val buttonStyle: MaterialYouButtonStyle = MaterialYouButtonStyle.TONAL,
    val buttonCornerRadiusDp: Float = 16f,
    val buttonElevationDp: Float = 1f,
    val customButtonBgArgb: Long? = null,
    val customButtonFgArgb: Long? = null,
    val switchShowThumbIcon: Boolean = true,
    val customSwitchCheckedTrackArgb: Long? = null,
    val customSwitchCheckedThumbArgb: Long? = null,
    val customSwitchUncheckedTrackArgb: Long? = null,
    val navStyle: MaterialYouNavStyle = MaterialYouNavStyle.DOCKED_M3_BAR,
    val navIndicatorShape: MaterialYouNavIndicatorShape = MaterialYouNavIndicatorShape.PILL,
    val navLabelMode: MaterialYouNavLabelMode = MaterialYouNavLabelMode.ALWAYS,
    val navIconSizeDp: Float = 22f,
    val customNavBgArgb: Long? = null,
    val customNavIndicatorArgb: Long? = null,
    val customNavActiveArgb: Long? = null,
    val customNavInactiveArgb: Long? = null,
    val searchCornerRadiusDp: Float = 24f,
    val customSearchBgArgb: Long? = null,
    val customSearchBorderArgb: Long? = null,
    val customSearchTextArgb: Long? = null,
    val customSearchIconArgb: Long? = null,
    val transportStyle: MaterialYouTransportStyle = MaterialYouTransportStyle.TONAL,
    val playButtonShape: MaterialYouPlayShape = MaterialYouPlayShape.SQUIRCLE,
    val playButtonSizeDp: Float = 68f,
    val transportIconSizeDp: Float = 28f,
    val transportSpacingDp: Float = 8f,
    val customTransportActiveArgb: Long? = null,
    val customTransportInactiveArgb: Long? = null,
    val sliderStyle: MaterialYouSliderStyle = MaterialYouSliderStyle.M3_STANDARD
)

@Immutable
data class MaterialYouAppIconConfig(
    val variant: AppIconVariant = AppIconVariant.DEFAULT,
    val monochromeThemedTint: Boolean = true,
    val previewAccentArgb: Long? = null
)

@Immutable
data class MaterialYouSplashConfig(
    val logoStyle: SplashLogoStyle = SplashLogoStyle.MATERIAL_YOU,
    val customLogoTintArgb: Long? = null,
    val logoSizeDp: Float = 168f,
    val alignment: SplashAlignment = SplashAlignment.CENTER,
    val backgroundMode: SplashBackgroundMode = SplashBackgroundMode.THEME_SURFACE,
    val customBackgroundArgb: Long? = null,
    val subtleMotionEnabled: Boolean = true,
    val fastLaunchEnabled: Boolean = true
)

@Immutable
data class SingleWidgetConfig(
    val syncWithMaterialYouTheme: Boolean = true,
    val customBgArgb: Long? = null,
    val bgTransparency: Float = 0.94f,
    val cornerRadiusDp: Float = 24f,
    val artworkSizeScale: Float = 1.0f,
    val artworkCornerRadiusDp: Float = 16f,
    val artworkCircle: Boolean = false,
    val textScale: Float = 1.0f,
    val customTitleArgb: Long? = null,
    val customSubtitleArgb: Long? = null,
    val buttonStyle: WidgetButtonStyle = WidgetButtonStyle.M3_TONAL,
    val customControlTintArgb: Long? = null,
    val customPlayBgArgb: Long? = null,
    val progressStyle: WidgetProgressStyle = WidgetProgressStyle.ROUNDED,
    val customProgressArgb: Long? = null,
    val paddingDp: Float = 14f,
    val showAlbumInfo: Boolean = true,
    val showShuffleRepeat: Boolean = true,
    val hd1080pArtwork: Boolean = true,
    val artworkFitMode: WidgetArtworkFitMode = WidgetArtworkFitMode.CROP
)

@Immutable
data class MaterialYouWidgetsConfig(
    val studio: SingleWidgetConfig = SingleWidgetConfig(hd1080pArtwork = true),
    val glass: SingleWidgetConfig = SingleWidgetConfig(hd1080pArtwork = true),
    val compact: SingleWidgetConfig = SingleWidgetConfig(cornerRadiusDp = 28f, hd1080pArtwork = false, showAlbumInfo = false, showShuffleRepeat = false),
    val cover: SingleWidgetConfig = SingleWidgetConfig(hd1080pArtwork = true, showAlbumInfo = false, showShuffleRepeat = false),
    val frost: SingleWidgetConfig = SingleWidgetConfig(hd1080pArtwork = true)
) {
    fun forKind(kind: CinencciWidgetKind): SingleWidgetConfig = when (kind) {
        CinencciWidgetKind.STUDIO -> studio
        CinencciWidgetKind.GLASS -> glass
        CinencciWidgetKind.COMPACT -> compact
        CinencciWidgetKind.COVER -> cover
        CinencciWidgetKind.FROST -> frost
    }

    fun updateKind(kind: CinencciWidgetKind, transform: (SingleWidgetConfig) -> SingleWidgetConfig): MaterialYouWidgetsConfig =
        when (kind) {
            CinencciWidgetKind.STUDIO -> copy(studio = transform(studio))
            CinencciWidgetKind.GLASS -> copy(glass = transform(glass))
            CinencciWidgetKind.COMPACT -> copy(compact = transform(compact))
            CinencciWidgetKind.COVER -> copy(cover = transform(cover))
            CinencciWidgetKind.FROST -> copy(frost = transform(frost))
        }
}

@Immutable
data class MaterialYouConfig(
    val color: MaterialYouColorConfig = MaterialYouColorConfig(),
    val typography: MaterialYouTypographyConfig = MaterialYouTypographyConfig(),
    val artwork: MaterialYouArtworkConfig = MaterialYouArtworkConfig(),
    val progressBar: MaterialYouProgressBarConfig = MaterialYouProgressBarConfig(),
    val library: MaterialYouLibraryConfig = MaterialYouLibraryConfig(),
    val components: MaterialYouComponentConfig = MaterialYouComponentConfig(),
    val appIcon: MaterialYouAppIconConfig = MaterialYouAppIconConfig(),
    val splash: MaterialYouSplashConfig = MaterialYouSplashConfig(),
    val widgets: MaterialYouWidgetsConfig = MaterialYouWidgetsConfig()
)

@Immutable
data class MaterialYouProfile(
    val id: String,
    val name: String,
    val isBuiltIn: Boolean = false,
    val schemaVersion: Int = CURRENT_PROFILE_SCHEMA_VERSION,
    val updatedAtMs: Long = 0L,
    val config: MaterialYouConfig = MaterialYouConfig()
) {
    companion object {
        const val CURRENT_PROFILE_SCHEMA_VERSION = 1
    }
}
