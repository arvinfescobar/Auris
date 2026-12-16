package com.example.ui.theme.materialyou

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

sealed class ProfileImportResult {
    data class Success(val profile: MaterialYouProfile) : ProfileImportResult()
    data class Error(val message: String) : ProfileImportResult()
}

/**
 * Independent local persistence for Material You appearance configuration & named JSON profiles.
 * Strictly isolated from Engine, playback queue, DSP, ANDE, and hardware audio preferences.
 */
class MaterialYouRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also { target ->
        migrateLegacyPrefsIfNeeded(appContext, target)
    }

    private val _activeConfig = MutableStateFlow(loadActiveConfig())
    val activeConfig: StateFlow<MaterialYouConfig> = _activeConfig.asStateFlow()

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<MaterialYouProfile>> = _profiles.asStateFlow()

    private val _activeProfileId = MutableStateFlow(
        prefs.getString(KEY_ACTIVE_PROFILE_ID, BUILTIN_DYNAMIC_ID) ?: BUILTIN_DYNAMIC_ID
    )
    val activeProfileId: StateFlow<String> = _activeProfileId.asStateFlow()

    fun updateActiveConfig(config: MaterialYouConfig) {
        val sanitized = sanitizeConfig(config)
        _activeConfig.value = sanitized
        prefs.edit()
            .putString(KEY_ACTIVE_CONFIG_JSON, serializeConfig(sanitized).toString())
            .apply()
    }

    fun restoreDefaultConfig(): MaterialYouConfig {
        val defaults = MaterialYouConfig()
        updateActiveConfig(defaults)
        _activeProfileId.value = BUILTIN_DYNAMIC_ID
        prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, BUILTIN_DYNAMIC_ID).apply()
        return defaults
    }

    fun applyProfile(profileId: String) {
        val match = _profiles.value.firstOrNull { it.id == profileId } ?: return
        _activeProfileId.value = match.id
        prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, match.id).apply()
        updateActiveConfig(match.config)
    }

    fun saveCurrentAsNewProfile(name: String): MaterialYouProfile {
        val cleanName = name.trim().ifBlank { "Custom Studio ${_profiles.value.count { !it.isBuiltIn } + 1}" }
        val profile = MaterialYouProfile(
            id = "user_${UUID.randomUUID()}",
            name = cleanName.take(48),
            isBuiltIn = false,
            schemaVersion = MaterialYouProfile.CURRENT_PROFILE_SCHEMA_VERSION,
            updatedAtMs = System.currentTimeMillis(),
            config = _activeConfig.value
        )
        val updated = _profiles.value + profile
        persistUserProfiles(updated)
        _activeProfileId.value = profile.id
        prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, profile.id).apply()
        return profile
    }

    fun duplicateProfile(sourceId: String, newName: String? = null): MaterialYouProfile? {
        val source = _profiles.value.firstOrNull { it.id == sourceId } ?: return null
        val dup = MaterialYouProfile(
            id = "user_${UUID.randomUUID()}",
            name = (newName?.trim()?.takeIf { it.isNotBlank() } ?: "${source.name} Copy").take(48),
            isBuiltIn = false,
            schemaVersion = MaterialYouProfile.CURRENT_PROFILE_SCHEMA_VERSION,
            updatedAtMs = System.currentTimeMillis(),
            config = sanitizeConfig(source.config)
        )
        persistUserProfiles(_profiles.value + dup)
        return dup
    }

    fun renameUserProfile(profileId: String, newName: String): Boolean {
        val trimmed = newName.trim().take(48)
        if (trimmed.isBlank()) return false
        val current = _profiles.value
        val idx = current.indexOfFirst { it.id == profileId && !it.isBuiltIn }
        if (idx < 0) return false
        val updated = current.toMutableList()
        updated[idx] = updated[idx].copy(name = trimmed, updatedAtMs = System.currentTimeMillis())
        persistUserProfiles(updated)
        return true
    }

    fun updateUserProfileWithActiveConfig(profileId: String): Boolean {
        val current = _profiles.value
        val idx = current.indexOfFirst { it.id == profileId && !it.isBuiltIn }
        if (idx < 0) return false
        val updated = current.toMutableList()
        updated[idx] = updated[idx].copy(
            config = _activeConfig.value,
            updatedAtMs = System.currentTimeMillis()
        )
        persistUserProfiles(updated)
        return true
    }

    fun deleteUserProfile(profileId: String): Boolean {
        val current = _profiles.value
        val target = current.firstOrNull { it.id == profileId && !it.isBuiltIn } ?: return false
        val updated = current.filterNot { it.id == target.id }
        persistUserProfiles(updated)
        if (_activeProfileId.value == target.id) {
            _activeProfileId.value = BUILTIN_DYNAMIC_ID
            prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, BUILTIN_DYNAMIC_ID).apply()
        }
        return true
    }

    fun exportActiveAsJson(profileName: String = "Cinencci Material You Studio"): String {
        val profile = MaterialYouProfile(
            id = "export_${UUID.randomUUID()}",
            name = profileName.trim().ifBlank { "Cinencci Material You" }.take(48),
            isBuiltIn = false,
            schemaVersion = MaterialYouProfile.CURRENT_PROFILE_SCHEMA_VERSION,
            updatedAtMs = System.currentTimeMillis(),
            config = _activeConfig.value
        )
        return exportProfileToJson(profile)
    }

    fun importAndApplyJson(jsonString: String): ProfileImportResult {
        return when (val parsed = importProfileFromJson(jsonString)) {
            is ProfileImportResult.Error -> parsed
            is ProfileImportResult.Success -> {
                val clean = parsed.profile.copy(
                    id = "user_${UUID.randomUUID()}",
                    isBuiltIn = false,
                    updatedAtMs = System.currentTimeMillis()
                )
                persistUserProfiles(_profiles.value + clean)
                _activeProfileId.value = clean.id
                prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, clean.id).apply()
                updateActiveConfig(clean.config)
                ProfileImportResult.Success(clean)
            }
        }
    }

    private fun loadActiveConfig(): MaterialYouConfig {
        val raw = prefs.getString(KEY_ACTIVE_CONFIG_JSON, null) ?: return MaterialYouConfig()
        return try {
            deserializeConfig(JSONObject(raw))
        } catch (_: Throwable) {
            MaterialYouConfig()
        }
    }

    private fun loadProfiles(): List<MaterialYouProfile> {
        val builtIns = builtInProfiles()
        val raw = prefs.getString(KEY_USER_PROFILES_JSON, null) ?: return builtIns
        val parsedUsers = try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    val cfgObj = obj.optJSONObject("config") ?: continue
                    if (name.isNotBlank()) {
                        add(
                            MaterialYouProfile(
                                id = obj.optString("id", "user_$i").ifBlank { "user_$i" },
                                name = name.take(48),
                                isBuiltIn = false,
                                schemaVersion = obj.optInt("schemaVersion", 1),
                                updatedAtMs = obj.optLong("updatedAtMs", 0L),
                                config = deserializeConfig(cfgObj)
                            )
                        )
                    }
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
        return builtIns + parsedUsers
    }

    private fun persistUserProfiles(allProfiles: List<MaterialYouProfile>) {
        _profiles.value = allProfiles
        val userOnly = allProfiles.filter { !it.isBuiltIn }
        val arr = JSONArray()
        userOnly.forEach { prof ->
            arr.put(
                JSONObject().apply {
                    put("id", prof.id)
                    put("name", prof.name)
                    put("schemaVersion", prof.schemaVersion)
                    put("updatedAtMs", prof.updatedAtMs)
                    put("config", serializeConfig(prof.config))
                }
            )
        }
        prefs.edit().putString(KEY_USER_PROFILES_JSON, arr.toString()).apply()
    }

    companion object {
        const val PREFS_NAME = "cinencci_material_you_studio_v1"
        private const val LEGACY_PREFS_NAME = "auris_material_you_studio_v1"
        private const val KEY_MIGRATED = "my_studio_legacy_migrated_v1"
        private const val KEY_ACTIVE_CONFIG_JSON = "active_config_json"
        private const val KEY_USER_PROFILES_JSON = "user_profiles_json"
        private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
        const val BUILTIN_DYNAMIC_ID = "builtin_dynamic_studio"

        private fun migrateLegacyPrefsIfNeeded(context: Context, target: android.content.SharedPreferences) {
            if (target.contains(KEY_MIGRATED) || target.contains(KEY_ACTIVE_CONFIG_JSON)) return
            val legacy = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            if (legacy.all.isNotEmpty()) {
                val editor = target.edit()
                for ((k, v) in legacy.all) {
                    when (v) {
                        is Boolean -> editor.putBoolean(k, v)
                        is Int -> editor.putInt(k, v)
                        is Long -> editor.putLong(k, v)
                        is Float -> editor.putFloat(k, v)
                        is String -> editor.putString(k, v)
                        is Set<*> -> @Suppress("UNCHECKED_CAST") editor.putStringSet(k, v as Set<String>)
                    }
                }
                editor.putBoolean(KEY_MIGRATED, true).apply()
            } else {
                target.edit().putBoolean(KEY_MIGRATED, true).apply()
            }
        }

        fun loadActiveConfigSnapshot(context: Context): MaterialYouConfig {
            val appCtx = context.applicationContext
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also {
                migrateLegacyPrefsIfNeeded(appCtx, it)
            }
            val raw = prefs.getString(KEY_ACTIVE_CONFIG_JSON, null) ?: return MaterialYouConfig()
            return try {
                deserializeConfig(JSONObject(raw))
            } catch (_: Throwable) {
                MaterialYouConfig()
            }
        }

        fun builtInProfiles(): List<MaterialYouProfile> = listOf(
            MaterialYouProfile(
                id = BUILTIN_DYNAMIC_ID,
                name = "Dynamic You (Default)",
                isBuiltIn = true,
                config = MaterialYouConfig()
            ),
            MaterialYouProfile(
                id = "builtin_expressive_rounded",
                name = "Expressive Pill Studio",
                isBuiltIn = true,
                config = MaterialYouConfig(
                    color = MaterialYouColorConfig(
                        sourceMode = MaterialYouColorSource.CURATED_PRESET,
                        schemeMode = MaterialYouSchemeMode.DARK,
                        presetSeedId = "violet_studio"
                    ),
                    typography = MaterialYouTypographyConfig(
                        globalAxes = TypographyAxisSpec(weight = 520f, roundness = 85f)
                    ),
                    artwork = MaterialYouArtworkConfig(
                        nowPlaying = ArtworkSurfaceStyle(cornerRadiusDp = 32f, shadowElevationDp = 18f),
                        albumGrid = ArtworkSurfaceStyle(cornerRadiusDp = 22f),
                        artistGrid = ArtworkSurfaceStyle(shape = ArtworkShape.CIRCLE, cornerRadiusDp = 28f)
                    ),
                    progressBar = MaterialYouProgressBarConfig(
                        style = ProgressBarStyle.EXPRESSIVE_SLIDER,
                        thumbShape = ProgressThumbShape.PILL,
                        trackThicknessDp = 8f,
                        thumbSizeDp = 22f
                    ),
                    components = MaterialYouComponentConfig(
                        playButtonShape = MaterialYouPlayShape.SQUIRCLE,
                        playButtonSizeDp = 72f,
                        navStyle = MaterialYouNavStyle.FLOATING_PILL
                    )
                )
            ),
            MaterialYouProfile(
                id = "builtin_editorial_daylight",
                name = "Editorial Daylight",
                isBuiltIn = true,
                config = MaterialYouConfig(
                    color = MaterialYouColorConfig(
                        sourceMode = MaterialYouColorSource.CURATED_PRESET,
                        schemeMode = MaterialYouSchemeMode.LIGHT,
                        presetSeedId = "botanical_sage"
                    ),
                    typography = MaterialYouTypographyConfig(
                        globalAxes = TypographyAxisSpec(weight = 480f, width = 96f, roundness = 20f)
                    ),
                    library = MaterialYouLibraryConfig(
                        cardStyle = LibraryCardStyle.OUTLINED,
                        cardCornerRadiusDp = 14f,
                        density = LibraryDensity.SPACIOUS
                    ),
                    progressBar = MaterialYouProgressBarConfig(
                        style = ProgressBarStyle.THIN_LINEAR,
                        thumbShape = ProgressThumbShape.CIRCLE,
                        trackThicknessDp = 3.5f
                    )
                )
            ),
            MaterialYouProfile(
                id = "builtin_audiophile_waveform",
                name = "Waveform Master",
                isBuiltIn = true,
                config = MaterialYouConfig(
                    color = MaterialYouColorConfig(
                        sourceMode = MaterialYouColorSource.CURATED_PRESET,
                        schemeMode = MaterialYouSchemeMode.DARK,
                        presetSeedId = "terracotta_warmth"
                    ),
                    progressBar = MaterialYouProgressBarConfig(
                        style = ProgressBarStyle.WAVEFORM_INSPIRED,
                        colorSource = ProgressColorSource.ALBUM_ART_DERIVED,
                        trackThicknessDp = 10f,
                        thumbShape = ProgressThumbShape.VERTICAL_BAR,
                        showWaveformTicks = true
                    ),
                    artwork = MaterialYouArtworkConfig(
                        nowPlaying = ArtworkSurfaceStyle(cornerRadiusDp = 10f, shadowElevationDp = 14f)
                    ),
                    library = MaterialYouLibraryConfig(
                        cardStyle = LibraryCardStyle.ELEVATED,
                        density = LibraryDensity.COMPACT
                    )
                )
            )
        )

        fun exportProfileToJson(profile: MaterialYouProfile): String {
            return JSONObject().apply {
                put("format", "cinencci.materialyou.profile")
                put("schemaVersion", MaterialYouProfile.CURRENT_PROFILE_SCHEMA_VERSION)
                put("name", profile.name)
                put("exportedAtMs", System.currentTimeMillis())
                put("config", serializeConfig(profile.config))
            }.toString(2)
        }

        fun importProfileFromJson(jsonString: String): ProfileImportResult {
            val trimmed = jsonString.trim()
            if (trimmed.isEmpty()) {
                return ProfileImportResult.Error("JSON input is empty.")
            }
            return try {
                val root = JSONObject(trimmed)
                val schema = root.optInt("schemaVersion", -1)
                if (schema !in 1..MaterialYouProfile.CURRENT_PROFILE_SCHEMA_VERSION) {
                    return ProfileImportResult.Error("Unsupported Material You profile schemaVersion: $schema")
                }
                val fmt = root.optString("format", "")
                if (fmt.isNotEmpty() && fmt != "cinencci.materialyou.profile" && fmt != "auris.materialyou.profile") {
                    return ProfileImportResult.Error("Invalid profile format header: $fmt")
                }
                val configObj = root.optJSONObject("config")
                    ?: return ProfileImportResult.Error("Missing 'config' object in profile JSON.")

                // Validate at least one expected Material You visual section exists so random JSON is rejected
                val hasKnownSection = listOf(
                    "color", "typography", "artwork", "progressBar", "library", "components"
                ).any { configObj.has(it) }
                if (!hasKnownSection) {
                    return ProfileImportResult.Error("Profile contains no recognizable Material You sections.")
                }

                val name = root.optString("name", "Imported Studio").trim().ifBlank { "Imported Studio" }.take(48)
                val parsedConfig = deserializeConfig(configObj)
                ProfileImportResult.Success(
                    MaterialYouProfile(
                        id = "imported_${UUID.randomUUID()}",
                        name = name,
                        isBuiltIn = false,
                        schemaVersion = schema,
                        updatedAtMs = System.currentTimeMillis(),
                        config = parsedConfig
                    )
                )
            } catch (e: Throwable) {
                ProfileImportResult.Error("Malformed profile JSON: ${e.message ?: "parse error"}")
            }
        }

        fun sanitizeConfig(c: MaterialYouConfig): MaterialYouConfig = c.copy(
            color = c.color.copy(tonalIntensity = c.color.tonalIntensity.coerceIn(0.5f, 1.5f)),
            typography = c.typography.copy(
                globalAxes = sanitizeAxis(c.typography.globalAxes),
                headings = sanitizeAxis(c.typography.headings),
                trackTitles = sanitizeAxis(c.typography.trackTitles),
                artistNames = sanitizeAxis(c.typography.artistNames),
                albumNames = sanitizeAxis(c.typography.albumNames),
                metadata = sanitizeAxis(c.typography.metadata),
                controls = sanitizeAxis(c.typography.controls)
            ),
            progressBar = c.progressBar.copy(
                thumbSizeDp = c.progressBar.thumbSizeDp.coerceIn(8f, 28f),
                trackThicknessDp = c.progressBar.trackThicknessDp.coerceIn(2f, 14f),
                cornerRadiusDp = c.progressBar.cornerRadiusDp.coerceIn(0f, 12f)
            ),
            library = c.library.copy(
                albumGridColumns = c.library.albumGridColumns.coerceIn(0, 4).let { if (it == 1) 0 else it },
                artistGridColumns = c.library.artistGridColumns.coerceIn(0, 4).let { if (it == 1) 0 else it },
                itemSpacingDp = c.library.itemSpacingDp.coerceIn(2f, 18f),
                cardPaddingDp = c.library.cardPaddingDp.coerceIn(6f, 20f),
                cardCornerRadiusDp = c.library.cardCornerRadiusDp.coerceIn(4f, 28f),
                cardElevationDp = c.library.cardElevationDp.coerceIn(0f, 16f),
                heroCornerRadiusDp = c.library.heroCornerRadiusDp.coerceIn(8f, 36f),
                categoryOrder = c.library.categoryOrder.distinct().ifEmpty { defaultLibraryCategoryOrder() },
                homeSections = c.library.homeSections.distinctBy { it.type }.map { s ->
                    s.copy(maxItems = s.maxItems.coerceIn(2, 24))
                }.ifEmpty { defaultLibraryHomeSections() },
                typographySpecs = c.library.typographySpecs.mapValues { (_, v) -> sanitizeAxis(v) }
            ),
            components = c.components.copy(
                buttonCornerRadiusDp = c.components.buttonCornerRadiusDp.coerceIn(4f, 32f),
                buttonElevationDp = c.components.buttonElevationDp.coerceIn(0f, 12f),
                navIconSizeDp = c.components.navIconSizeDp.coerceIn(18f, 28f),
                searchCornerRadiusDp = c.components.searchCornerRadiusDp.coerceIn(6f, 32f),
                playButtonSizeDp = c.components.playButtonSizeDp.coerceIn(52f, 78f),
                transportIconSizeDp = c.components.transportIconSizeDp.coerceIn(20f, 36f),
                transportSpacingDp = c.components.transportSpacingDp.coerceIn(4f, 20f)
            ),
            splash = c.splash.copy(logoSizeDp = c.splash.logoSizeDp.coerceIn(96f, 240f))
        )

        private fun sanitizeAxis(a: TypographyAxisSpec) = a.copy(
            weight = a.weight.coerceIn(100f, 1000f),
            width = a.width.coerceIn(25f, 150f),
            slant = a.slant.coerceIn(-10f, 0f),
            opticalSize = a.opticalSize.coerceIn(8f, 144f),
            grade = a.grade.coerceIn(-50f, 150f),
            roundness = a.roundness.coerceIn(0f, 100f),
            sizeMultiplier = a.sizeMultiplier.coerceIn(0.75f, 1.50f),
            lineHeightMultiplier = a.lineHeightMultiplier.coerceIn(1.0f, 1.75f),
            letterSpacingSp = a.letterSpacingSp.coerceIn(-0.5f, 3.0f)
        )

        private fun serializeConfig(c: MaterialYouConfig): JSONObject = JSONObject().apply {
            put("color", JSONObject().apply {
                put("sourceMode", c.color.sourceMode.name)
                put("schemeMode", c.color.schemeMode.name)
                put("presetSeedId", c.color.presetSeedId)
                put("customPrimaryArgb", c.color.customPrimaryArgb)
                put("customSecondaryArgb", c.color.customSecondaryArgb)
                put("customTertiaryArgb", c.color.customTertiaryArgb)
                put("customBackgroundArgb", c.color.customBackgroundArgb)
                put("customSurfaceArgb", c.color.customSurfaceArgb)
                put("customSurfaceVariantArgb", c.color.customSurfaceVariantArgb)
                put("customOutlineArgb", c.color.customOutlineArgb)
                put("customErrorArgb", c.color.customErrorArgb)
                put("customAccentArgb", c.color.customAccentArgb)
                put("tonalIntensity", c.color.tonalIntensity.toDouble())
                put("autoSyncWallpaper", c.color.autoSyncWallpaper)
            })
            put("typography", JSONObject().apply {
                put("globalAxes", serializeAxis(c.typography.globalAxes))
                put("headings", serializeAxis(c.typography.headings))
                put("trackTitles", serializeAxis(c.typography.trackTitles))
                put("artistNames", serializeAxis(c.typography.artistNames))
                put("albumNames", serializeAxis(c.typography.albumNames))
                put("metadata", serializeAxis(c.typography.metadata))
                put("controls", serializeAxis(c.typography.controls))
            })
            put("artwork", JSONObject().apply {
                ArtworkSurface.entries.forEach { surface ->
                    put(surface.name, serializeArtwork(c.artwork.forSurface(surface)))
                }
            })
            put("progressBar", JSONObject().apply {
                put("style", c.progressBar.style.name)
                put("colorSource", c.progressBar.colorSource.name)
                put("customActiveArgb", c.progressBar.customActiveArgb)
                put("customInactiveArgb", c.progressBar.customInactiveArgb)
                put("thumbSizeDp", c.progressBar.thumbSizeDp.toDouble())
                put("thumbShape", c.progressBar.thumbShape.name)
                put("trackThicknessDp", c.progressBar.trackThicknessDp.toDouble())
                put("cornerRadiusDp", c.progressBar.cornerRadiusDp.toDouble())
                put("showWaveformTicks", c.progressBar.showWaveformTicks)
            })
            put("library", JSONObject().apply {
                put("albumGridColumns", c.library.albumGridColumns)
                put("artistGridColumns", c.library.artistGridColumns)
                put("itemSpacingDp", c.library.itemSpacingDp.toDouble())
                put("cardPaddingDp", c.library.cardPaddingDp.toDouble())
                put("density", c.library.density.name)
                put("cardStyle", c.library.cardStyle.name)
                put("cardCornerRadiusDp", c.library.cardCornerRadiusDp.toDouble())
                put("cardElevationDp", c.library.cardElevationDp.toDouble())
                putOptLong("customCardContainerArgb", c.library.customCardContainerArgb)
                put("edgeToEdgeArtwork", c.library.edgeToEdgeArtwork)
                put("showTrackTitle", c.library.showTrackTitle)
                put("showTrackArtist", c.library.showTrackArtist)
                put("showTrackAlbum", c.library.showTrackAlbum)
                put("showDuration", c.library.showDuration)
                put("showSampleRate", c.library.showSampleRate)
                put("showBitDepth", c.library.showBitDepth)
                put("showCodec", c.library.showCodec)
                put("showDynamicRange", c.library.showDynamicRange)
                put("showSearchBar", c.library.showSearchBar)
                put("showCategoryTabs", c.library.showCategoryTabs)
                put("showSortFilterControls", c.library.showSortFilterControls)
                put("showAlphabetScroller", c.library.showAlphabetScroller)
                put("showLayoutSwitch", c.library.showLayoutSwitch)
                put("showSectionHeadings", c.library.showSectionHeadings)
                put("archetype", c.library.archetype.name)
                put("defaultDestination", c.library.defaultDestination.name)
                put("navBarStyle", c.library.navBarStyle.name)
                put("categoryOrder", JSONArray().apply { c.library.categoryOrder.forEach { put(it.name) } })
                put("homeSections", JSONArray().apply {
                    c.library.homeSections.forEach { s ->
                        put(JSONObject().apply {
                            put("type", s.type.name)
                            put("visible", s.visible)
                            put("layout", s.layout.name)
                            put("maxItems", s.maxItems)
                        })
                    }
                })
                put("useRealDynamicCoverTint", c.library.useRealDynamicCoverTint)
                put("enableEditorialHero", c.library.enableEditorialHero)
                put("heroCornerRadiusDp", c.library.heroCornerRadiusDp.toDouble())
                put("showPlayAllFab", c.library.showPlayAllFab)
                put("showQuickFilterChips", c.library.showQuickFilterChips)
                put("showGenreChips", c.library.showGenreChips)
                put("showRecentSearches", c.library.showRecentSearches)
                put("typographySpecs", JSONObject().apply {
                    c.library.typographySpecs.forEach { (role, spec) ->
                        put(role.name, serializeAxis(spec))
                    }
                })
            })
            put("components", JSONObject().apply {
                put("buttonStyle", c.components.buttonStyle.name)
                put("buttonCornerRadiusDp", c.components.buttonCornerRadiusDp.toDouble())
                put("buttonElevationDp", c.components.buttonElevationDp.toDouble())
                putOptLong("customButtonBgArgb", c.components.customButtonBgArgb)
                putOptLong("customButtonFgArgb", c.components.customButtonFgArgb)
                put("switchShowThumbIcon", c.components.switchShowThumbIcon)
                putOptLong("customSwitchCheckedTrackArgb", c.components.customSwitchCheckedTrackArgb)
                putOptLong("customSwitchCheckedThumbArgb", c.components.customSwitchCheckedThumbArgb)
                putOptLong("customSwitchUncheckedTrackArgb", c.components.customSwitchUncheckedTrackArgb)
                put("navStyle", c.components.navStyle.name)
                put("navIndicatorShape", c.components.navIndicatorShape.name)
                put("navLabelMode", c.components.navLabelMode.name)
                put("navIconSizeDp", c.components.navIconSizeDp.toDouble())
                putOptLong("customNavBgArgb", c.components.customNavBgArgb)
                putOptLong("customNavIndicatorArgb", c.components.customNavIndicatorArgb)
                putOptLong("customNavActiveArgb", c.components.customNavActiveArgb)
                putOptLong("customNavInactiveArgb", c.components.customNavInactiveArgb)
                put("searchCornerRadiusDp", c.components.searchCornerRadiusDp.toDouble())
                putOptLong("customSearchBgArgb", c.components.customSearchBgArgb)
                putOptLong("customSearchBorderArgb", c.components.customSearchBorderArgb)
                putOptLong("customSearchTextArgb", c.components.customSearchTextArgb)
                putOptLong("customSearchIconArgb", c.components.customSearchIconArgb)
                put("transportStyle", c.components.transportStyle.name)
                put("playButtonShape", c.components.playButtonShape.name)
                put("playButtonSizeDp", c.components.playButtonSizeDp.toDouble())
                put("transportIconSizeDp", c.components.transportIconSizeDp.toDouble())
                put("transportSpacingDp", c.components.transportSpacingDp.toDouble())
                putOptLong("customTransportActiveArgb", c.components.customTransportActiveArgb)
                putOptLong("customTransportInactiveArgb", c.components.customTransportInactiveArgb)
                put("sliderStyle", c.components.sliderStyle.name)
            })
            put("appIcon", JSONObject().apply {
                put("variant", c.appIcon.variant.name)
                put("monochromeThemedTint", c.appIcon.monochromeThemedTint)
                putOptLong("previewAccentArgb", c.appIcon.previewAccentArgb)
            })
            put("splash", JSONObject().apply {
                put("logoStyle", c.splash.logoStyle.name)
                putOptLong("customLogoTintArgb", c.splash.customLogoTintArgb)
                put("logoSizeDp", c.splash.logoSizeDp.toDouble())
                put("alignment", c.splash.alignment.name)
                put("backgroundMode", c.splash.backgroundMode.name)
                putOptLong("customBackgroundArgb", c.splash.customBackgroundArgb)
                put("subtleMotionEnabled", c.splash.subtleMotionEnabled)
                put("fastLaunchEnabled", c.splash.fastLaunchEnabled)
            })
            put("widgets", JSONObject().apply {
                CinencciWidgetKind.entries.forEach { kind ->
                    put(kind.name, serializeWidget(c.widgets.forKind(kind)))
                }
            })
        }

        private fun serializeAxis(a: TypographyAxisSpec) = JSONObject().apply {
            put("weight", a.weight.toDouble())
            put("width", a.width.toDouble())
            put("slant", a.slant.toDouble())
            put("opticalSize", a.opticalSize.toDouble())
            put("grade", a.grade.toDouble())
            put("roundness", a.roundness.toDouble())
            put("sizeMultiplier", a.sizeMultiplier.toDouble())
            put("lineHeightMultiplier", a.lineHeightMultiplier.toDouble())
            put("letterSpacingSp", a.letterSpacingSp.toDouble())
            put("useGlobalAxes", a.useGlobalAxes)
        }

        private fun serializeArtwork(a: ArtworkSurfaceStyle) = JSONObject().apply {
            put("sizeScale", a.sizeScale.toDouble())
            put("shape", a.shape.name)
            put("cornerRadiusDp", a.cornerRadiusDp.toDouble())
            put("shadowElevationDp", a.shadowElevationDp.toDouble())
            putOptLong("containerBgArgb", a.containerBgArgb)
            put("edgeToEdge", a.edgeToEdge)
            put("gridColumnsOverride", a.gridColumnsOverride)
            put("paddingDp", a.paddingDp.toDouble())
            put("alignment", a.alignment.name)
            put("preserveAspectRatio", a.preserveAspectRatio)
        }

        private fun serializeWidget(w: SingleWidgetConfig) = JSONObject().apply {
            put("syncWithMaterialYouTheme", w.syncWithMaterialYouTheme)
            putOptLong("customBgArgb", w.customBgArgb)
            put("bgTransparency", w.bgTransparency.toDouble())
            put("cornerRadiusDp", w.cornerRadiusDp.toDouble())
            put("artworkSizeScale", w.artworkSizeScale.toDouble())
            put("artworkCornerRadiusDp", w.artworkCornerRadiusDp.toDouble())
            put("artworkCircle", w.artworkCircle)
            put("textScale", w.textScale.toDouble())
            putOptLong("customTitleArgb", w.customTitleArgb)
            putOptLong("customSubtitleArgb", w.customSubtitleArgb)
            put("buttonStyle", w.buttonStyle.name)
            putOptLong("customControlTintArgb", w.customControlTintArgb)
            putOptLong("customPlayBgArgb", w.customPlayBgArgb)
            put("progressStyle", w.progressStyle.name)
            putOptLong("customProgressArgb", w.customProgressArgb)
            put("paddingDp", w.paddingDp.toDouble())
            put("showAlbumInfo", w.showAlbumInfo)
            put("showShuffleRepeat", w.showShuffleRepeat)
            put("hd1080pArtwork", w.hd1080pArtwork)
            put("artworkFitMode", w.artworkFitMode.name)
        }

        private fun deserializeConfig(obj: JSONObject): MaterialYouConfig {
            val d = MaterialYouConfig()
            val cObj = obj.optJSONObject("color")
            val tObj = obj.optJSONObject("typography")
            val aObj = obj.optJSONObject("artwork")
            val pObj = obj.optJSONObject("progressBar")
            val lObj = obj.optJSONObject("library")
            val compObj = obj.optJSONObject("components")
            val iconObj = obj.optJSONObject("appIcon")
            val spObj = obj.optJSONObject("splash")
            val wObj = obj.optJSONObject("widgets")

            val color = if (cObj != null) d.color.copy(
                sourceMode = parseEnum(cObj.optString("sourceMode", ""), d.color.sourceMode),
                schemeMode = parseEnum(cObj.optString("schemeMode", ""), d.color.schemeMode),
                presetSeedId = cObj.optString("presetSeedId", d.color.presetSeedId),
                customPrimaryArgb = cObj.optLong("customPrimaryArgb", d.color.customPrimaryArgb),
                customSecondaryArgb = cObj.optLong("customSecondaryArgb", d.color.customSecondaryArgb),
                customTertiaryArgb = cObj.optLong("customTertiaryArgb", d.color.customTertiaryArgb),
                customBackgroundArgb = cObj.optLong("customBackgroundArgb", d.color.customBackgroundArgb),
                customSurfaceArgb = cObj.optLong("customSurfaceArgb", d.color.customSurfaceArgb),
                customSurfaceVariantArgb = cObj.optLong("customSurfaceVariantArgb", d.color.customSurfaceVariantArgb),
                customOutlineArgb = cObj.optLong("customOutlineArgb", d.color.customOutlineArgb),
                customErrorArgb = cObj.optLong("customErrorArgb", d.color.customErrorArgb),
                customAccentArgb = cObj.optLong("customAccentArgb", d.color.customAccentArgb),
                tonalIntensity = cObj.optDouble("tonalIntensity", d.color.tonalIntensity.toDouble()).toFloat(),
                autoSyncWallpaper = cObj.optBoolean("autoSyncWallpaper", d.color.autoSyncWallpaper)
            ) else d.color

            val typography = if (tObj != null) d.typography.copy(
                globalAxes = deserializeAxis(tObj.optJSONObject("globalAxes"), d.typography.globalAxes),
                headings = deserializeAxis(tObj.optJSONObject("headings"), d.typography.headings),
                trackTitles = deserializeAxis(tObj.optJSONObject("trackTitles"), d.typography.trackTitles),
                artistNames = deserializeAxis(tObj.optJSONObject("artistNames"), d.typography.artistNames),
                albumNames = deserializeAxis(tObj.optJSONObject("albumNames"), d.typography.albumNames),
                metadata = deserializeAxis(tObj.optJSONObject("metadata"), d.typography.metadata),
                controls = deserializeAxis(tObj.optJSONObject("controls"), d.typography.controls)
            ) else d.typography

            val artwork = if (aObj != null) d.artwork.copy(
                nowPlaying = deserializeArtwork(aObj.optJSONObject(ArtworkSurface.NOW_PLAYING.name), d.artwork.nowPlaying),
                trackList = deserializeArtwork(aObj.optJSONObject(ArtworkSurface.TRACK_LIST.name), d.artwork.trackList),
                albumGrid = deserializeArtwork(aObj.optJSONObject(ArtworkSurface.ALBUM_GRID.name), d.artwork.albumGrid),
                artistGrid = deserializeArtwork(aObj.optJSONObject(ArtworkSurface.ARTIST_GRID.name), d.artwork.artistGrid),
                miniPlayer = deserializeArtwork(aObj.optJSONObject(ArtworkSurface.MINI_PLAYER.name), d.artwork.miniPlayer),
                nextTrackPreview = deserializeArtwork(aObj.optJSONObject(ArtworkSurface.NEXT_TRACK_PREVIEW.name), d.artwork.nextTrackPreview)
            ) else d.artwork

            val progressBar = if (pObj != null) d.progressBar.copy(
                style = parseEnum(pObj.optString("style", ""), d.progressBar.style),
                colorSource = parseEnum(pObj.optString("colorSource", ""), d.progressBar.colorSource),
                customActiveArgb = pObj.optLong("customActiveArgb", d.progressBar.customActiveArgb),
                customInactiveArgb = pObj.optLong("customInactiveArgb", d.progressBar.customInactiveArgb),
                thumbSizeDp = pObj.optDouble("thumbSizeDp", d.progressBar.thumbSizeDp.toDouble()).toFloat(),
                thumbShape = parseEnum(pObj.optString("thumbShape", ""), d.progressBar.thumbShape),
                trackThicknessDp = pObj.optDouble("trackThicknessDp", d.progressBar.trackThicknessDp.toDouble()).toFloat(),
                cornerRadiusDp = pObj.optDouble("cornerRadiusDp", d.progressBar.cornerRadiusDp.toDouble()).toFloat(),
                showWaveformTicks = pObj.optBoolean("showWaveformTicks", d.progressBar.showWaveformTicks)
            ) else d.progressBar

            val library = if (lObj != null) d.library.copy(
                albumGridColumns = lObj.optInt("albumGridColumns", d.library.albumGridColumns),
                artistGridColumns = lObj.optInt("artistGridColumns", d.library.artistGridColumns),
                itemSpacingDp = lObj.optDouble("itemSpacingDp", d.library.itemSpacingDp.toDouble()).toFloat(),
                cardPaddingDp = lObj.optDouble("cardPaddingDp", d.library.cardPaddingDp.toDouble()).toFloat(),
                density = parseEnum(lObj.optString("density", ""), d.library.density),
                cardStyle = parseEnum(lObj.optString("cardStyle", ""), d.library.cardStyle),
                cardCornerRadiusDp = lObj.optDouble("cardCornerRadiusDp", d.library.cardCornerRadiusDp.toDouble()).toFloat(),
                cardElevationDp = lObj.optDouble("cardElevationDp", d.library.cardElevationDp.toDouble()).toFloat(),
                customCardContainerArgb = lObj.optNullableLong("customCardContainerArgb"),
                edgeToEdgeArtwork = lObj.optBoolean("edgeToEdgeArtwork", d.library.edgeToEdgeArtwork),
                showTrackTitle = lObj.optBoolean("showTrackTitle", d.library.showTrackTitle),
                showTrackArtist = lObj.optBoolean("showTrackArtist", d.library.showTrackArtist),
                showTrackAlbum = lObj.optBoolean("showTrackAlbum", d.library.showTrackAlbum),
                showDuration = lObj.optBoolean("showDuration", d.library.showDuration),
                showSampleRate = lObj.optBoolean("showSampleRate", d.library.showSampleRate),
                showBitDepth = lObj.optBoolean("showBitDepth", d.library.showBitDepth),
                showCodec = lObj.optBoolean("showCodec", d.library.showCodec),
                showDynamicRange = lObj.optBoolean("showDynamicRange", d.library.showDynamicRange),
                showSearchBar = lObj.optBoolean("showSearchBar", d.library.showSearchBar),
                showCategoryTabs = lObj.optBoolean("showCategoryTabs", d.library.showCategoryTabs),
                showSortFilterControls = lObj.optBoolean("showSortFilterControls", d.library.showSortFilterControls),
                showAlphabetScroller = lObj.optBoolean("showAlphabetScroller", d.library.showAlphabetScroller),
                showLayoutSwitch = lObj.optBoolean("showLayoutSwitch", d.library.showLayoutSwitch),
                showSectionHeadings = lObj.optBoolean("showSectionHeadings", d.library.showSectionHeadings),
                archetype = parseEnum(lObj.optString("archetype", ""), d.library.archetype),
                defaultDestination = parseEnum(lObj.optString("defaultDestination", ""), d.library.defaultDestination),
                navBarStyle = parseEnum(lObj.optString("navBarStyle", ""), d.library.navBarStyle),
                categoryOrder = run {
                    val arr = lObj.optJSONArray("categoryOrder")
                    if (arr == null || arr.length() == 0) {
                        d.library.categoryOrder
                    } else {
                        val parsed = (0 until arr.length()).mapNotNull { i ->
                            LibraryDestination.entries.firstOrNull { it.name == arr.optString(i) }
                        }.distinct()
                        val missing = LibraryDestination.entries.filterNot { parsed.contains(it) }
                        (parsed + missing).ifEmpty { d.library.categoryOrder }
                    }
                },
                homeSections = run {
                    val arr = lObj.optJSONArray("homeSections")
                    if (arr == null || arr.length() == 0) {
                        d.library.homeSections
                    } else {
                        val parsed = (0 until arr.length()).mapNotNull { i ->
                            val sObj = arr.optJSONObject(i) ?: return@mapNotNull null
                            val type = LibraryHomeSectionType.entries.firstOrNull { it.name == sObj.optString("type") }
                                ?: return@mapNotNull null
                            LibraryHomeSectionConfig(
                                type = type,
                                visible = sObj.optBoolean("visible", true),
                                layout = parseEnum(sObj.optString("layout", ""), LibrarySectionLayout.HORIZONTAL_CAROUSEL),
                                maxItems = sObj.optInt("maxItems", 10).coerceIn(2, 24)
                            )
                        }.distinctBy { it.type }
                        val missing = d.library.homeSections.filterNot { def -> parsed.any { it.type == def.type } }
                        (parsed + missing).ifEmpty { d.library.homeSections }
                    }
                },
                useRealDynamicCoverTint = lObj.optBoolean("useRealDynamicCoverTint", d.library.useRealDynamicCoverTint),
                enableEditorialHero = lObj.optBoolean("enableEditorialHero", d.library.enableEditorialHero),
                heroCornerRadiusDp = lObj.optDouble("heroCornerRadiusDp", d.library.heroCornerRadiusDp.toDouble()).toFloat(),
                showPlayAllFab = lObj.optBoolean("showPlayAllFab", d.library.showPlayAllFab),
                showQuickFilterChips = lObj.optBoolean("showQuickFilterChips", d.library.showQuickFilterChips),
                showGenreChips = lObj.optBoolean("showGenreChips", d.library.showGenreChips),
                showRecentSearches = lObj.optBoolean("showRecentSearches", d.library.showRecentSearches),
                typographySpecs = run {
                    val tsObj = lObj.optJSONObject("typographySpecs") ?: return@run emptyMap()
                    val map = LinkedHashMap<LibraryTypographyRole, TypographyAxisSpec>()
                    LibraryTypographyRole.entries.forEach { role ->
                        val specObj = tsObj.optJSONObject(role.name)
                        if (specObj != null) {
                            map[role] = deserializeAxis(specObj, TypographyAxisSpec())
                        }
                    }
                    map
                }
            ) else d.library

            val components = if (compObj != null) d.components.copy(
                buttonStyle = parseEnum(compObj.optString("buttonStyle", ""), d.components.buttonStyle),
                buttonCornerRadiusDp = compObj.optDouble("buttonCornerRadiusDp", d.components.buttonCornerRadiusDp.toDouble()).toFloat(),
                buttonElevationDp = compObj.optDouble("buttonElevationDp", d.components.buttonElevationDp.toDouble()).toFloat(),
                customButtonBgArgb = compObj.optNullableLong("customButtonBgArgb"),
                customButtonFgArgb = compObj.optNullableLong("customButtonFgArgb"),
                switchShowThumbIcon = compObj.optBoolean("switchShowThumbIcon", d.components.switchShowThumbIcon),
                customSwitchCheckedTrackArgb = compObj.optNullableLong("customSwitchCheckedTrackArgb"),
                customSwitchCheckedThumbArgb = compObj.optNullableLong("customSwitchCheckedThumbArgb"),
                customSwitchUncheckedTrackArgb = compObj.optNullableLong("customSwitchUncheckedTrackArgb"),
                navStyle = parseEnum(compObj.optString("navStyle", ""), d.components.navStyle),
                navIndicatorShape = parseEnum(compObj.optString("navIndicatorShape", ""), d.components.navIndicatorShape),
                navLabelMode = parseEnum(compObj.optString("navLabelMode", ""), d.components.navLabelMode),
                navIconSizeDp = compObj.optDouble("navIconSizeDp", d.components.navIconSizeDp.toDouble()).toFloat(),
                customNavBgArgb = compObj.optNullableLong("customNavBgArgb"),
                customNavIndicatorArgb = compObj.optNullableLong("customNavIndicatorArgb"),
                customNavActiveArgb = compObj.optNullableLong("customNavActiveArgb"),
                customNavInactiveArgb = compObj.optNullableLong("customNavInactiveArgb"),
                searchCornerRadiusDp = compObj.optDouble("searchCornerRadiusDp", d.components.searchCornerRadiusDp.toDouble()).toFloat(),
                customSearchBgArgb = compObj.optNullableLong("customSearchBgArgb"),
                customSearchBorderArgb = compObj.optNullableLong("customSearchBorderArgb"),
                customSearchTextArgb = compObj.optNullableLong("customSearchTextArgb"),
                customSearchIconArgb = compObj.optNullableLong("customSearchIconArgb"),
                transportStyle = parseEnum(compObj.optString("transportStyle", ""), d.components.transportStyle),
                playButtonShape = parseEnum(compObj.optString("playButtonShape", ""), d.components.playButtonShape),
                playButtonSizeDp = compObj.optDouble("playButtonSizeDp", d.components.playButtonSizeDp.toDouble()).toFloat(),
                transportIconSizeDp = compObj.optDouble("transportIconSizeDp", d.components.transportIconSizeDp.toDouble()).toFloat(),
                transportSpacingDp = compObj.optDouble("transportSpacingDp", d.components.transportSpacingDp.toDouble()).toFloat(),
                customTransportActiveArgb = compObj.optNullableLong("customTransportActiveArgb"),
                customTransportInactiveArgb = compObj.optNullableLong("customTransportInactiveArgb"),
                sliderStyle = parseEnum(compObj.optString("sliderStyle", ""), d.components.sliderStyle)
            ) else d.components

            val appIcon = if (iconObj != null) d.appIcon.copy(
                variant = parseEnum(iconObj.optString("variant", ""), d.appIcon.variant),
                monochromeThemedTint = iconObj.optBoolean("monochromeThemedTint", d.appIcon.monochromeThemedTint),
                previewAccentArgb = iconObj.optNullableLong("previewAccentArgb")
            ) else d.appIcon

            val splash = if (spObj != null) d.splash.copy(
                logoStyle = parseEnum(spObj.optString("logoStyle", ""), d.splash.logoStyle),
                customLogoTintArgb = spObj.optNullableLong("customLogoTintArgb"),
                logoSizeDp = spObj.optDouble("logoSizeDp", d.splash.logoSizeDp.toDouble()).toFloat(),
                alignment = parseEnum(spObj.optString("alignment", ""), d.splash.alignment),
                backgroundMode = parseEnum(spObj.optString("backgroundMode", ""), d.splash.backgroundMode),
                customBackgroundArgb = spObj.optNullableLong("customBackgroundArgb"),
                subtleMotionEnabled = spObj.optBoolean("subtleMotionEnabled", d.splash.subtleMotionEnabled),
                fastLaunchEnabled = spObj.optBoolean("fastLaunchEnabled", d.splash.fastLaunchEnabled)
            ) else d.splash

            val widgets = if (wObj != null) d.widgets.copy(
                studio = deserializeWidget(wObj.optJSONObject(CinencciWidgetKind.STUDIO.name), d.widgets.studio),
                glass = deserializeWidget(wObj.optJSONObject(CinencciWidgetKind.GLASS.name), d.widgets.glass),
                compact = deserializeWidget(wObj.optJSONObject(CinencciWidgetKind.COMPACT.name), d.widgets.compact),
                cover = deserializeWidget(wObj.optJSONObject(CinencciWidgetKind.COVER.name), d.widgets.cover),
                frost = deserializeWidget(wObj.optJSONObject(CinencciWidgetKind.FROST.name), d.widgets.frost)
            ) else d.widgets

            return sanitizeConfig(
                MaterialYouConfig(
                    color = color,
                    typography = typography,
                    artwork = artwork,
                    progressBar = progressBar,
                    library = library,
                    components = components,
                    appIcon = appIcon,
                    splash = splash,
                    widgets = widgets
                )
            )
        }

        private fun deserializeAxis(obj: JSONObject?, def: TypographyAxisSpec): TypographyAxisSpec {
            if (obj == null) return def
            return def.copy(
                weight = obj.optDouble("weight", def.weight.toDouble()).toFloat(),
                width = obj.optDouble("width", def.width.toDouble()).toFloat(),
                slant = obj.optDouble("slant", def.slant.toDouble()).toFloat(),
                opticalSize = obj.optDouble("opticalSize", def.opticalSize.toDouble()).toFloat(),
                grade = obj.optDouble("grade", def.grade.toDouble()).toFloat(),
                roundness = obj.optDouble("roundness", def.roundness.toDouble()).toFloat(),
                sizeMultiplier = obj.optDouble("sizeMultiplier", def.sizeMultiplier.toDouble()).toFloat(),
                lineHeightMultiplier = obj.optDouble("lineHeightMultiplier", def.lineHeightMultiplier.toDouble()).toFloat(),
                letterSpacingSp = obj.optDouble("letterSpacingSp", def.letterSpacingSp.toDouble()).toFloat(),
                useGlobalAxes = obj.optBoolean("useGlobalAxes", def.useGlobalAxes)
            )
        }

        private fun deserializeArtwork(obj: JSONObject?, def: ArtworkSurfaceStyle): ArtworkSurfaceStyle {
            if (obj == null) return def
            return def.copy(
                sizeScale = obj.optDouble("sizeScale", def.sizeScale.toDouble()).toFloat().coerceIn(0.70f, 1.35f),
                shape = parseEnum(obj.optString("shape", ""), def.shape),
                cornerRadiusDp = obj.optDouble("cornerRadiusDp", def.cornerRadiusDp.toDouble()).toFloat().coerceIn(0f, 36f),
                shadowElevationDp = obj.optDouble("shadowElevationDp", def.shadowElevationDp.toDouble()).toFloat().coerceIn(0f, 28f),
                containerBgArgb = obj.optNullableLong("containerBgArgb"),
                edgeToEdge = obj.optBoolean("edgeToEdge", def.edgeToEdge),
                gridColumnsOverride = obj.optInt("gridColumnsOverride", def.gridColumnsOverride).coerceIn(0, 4),
                paddingDp = obj.optDouble("paddingDp", def.paddingDp.toDouble()).toFloat().coerceIn(0f, 20f),
                alignment = parseEnum(obj.optString("alignment", ""), def.alignment),
                preserveAspectRatio = obj.optBoolean("preserveAspectRatio", def.preserveAspectRatio)
            )
        }

        private fun deserializeWidget(obj: JSONObject?, def: SingleWidgetConfig): SingleWidgetConfig {
            if (obj == null) return def
            return def.copy(
                syncWithMaterialYouTheme = obj.optBoolean("syncWithMaterialYouTheme", def.syncWithMaterialYouTheme),
                customBgArgb = obj.optNullableLong("customBgArgb"),
                bgTransparency = obj.optDouble("bgTransparency", def.bgTransparency.toDouble()).toFloat().coerceIn(0.35f, 1.0f),
                cornerRadiusDp = obj.optDouble("cornerRadiusDp", def.cornerRadiusDp.toDouble()).toFloat().coerceIn(8f, 32f),
                artworkSizeScale = obj.optDouble("artworkSizeScale", def.artworkSizeScale.toDouble()).toFloat().coerceIn(0.7f, 1.3f),
                artworkCornerRadiusDp = obj.optDouble("artworkCornerRadiusDp", def.artworkCornerRadiusDp.toDouble()).toFloat().coerceIn(0f, 28f),
                artworkCircle = obj.optBoolean("artworkCircle", def.artworkCircle),
                textScale = obj.optDouble("textScale", def.textScale.toDouble()).toFloat().coerceIn(0.8f, 1.3f),
                customTitleArgb = obj.optNullableLong("customTitleArgb"),
                customSubtitleArgb = obj.optNullableLong("customSubtitleArgb"),
                buttonStyle = parseEnum(obj.optString("buttonStyle", ""), def.buttonStyle),
                customControlTintArgb = obj.optNullableLong("customControlTintArgb"),
                customPlayBgArgb = obj.optNullableLong("customPlayBgArgb"),
                progressStyle = parseEnum(obj.optString("progressStyle", ""), def.progressStyle),
                customProgressArgb = obj.optNullableLong("customProgressArgb"),
                paddingDp = obj.optDouble("paddingDp", def.paddingDp.toDouble()).toFloat().coerceIn(6f, 24f),
                showAlbumInfo = obj.optBoolean("showAlbumInfo", def.showAlbumInfo),
                showShuffleRepeat = obj.optBoolean("showShuffleRepeat", def.showShuffleRepeat),
                hd1080pArtwork = obj.optBoolean("hd1080pArtwork", def.hd1080pArtwork),
                artworkFitMode = parseEnum(obj.optString("artworkFitMode", ""), def.artworkFitMode)
            )
        }

        private fun JSONObject.putOptLong(key: String, value: Long?) {
            if (value != null) put(key, value) else put(key, JSONObject.NULL)
        }

        private fun JSONObject.optNullableLong(key: String): Long? {
            return if (!has(key) || isNull(key)) null else optLong(key)
        }

        private inline fun <reified T : Enum<T>> parseEnum(raw: String, fallback: T): T {
            if (raw.isBlank()) return fallback
            return try {
                enumValueOf<T>(raw)
            } catch (_: Throwable) {
                fallback
            }
        }
    }
}
