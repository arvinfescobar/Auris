package com.example.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.VisibleForTesting
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import com.example.MainActivity
import com.example.R
import com.example.audio.engine.AppThemeMode
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.service.AudioEngineHolder
import com.example.audio.service.CinencciPlaybackService
import com.example.data.model.Track
import com.example.ui.theme.materialyou.CinencciWidgetKind
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouRepository
import com.example.ui.theme.materialyou.SingleWidgetConfig
import com.example.ui.theme.materialyou.WidgetProgressStyle
import com.example.ui.theme.materialyou.buildMaterialYouColorScheme
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal data class WidgetVariantSpec(
    val kind: CinencciWidgetKind,
    val providerClass: Class<out AppWidgetProvider>,
    val layoutResId: Int,
    val isLightTheme: Boolean,
    val hasAlbumText: Boolean,
    val hasShuffleAndRepeat: Boolean,
    val baseTitleSp: Float,
    val baseArtistSp: Float
)

class CinencciMusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        handleWidgetUpdate(context, appWidgetManager, appWidgetIds, CinencciMusicWidgetProvider::class.java, pending)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pending = try { goAsync() } catch (_: Throwable) { null }
        handleWidgetOptionsChanged(
            context = context,
            appWidgetManager = appWidgetManager,
            appWidgetId = appWidgetId,
            newOptions = newOptions,
            providerClass = CinencciMusicWidgetProvider::class.java,
            pendingResult = pending
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action
        if (action != AppWidgetManager.ACTION_APPWIDGET_UPDATE &&
            action != AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED &&
            action != AppWidgetManager.ACTION_APPWIDGET_DELETED &&
            action != AppWidgetManager.ACTION_APPWIDGET_ENABLED &&
            action != AppWidgetManager.ACTION_APPWIDGET_DISABLED
        ) {
            val pending = try { goAsync() } catch (_: Throwable) { null }
            handleWidgetReceive(context, CinencciMusicWidgetProvider::class.java, pending)
        }
    }

    companion object {
        private const val COLOR_CYAN_ACTIVE = 0xFFE2E8F0.toInt()
        private const val COLOR_CYAN_LIGHT_ACTIVE = 0xFF1E293B.toInt()
        private const val COLOR_AMBER_STOP = 0xFFF59E0B.toInt()
        private const val COLOR_AMBER_LIGHT_STOP = 0xFFD97706.toInt()
        private const val COLOR_MUTED_OFF = 0xFF7D8796.toInt()
        private const val COLOR_MUTED_LIGHT_OFF = 0xFF64748B.toInt()
        private const val COLOR_ICON_DARK_THEME = 0xFFF3F5F8.toInt()
        private const val COLOR_ICON_LIGHT_THEME = 0xFF0F172A.toInt()

        internal val WIDGET_VARIANTS: List<WidgetVariantSpec> = listOf(
            WidgetVariantSpec(
                kind = CinencciWidgetKind.GLASS,
                providerClass = CinencciMusicWidgetProvider::class.java,
                layoutResId = R.layout.widget_cinencci_glass,
                isLightTheme = false,
                hasAlbumText = true,
                hasShuffleAndRepeat = true,
                baseTitleSp = 15f,
                baseArtistSp = 12f
            ),
            WidgetVariantSpec(
                kind = CinencciWidgetKind.COMPACT,
                providerClass = CinencciCompactWidgetProvider::class.java,
                layoutResId = R.layout.widget_cinencci_compact_pill,
                isLightTheme = false,
                hasAlbumText = false,
                hasShuffleAndRepeat = false,
                baseTitleSp = 13.5f,
                baseArtistSp = 11f
            ),
            WidgetVariantSpec(
                kind = CinencciWidgetKind.COVER,
                providerClass = CinencciCoverWidgetProvider::class.java,
                layoutResId = R.layout.widget_cinencci_square_cover,
                isLightTheme = false,
                hasAlbumText = false,
                hasShuffleAndRepeat = false,
                baseTitleSp = 13.5f,
                baseArtistSp = 11f
            ),
            WidgetVariantSpec(
                kind = CinencciWidgetKind.FROST,
                providerClass = CinencciFrostWidgetProvider::class.java,
                layoutResId = R.layout.widget_cinencci_light_frost,
                isLightTheme = true,
                hasAlbumText = true,
                hasShuffleAndRepeat = true,
                baseTitleSp = 15f,
                baseArtistSp = 12f
            ),
            WidgetVariantSpec(
                kind = CinencciWidgetKind.STUDIO,
                providerClass = CinencciStudioWidgetProvider::class.java,
                layoutResId = R.layout.widget_cinencci_studio_editorial,
                isLightTheme = false,
                hasAlbumText = true,
                hasShuffleAndRepeat = true,
                baseTitleSp = 16f,
                baseArtistSp = 12.5f
            )
        )

        private const val IDLE_TITLE = "No Active Track"
        private const val IDLE_ARTIST = "Cinencci Audio Engine • Idle"
        private const val IDLE_ALBUM = "Tap to open Cinencci"

        private const val LEGACY_PREFS_NAME = "auris_widget_state_v1"
        private const val PREFS_NAME = "cinencci_widget_state_v1"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_ALBUM = "album"
        private const val KEY_IS_PLAYING = "is_playing"
        private const val KEY_ARTWORK_DRAWABLE = "artwork_drawable"
        private const val KEY_ARTWORK_URI = "artwork_uri"
        private const val KEY_TRACK_URI = "track_uri"
        private const val KEY_TRACK_FILE_PATH = "track_file_path"
        private const val KEY_TRACK_SIGNATURE = "track_signature"
        private const val KEY_PROGRESS_PCT = "progress_pct"
        private const val KEY_IS_SHUFFLE = "is_shuffle"
        private const val KEY_REPEAT_MODE = "repeat_mode"

        private val stateLock = Any()
        private val artExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "CinencciWidgetArtwork").apply { isDaemon = true }
        }

        private val resolvedArtworkTiers = ConcurrentHashMap<String, ResolvedWidgetArtwork>()
        private val pendingTierKeys = ConcurrentHashMap.newKeySet<String>()

        @Volatile private var hasHydratedFromPrefs: Boolean = false
        @Volatile private var lastTrackTitle: String = IDLE_TITLE
        @Volatile private var lastTrackArtist: String = IDLE_ARTIST
        @Volatile private var lastTrackAlbum: String = IDLE_ALBUM
        @Volatile private var lastIsPlaying: Boolean = false
        @Volatile private var lastArtworkRes: Int = R.drawable.ic_cinencci_splash_logo
        @Volatile private var lastArtworkBitmap: Bitmap? = null
        @Volatile private var lastAdaptiveResolutionPx: Int = 0
        @Volatile private var lastProgressPct: Int = 0
        @Volatile private var lastIsShuffle: Boolean = false
        @Volatile private var lastRepeatMode: PlaybackRepeatMode = PlaybackRepeatMode.REPEAT_OFF

        @Volatile private var lastArtworkDrawable: String? = null
        @Volatile private var lastArtworkUri: String? = null
        @Volatile private var lastTrackUri: String? = null
        @Volatile private var lastTrackFilePath: String? = null
        @Volatile private var lastTrackSignatureHash: String? = null

        @Volatile private var currentTargetArtKey: String = ""
        @Volatile private var lastDecodedArtKey: String = ""
        @Volatile private var pendingDecodeArtKey: String = ""

        private data class ArtDecodeRequest(
            val artKey: String,
            val title: String,
            val artist: String,
            val album: String,
            val artworkDrawable: String?,
            val artworkUri: String?,
            val trackUri: String?,
            val trackFilePath: String?,
            val trackSignatureHash: String?,
            val geometries: List<WidgetArtworkGeometry> = emptyList()
        )

        @Volatile
        private var pendingDecodeRequest: ArtDecodeRequest? = null

        private fun tierCacheKey(artKey: String, geometry: WidgetArtworkGeometry): String =
            "$artKey|${geometry.targetResolutionPx}|${geometry.styleSignature}"

        fun refreshAllWidgets(context: Context) {
            val appCtx = context.applicationContext ?: context
            val myConfig = loadMaterialYouConfigIfActive(appCtx)
            val activeGeometries = collectActiveGeometries(appCtx, myConfig)
            val decodeJob = synchronized(stateLock) {
                hydrateFromPrefsIfNeededLocked(appCtx)
                buildDecodeRequestIfNeededLocked(
                    appCtx = appCtx,
                    geometries = activeGeometries,
                    forceWhenMissingTier = true
                )
            }
            pushAllWidgets(appCtx)
            if (decodeJob != null) {
                scheduleArtworkDecode(appCtx, decodeJob)
            }
        }

        internal fun handleWidgetUpdate(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            providerClass: Class<out AppWidgetProvider>,
            pendingResult: BroadcastReceiver.PendingResult? = null
        ) {
            val appCtx = context.applicationContext ?: context
            val spec = WIDGET_VARIANTS.firstOrNull { it.providerClass == providerClass } ?: WIDGET_VARIANTS.first()
            val myConfig = loadMaterialYouConfigIfActive(appCtx)
            val widgetCfg = myConfig?.widgets?.forKind(spec.kind)
            val geometries = appWidgetIds.map { id ->
                val opts = try { appWidgetManager.getAppWidgetOptions(id) } catch (_: Throwable) { null }
                WidgetArtworkResolver.resolveGeometry(appCtx, spec, opts, widgetCfg)
            }.ifEmpty {
                listOf(WidgetArtworkResolver.resolveGeometry(appCtx, spec, null, widgetCfg))
            }

            val decodeJob = prepareWidgetStateForReceiver(appCtx, geometries)
            for (appWidgetId in appWidgetIds) {
                updateAppWidgetForSpec(appCtx, appWidgetManager, appWidgetId, spec)
            }
            if (decodeJob != null) {
                scheduleArtworkDecode(appCtx, decodeJob) {
                    finishPending(pendingResult)
                }
            } else {
                finishPending(pendingResult)
            }
        }

        internal fun handleWidgetOptionsChanged(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            newOptions: Bundle,
            providerClass: Class<out AppWidgetProvider>,
            pendingResult: BroadcastReceiver.PendingResult? = null
        ) {
            val appCtx = context.applicationContext ?: context
            val spec = WIDGET_VARIANTS.firstOrNull { it.providerClass == providerClass } ?: WIDGET_VARIANTS.first()
            val myConfig = loadMaterialYouConfigIfActive(appCtx)
            val widgetCfg = myConfig?.widgets?.forKind(spec.kind)
            val resizedGeometry = WidgetArtworkResolver.resolveGeometry(appCtx, spec, newOptions, widgetCfg)

            val decodeJob = prepareWidgetStateForReceiver(appCtx, listOf(resizedGeometry))
            updateAppWidgetForSpec(appCtx, appWidgetManager, appWidgetId, spec, explicitOptions = newOptions)

            if (decodeJob != null) {
                scheduleArtworkDecode(appCtx, decodeJob) {
                    finishPending(pendingResult)
                }
            } else {
                finishPending(pendingResult)
            }
        }

        internal fun handleWidgetReceive(
            context: Context,
            providerClass: Class<out AppWidgetProvider>,
            pendingResult: BroadcastReceiver.PendingResult? = null
        ) {
            val appCtx = context.applicationContext ?: context
            val spec = WIDGET_VARIANTS.firstOrNull { it.providerClass == providerClass } ?: WIDGET_VARIANTS.first()
            val myConfig = loadMaterialYouConfigIfActive(appCtx)
            val widgetCfg = myConfig?.widgets?.forKind(spec.kind)
            val appWidgetManager = try { AppWidgetManager.getInstance(appCtx) } catch (_: Throwable) { null }
            val ids = try {
                appWidgetManager?.getAppWidgetIds(ComponentName(appCtx, providerClass)) ?: IntArray(0)
            } catch (_: Throwable) {
                IntArray(0)
            }
            val geometries = ids.map { id ->
                val opts = try { appWidgetManager?.getAppWidgetOptions(id) } catch (_: Throwable) { null }
                WidgetArtworkResolver.resolveGeometry(appCtx, spec, opts, widgetCfg)
            }.ifEmpty {
                listOf(WidgetArtworkResolver.resolveGeometry(appCtx, spec, null, widgetCfg))
            }

            val decodeJob = prepareWidgetStateForReceiver(appCtx, geometries)
            if (appWidgetManager != null) {
                for (id in ids) {
                    updateAppWidgetForSpec(appCtx, appWidgetManager, id, spec)
                }
            }
            if (decodeJob != null) {
                scheduleArtworkDecode(appCtx, decodeJob) {
                    finishPending(pendingResult)
                }
            } else {
                finishPending(pendingResult)
            }
        }

        private fun finishPending(pendingResult: BroadcastReceiver.PendingResult?) {
            try {
                pendingResult?.finish()
            } catch (_: Throwable) {
            }
        }

        private fun loadMaterialYouConfigIfActive(context: Context): MaterialYouConfig? {
            val isMaterialYou = try {
                EnginePreferencesStore(context).loadSettings().themeMode == AppThemeMode.MATERIAL_YOU
            } catch (_: Throwable) {
                false
            }
            return if (isMaterialYou) {
                try { MaterialYouRepository.loadActiveConfigSnapshot(context) } catch (_: Throwable) { null }
            } else {
                null
            }
        }

        private fun collectActiveGeometries(
            context: Context,
            myConfig: MaterialYouConfig?
        ): List<WidgetArtworkGeometry> {
            val geometries = mutableListOf<WidgetArtworkGeometry>()
            try {
                val mgr = AppWidgetManager.getInstance(context)
                for (spec in WIDGET_VARIANTS) {
                    val widgetCfg = myConfig?.widgets?.forKind(spec.kind)
                    val ids = mgr.getAppWidgetIds(ComponentName(context, spec.providerClass))
                    for (id in ids) {
                        val opts = try { mgr.getAppWidgetOptions(id) } catch (_: Throwable) { null }
                        geometries += WidgetArtworkResolver.resolveGeometry(context, spec, opts, widgetCfg)
                    }
                }
            } catch (_: Throwable) {
            }
            if (geometries.isEmpty()) {
                val studioSpec = WIDGET_VARIANTS.first { it.kind == CinencciWidgetKind.STUDIO }
                val glassSpec = WIDGET_VARIANTS.first { it.kind == CinencciWidgetKind.GLASS }
                geometries += WidgetArtworkResolver.resolveGeometry(
                    context,
                    studioSpec,
                    null,
                    myConfig?.widgets?.forKind(CinencciWidgetKind.STUDIO)
                )
                geometries += WidgetArtworkResolver.resolveGeometry(
                    context,
                    glassSpec,
                    null,
                    myConfig?.widgets?.forKind(CinencciWidgetKind.GLASS)
                )
            }
            return geometries.distinctBy { "${it.targetResolutionPx}|${it.styleSignature}" }
        }

        private fun computeArtKey(
            artworkUri: String?,
            artworkDrawable: String?,
            trackUri: String?,
            trackFilePath: String?,
            trackSignatureHash: String?
        ): String {
            if (artworkUri.isNullOrBlank() &&
                artworkDrawable.isNullOrBlank() &&
                trackUri.isNullOrBlank() &&
                trackFilePath.isNullOrBlank() &&
                trackSignatureHash.isNullOrBlank()
            ) {
                return ""
            }
            return "${trackSignatureHash.orEmpty()}|${artworkUri.orEmpty()}|${artworkDrawable.orEmpty()}|${trackUri.orEmpty()}|${trackFilePath.orEmpty()}"
        }

        private fun resolveDrawableRes(context: Context, artworkDrawable: String?): Int {
            if (artworkDrawable.isNullOrBlank()) return R.drawable.ic_cinencci_splash_logo
            val resId = context.resources.getIdentifier(artworkDrawable, "drawable", context.packageName)
            return if (resId != 0) resId else R.drawable.ic_cinencci_splash_logo
        }

        private fun hydrateFromPrefsIfNeededLocked(context: Context) {
            if (hasHydratedFromPrefs) return
            hasHydratedFromPrefs = true
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                var savedTitle = prefs.getString(KEY_TITLE, null)
                if (savedTitle == null) {
                    val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
                    val legacyTitle = legacyPrefs.getString(KEY_TITLE, null)
                    if (legacyTitle != null) {
                        savedTitle = legacyTitle
                        prefs.edit()
                            .putString(KEY_TITLE, legacyTitle)
                            .putString(KEY_ARTIST, legacyPrefs.getString(KEY_ARTIST, IDLE_ARTIST))
                            .putString(KEY_ALBUM, legacyPrefs.getString(KEY_ALBUM, IDLE_ALBUM))
                            .putBoolean(KEY_IS_PLAYING, legacyPrefs.getBoolean(KEY_IS_PLAYING, false))
                            .putInt(KEY_PROGRESS_PCT, legacyPrefs.getInt(KEY_PROGRESS_PCT, 0))
                            .putBoolean(KEY_IS_SHUFFLE, legacyPrefs.getBoolean(KEY_IS_SHUFFLE, false))
                            .putString(KEY_REPEAT_MODE, legacyPrefs.getString(KEY_REPEAT_MODE, PlaybackRepeatMode.REPEAT_OFF.name))
                            .putString(KEY_ARTWORK_DRAWABLE, legacyPrefs.getString(KEY_ARTWORK_DRAWABLE, null))
                            .putString(KEY_ARTWORK_URI, legacyPrefs.getString(KEY_ARTWORK_URI, null))
                            .putString(KEY_TRACK_URI, legacyPrefs.getString(KEY_TRACK_URI, null))
                            .putString(KEY_TRACK_FILE_PATH, legacyPrefs.getString(KEY_TRACK_FILE_PATH, null))
                            .putString(KEY_TRACK_SIGNATURE, legacyPrefs.getString(KEY_TRACK_SIGNATURE, null))
                            .apply()
                    }
                }
                if (savedTitle != null) {
                    lastTrackTitle = savedTitle.ifBlank { IDLE_TITLE }
                    lastTrackArtist = prefs.getString(KEY_ARTIST, IDLE_ARTIST)?.ifBlank { IDLE_ARTIST } ?: IDLE_ARTIST
                    lastTrackAlbum = prefs.getString(KEY_ALBUM, IDLE_ALBUM)?.ifBlank { IDLE_ALBUM } ?: IDLE_ALBUM
                    lastIsPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
                    lastProgressPct = prefs.getInt(KEY_PROGRESS_PCT, 0).coerceIn(0, 100)
                    lastIsShuffle = prefs.getBoolean(KEY_IS_SHUFFLE, false)
                    val repName = prefs.getString(KEY_REPEAT_MODE, PlaybackRepeatMode.REPEAT_OFF.name)
                    lastRepeatMode = PlaybackRepeatMode.entries.firstOrNull { it.name == repName }
                        ?: PlaybackRepeatMode.REPEAT_OFF
                    lastArtworkDrawable = prefs.getString(KEY_ARTWORK_DRAWABLE, null)
                    lastArtworkUri = prefs.getString(KEY_ARTWORK_URI, null)
                    lastTrackUri = prefs.getString(KEY_TRACK_URI, null)
                    lastTrackFilePath = prefs.getString(KEY_TRACK_FILE_PATH, null)
                    lastTrackSignatureHash = prefs.getString(KEY_TRACK_SIGNATURE, null)
                    lastArtworkRes = resolveDrawableRes(context, lastArtworkDrawable)
                    currentTargetArtKey = computeArtKey(
                        artworkUri = lastArtworkUri,
                        artworkDrawable = lastArtworkDrawable,
                        trackUri = lastTrackUri,
                        trackFilePath = lastTrackFilePath,
                        trackSignatureHash = lastTrackSignatureHash
                    )
                }
            } catch (_: Throwable) {
            }
        }

        private fun persistStateLocked(context: Context) {
            try {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_TITLE, lastTrackTitle)
                    .putString(KEY_ARTIST, lastTrackArtist)
                    .putString(KEY_ALBUM, lastTrackAlbum)
                    .putBoolean(KEY_IS_PLAYING, lastIsPlaying)
                    .putInt(KEY_PROGRESS_PCT, lastProgressPct)
                    .putBoolean(KEY_IS_SHUFFLE, lastIsShuffle)
                    .putString(KEY_REPEAT_MODE, lastRepeatMode.name)
                    .putString(KEY_ARTWORK_DRAWABLE, lastArtworkDrawable)
                    .putString(KEY_ARTWORK_URI, lastArtworkUri)
                    .putString(KEY_TRACK_URI, lastTrackUri)
                    .putString(KEY_TRACK_FILE_PATH, lastTrackFilePath)
                    .putString(KEY_TRACK_SIGNATURE, lastTrackSignatureHash)
                    .apply()
            } catch (_: Throwable) {
            }
        }

        private fun buildDecodeRequestIfNeededLocked(
            appCtx: Context,
            geometries: List<WidgetArtworkGeometry>,
            forceWhenMissingTier: Boolean = false
        ): ArtDecodeRequest? {
            val targetKey = currentTargetArtKey
            if (targetKey.isEmpty()) return null

            val effectiveGeoms = geometries.ifEmpty {
                collectActiveGeometries(appCtx, loadMaterialYouConfigIfActive(appCtx))
            }
            val missingGeoms = effectiveGeoms.filter { geom ->
                val tk = tierCacheKey(targetKey, geom)
                !resolvedArtworkTiers.containsKey(tk) && !pendingTierKeys.contains(tk)
            }

            val needsPrimary = (lastDecodedArtKey != targetKey ||
                lastArtworkBitmap == null ||
                lastArtworkBitmap?.isRecycled == true) && pendingDecodeArtKey != targetKey

            if (!needsPrimary && (!forceWhenMissingTier || missingGeoms.isEmpty())) {
                if (missingGeoms.isEmpty()) return null
            }
            if (missingGeoms.isEmpty() && !needsPrimary) return null

            val geomsToSchedule = missingGeoms.ifEmpty { effectiveGeoms }
            pendingDecodeArtKey = targetKey
            geomsToSchedule.forEach { pendingTierKeys.add(tierCacheKey(targetKey, it)) }

            val req = ArtDecodeRequest(
                artKey = targetKey,
                title = lastTrackTitle,
                artist = lastTrackArtist,
                album = lastTrackAlbum,
                artworkDrawable = lastArtworkDrawable,
                artworkUri = lastArtworkUri,
                trackUri = lastTrackUri,
                trackFilePath = lastTrackFilePath,
                trackSignatureHash = lastTrackSignatureHash,
                geometries = geomsToSchedule
            )
            pendingDecodeRequest = req
            return req
        }

        private fun applyStateAndPrepareArtworkLocked(
            context: Context,
            title: String?,
            artist: String?,
            album: String?,
            isPlaying: Boolean,
            artworkDrawable: String?,
            artworkUri: String?,
            trackUri: String?,
            trackFilePath: String?,
            trackSignatureHash: String?,
            positionMs: Long,
            durationMs: Long,
            isShuffle: Boolean,
            repeatMode: PlaybackRepeatMode,
            geometries: List<WidgetArtworkGeometry>
        ): ArtDecodeRequest? {
            hasHydratedFromPrefs = true
            lastTrackTitle = title?.takeIf { it.isNotBlank() } ?: IDLE_TITLE
            lastTrackArtist = artist?.takeIf { it.isNotBlank() } ?: IDLE_ARTIST
            lastTrackAlbum = album?.takeIf { it.isNotBlank() } ?: IDLE_ALBUM
            lastIsPlaying = isPlaying
            lastIsShuffle = isShuffle
            lastRepeatMode = repeatMode
            lastProgressPct = if (durationMs > 0L) {
                ((positionMs.toFloat() / durationMs) * 100f).toInt().coerceIn(0, 100)
            } else {
                0
            }

            lastArtworkDrawable = artworkDrawable
            lastArtworkUri = artworkUri
            lastTrackUri = trackUri
            lastTrackFilePath = trackFilePath
            lastTrackSignatureHash = trackSignatureHash
            lastArtworkRes = resolveDrawableRes(context, artworkDrawable)

            val newArtKey = computeArtKey(
                artworkUri = artworkUri,
                artworkDrawable = artworkDrawable,
                trackUri = trackUri,
                trackFilePath = trackFilePath,
                trackSignatureHash = trackSignatureHash
            )
            val prevTargetKey = currentTargetArtKey
            currentTargetArtKey = newArtKey

            if (newArtKey != prevTargetKey || newArtKey != lastDecodedArtKey) {
                lastArtworkBitmap = null
                lastAdaptiveResolutionPx = 0
                resolvedArtworkTiers.clear()
                pendingTierKeys.clear()
            }

            persistStateLocked(context)

            if (newArtKey.isEmpty()) {
                lastDecodedArtKey = ""
                pendingDecodeArtKey = ""
                pendingDecodeRequest = null
                return null
            }

            val missingGeoms = geometries.filter { geom ->
                val tk = tierCacheKey(newArtKey, geom)
                !resolvedArtworkTiers.containsKey(tk) && !pendingTierKeys.contains(tk)
            }
            val cachedValid = lastDecodedArtKey == newArtKey &&
                lastArtworkBitmap?.let { !it.isRecycled && it.width > 0 && it.height > 0 } == true &&
                missingGeoms.isEmpty()

            if (cachedValid || (lastDecodedArtKey == newArtKey && lastArtworkBitmap == null && pendingDecodeArtKey != newArtKey && missingGeoms.isEmpty())) {
                return null
            }

            if (pendingDecodeArtKey == newArtKey && missingGeoms.isEmpty()) {
                return null
            }

            val geomsToSchedule = missingGeoms.ifEmpty { geometries }
            pendingDecodeArtKey = newArtKey
            geomsToSchedule.forEach { pendingTierKeys.add(tierCacheKey(newArtKey, it)) }

            val req = ArtDecodeRequest(
                artKey = newArtKey,
                title = lastTrackTitle,
                artist = lastTrackArtist,
                album = lastTrackAlbum,
                artworkDrawable = artworkDrawable,
                artworkUri = artworkUri,
                trackUri = trackUri,
                trackFilePath = trackFilePath,
                trackSignatureHash = trackSignatureHash,
                geometries = geomsToSchedule
            )
            pendingDecodeRequest = req
            return req
        }

        private fun prepareWidgetStateForReceiver(
            context: Context,
            geometries: List<WidgetArtworkGeometry>
        ): ArtDecodeRequest? {
            return synchronized(stateLock) {
                hydrateFromPrefsIfNeededLocked(context)
                val engine = AudioEngineHolder.instance
                if (engine != null) {
                    val activeRadio = engine.radioState.value
                    if (activeRadio.isRadioModeActive) {
                        val st = activeRadio.activeStation
                        val radioTitle = when {
                            activeRadio.isDataLimitExhausted -> "Data Allowance Exhausted"
                            st != null -> st.name
                            else -> "Internet Radio"
                        }
                        val radioArtist = when {
                            activeRadio.isDataLimitExhausted ->
                                "Streaming stopped • ${activeRadio.dataLimiter.usedFormatted} used"
                            !activeRadio.errorMessage.isNullOrBlank() -> activeRadio.errorMessage
                            activeRadio.isBuffering -> "Buffering stream..."
                            !activeRadio.liveIcyTitle.isNullOrBlank() -> activeRadio.liveIcyTitle
                            activeRadio.isPaused && st != null -> "Paused • ${st.locationLabel}"
                            st != null -> "${st.locationLabel} • ${st.technicalSpec}"
                            else -> "Select a station to stream"
                        }
                        val radioCodec = activeRadio.streamCodecLabel.ifBlank { st?.codec?.ifBlank { "LIVE" } ?: "LIVE" }
                        val radioAlbum = if (st != null) "Internet Radio • $radioCodec" else "Cinencci Internet Radio"
                        val favicon = st?.faviconUrl?.takeIf { it.isNotBlank() }

                        return@synchronized applyStateAndPrepareArtworkLocked(
                            context = context,
                            title = radioTitle,
                            artist = radioArtist,
                            album = radioAlbum,
                            isPlaying = activeRadio.isPlaying,
                            artworkDrawable = "ic_cinencci_splash_logo",
                            artworkUri = favicon,
                            trackUri = st?.resolvedUrl,
                            trackFilePath = null,
                            trackSignatureHash = "radio_${st?.stationUuid ?: "idle"}",
                            positionMs = 0L,
                            durationMs = 0L,
                            isShuffle = engine.isShuffle.value,
                            repeatMode = engine.repeatMode.value,
                            geometries = geometries
                        )
                    }

                    val track = engine.currentTrack.value
                    val dur = engine.durationMs.value
                    val pos = engine.playbackPositionMs.value
                    return@synchronized applyStateAndPrepareArtworkLocked(
                        context = context,
                        title = track?.title,
                        artist = track?.artist,
                        album = track?.album,
                        isPlaying = engine.isPlaying.value,
                        artworkDrawable = track?.artworkDrawable,
                        artworkUri = track?.artworkUri,
                        trackUri = track?.uri,
                        trackFilePath = track?.filePath,
                        trackSignatureHash = track?.signatureHash,
                        positionMs = pos,
                        durationMs = dur,
                        isShuffle = engine.isShuffle.value,
                        repeatMode = engine.repeatMode.value,
                        geometries = geometries
                    )
                }

                buildDecodeRequestIfNeededLocked(
                    appCtx = context,
                    geometries = geometries,
                    forceWhenMissingTier = true
                )
            }
        }

        private fun scheduleArtworkDecode(
            context: Context,
            request: ArtDecodeRequest,
            onFinished: (() -> Unit)? = null
        ) {
            val appCtx = context.applicationContext ?: context
            artExecutor.submit {
                try {
                    val isRadioKey = request.trackSignatureHash?.startsWith("radio_") == true
                    val trackFallback = if (!isRadioKey &&
                        (!request.trackUri.isNullOrBlank() ||
                            !request.trackFilePath.isNullOrBlank() ||
                            !request.trackSignatureHash.isNullOrBlank())
                    ) {
                        Track(
                            uri = request.trackUri ?: "",
                            filePath = request.trackFilePath ?: "",
                            title = request.title,
                            artist = request.artist,
                            album = request.album,
                            durationMs = 0L,
                            sampleRate = 48000,
                            bitDepth = 16,
                            bitrateKbps = 0,
                            format = "",
                            fileSizeBytes = 0L,
                            signatureHash = request.trackSignatureHash ?: "",
                            artworkDrawable = request.artworkDrawable,
                            artworkUri = request.artworkUri
                        )
                    } else {
                        null
                    }

                    val targetGeoms = request.geometries.ifEmpty {
                        collectActiveGeometries(appCtx, loadMaterialYouConfigIfActive(appCtx))
                    }

                    val newlyResolved = LinkedHashMap<String, ResolvedWidgetArtwork>()
                    var primaryResolved: ResolvedWidgetArtwork? = null

                    for (geom in targetGeoms) {
                        val tk = tierCacheKey(request.artKey, geom)
                        val rendered = WidgetArtworkResolver.renderAdaptiveArtwork(
                            context = appCtx,
                            artKey = request.artKey,
                            artworkUri = request.artworkUri,
                            artworkDrawable = request.artworkDrawable,
                            trackFallback = trackFallback,
                            geometry = geom
                        )
                        if (rendered != null) {
                            newlyResolved[tk] = rendered
                            if (primaryResolved == null ||
                                rendered.actualWidthPx > primaryResolved.actualWidthPx
                            ) {
                                primaryResolved = rendered
                            }
                        }
                    }

                    var shouldPush = false
                    synchronized(stateLock) {
                        targetGeoms.forEach { pendingTierKeys.remove(tierCacheKey(request.artKey, it)) }
                        if (pendingDecodeArtKey == request.artKey) {
                            pendingDecodeArtKey = ""
                        }
                        if (currentTargetArtKey == request.artKey) {
                            lastDecodedArtKey = request.artKey
                            newlyResolved.forEach { (k, v) -> resolvedArtworkTiers[k] = v }
                            if (primaryResolved != null) {
                                lastArtworkBitmap = primaryResolved.inlineBitmap
                                lastAdaptiveResolutionPx = maxOf(
                                    lastAdaptiveResolutionPx,
                                    primaryResolved.actualWidthPx
                                )
                            }
                            shouldPush = newlyResolved.isNotEmpty()
                        } else {
                            newlyResolved.values.forEach { res ->
                                val bmp = res.inlineBitmap
                                if (!bmp.isRecycled) {
                                    try { bmp.recycle() } catch (_: Throwable) {}
                                }
                            }
                        }
                    }
                    if (shouldPush) {
                        pushAllWidgets(appCtx)
                    }
                } catch (_: Throwable) {
                    synchronized(stateLock) {
                        request.geometries.forEach { pendingTierKeys.remove(tierCacheKey(request.artKey, it)) }
                        if (pendingDecodeArtKey == request.artKey) {
                            pendingDecodeArtKey = ""
                        }
                    }
                } finally {
                    onFinished?.invoke()
                }
            }
        }

        private fun pushAllWidgets(context: Context) {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                for (spec in WIDGET_VARIANTS) {
                    val ids = appWidgetManager.getAppWidgetIds(ComponentName(context, spec.providerClass))
                    for (id in ids) {
                        updateAppWidgetForSpec(context, appWidgetManager, id, spec)
                    }
                }
            } catch (_: Throwable) {
            }
        }

        fun resolveRepeatVisualState(
            repeatMode: PlaybackRepeatMode,
            isLightTheme: Boolean = false
        ): Triple<Int, Int, Int> {
            val activeCyan = if (isLightTheme) COLOR_CYAN_LIGHT_ACTIVE else COLOR_CYAN_ACTIVE
            val activeBg = if (isLightTheme) R.drawable.bg_widget_toggle_active_light else R.drawable.bg_widget_toggle_active
            val amberColor = if (isLightTheme) COLOR_AMBER_LIGHT_STOP else COLOR_AMBER_STOP
            val mutedOff = if (isLightTheme) COLOR_MUTED_LIGHT_OFF else COLOR_MUTED_OFF
            return when (repeatMode) {
                PlaybackRepeatMode.REPEAT_OFF -> Triple(R.drawable.ic_widget_repeat, mutedOff, 0)
                PlaybackRepeatMode.REPEAT_ALL -> Triple(R.drawable.ic_widget_repeat, activeCyan, activeBg)
                PlaybackRepeatMode.REPEAT_ONE -> Triple(R.drawable.ic_widget_repeat_one, activeCyan, activeBg)
                PlaybackRepeatMode.PLAY_THEN_STOP -> Triple(R.drawable.ic_widget_repeat_stop, amberColor, R.drawable.bg_widget_toggle_amber)
            }
        }

        fun updatePlaybackState(
            context: Context,
            title: String?,
            artist: String?,
            album: String? = null,
            isPlaying: Boolean,
            artworkDrawable: String?,
            artworkUri: String? = null,
            positionMs: Long = 0L,
            durationMs: Long = 1L,
            isShuffle: Boolean = lastIsShuffle,
            repeatMode: PlaybackRepeatMode = lastRepeatMode,
            trackUri: String? = null,
            trackFilePath: String? = null,
            trackSignatureHash: String? = null
        ) {
            val appCtx = context.applicationContext ?: context
            val myConfig = loadMaterialYouConfigIfActive(appCtx)
            val activeGeometries = collectActiveGeometries(appCtx, myConfig)

            val decodeRequest = synchronized(stateLock) {
                applyStateAndPrepareArtworkLocked(
                    context = appCtx,
                    title = title,
                    artist = artist,
                    album = album,
                    isPlaying = isPlaying,
                    artworkDrawable = artworkDrawable,
                    artworkUri = artworkUri,
                    trackUri = trackUri,
                    trackFilePath = trackFilePath,
                    trackSignatureHash = trackSignatureHash,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    isShuffle = isShuffle,
                    repeatMode = repeatMode,
                    geometries = activeGeometries
                )
            }

            pushAllWidgets(appCtx)

            if (decodeRequest != null) {
                scheduleArtworkDecode(appCtx, decodeRequest)
            }
        }

        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            updateAppWidgetForSpec(context, appWidgetManager, appWidgetId, WIDGET_VARIANTS.first())
        }

        internal fun updateAppWidgetForSpec(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            spec: WidgetVariantSpec,
            explicitOptions: Bundle? = null
        ) {
            val views = RemoteViews(context.packageName, spec.layoutResId)

            val myConfig = loadMaterialYouConfigIfActive(context)
            val isMaterialYou = myConfig != null
            val widgetCfg: SingleWidgetConfig? = myConfig?.widgets?.forKind(spec.kind)

            val options = explicitOptions ?: try {
                appWidgetManager.getAppWidgetOptions(appWidgetId)
            } catch (_: Throwable) {
                null
            }
            val geometry = WidgetArtworkResolver.resolveGeometry(context, spec, options, widgetCfg)

            val title: String
            val artist: String
            val album: String
            val progressPct: Int
            val isPlaying: Boolean
            val isShuffle: Boolean
            val repeatMode: PlaybackRepeatMode
            val artBitmap: Bitmap?
            val artRes: Int

            var missingTierDecodeRequest: ArtDecodeRequest? = null

            synchronized(stateLock) {
                hydrateFromPrefsIfNeededLocked(context)
                title = lastTrackTitle
                artist = lastTrackArtist
                album = lastTrackAlbum
                progressPct = lastProgressPct
                isPlaying = lastIsPlaying
                isShuffle = lastIsShuffle
                repeatMode = lastRepeatMode
                artRes = lastArtworkRes

                val artKey = currentTargetArtKey
                val exactTier = if (artKey.isNotEmpty()) {
                    resolvedArtworkTiers[tierCacheKey(artKey, geometry)]
                } else {
                    null
                }
                val fallbackTier = if (exactTier == null && artKey.isNotEmpty()) {
                    resolvedArtworkTiers.values.firstOrNull {
                        it.geometry.kind == spec.kind
                    } ?: resolvedArtworkTiers.values.firstOrNull()
                } else {
                    null
                }
                val chosenTier = exactTier ?: fallbackTier

                val candidateBmp = chosenTier?.inlineBitmap ?: lastArtworkBitmap
                artBitmap = if (candidateBmp != null && !candidateBmp.isRecycled &&
                    candidateBmp.width > 0 && candidateBmp.height > 0
                ) {
                    candidateBmp
                } else {
                    null
                }

                if (exactTier == null && artKey.isNotEmpty()) {
                    val tk = tierCacheKey(artKey, geometry)
                    if (!pendingTierKeys.contains(tk)) {
                        missingTierDecodeRequest = buildDecodeRequestIfNeededLocked(
                            appCtx = context,
                            geometries = listOf(geometry),
                            forceWhenMissingTier = true
                        )
                    }
                }
            }

            if (missingTierDecodeRequest != null) {
                scheduleArtworkDecode(context, missingTierDecodeRequest!!)
            }

            views.setTextViewText(R.id.widget_track_title, title)
            views.setTextViewText(R.id.widget_track_artist, artist)
            if (spec.hasAlbumText) {
                views.setTextViewText(R.id.widget_track_album, album)
                if (widgetCfg != null) {
                    views.setViewVisibility(
                        R.id.widget_track_album,
                        if (widgetCfg.showAlbumInfo) View.VISIBLE else View.GONE
                    )
                }
            }
            views.setProgressBar(R.id.widget_progress_bar, 100, progressPct, false)

            var iconTint = if (spec.isLightTheme) COLOR_ICON_LIGHT_THEME else COLOR_ICON_DARK_THEME
            var activeToggleTint = if (spec.isLightTheme) COLOR_CYAN_LIGHT_ACTIVE else COLOR_CYAN_ACTIVE
            var mutedToggleTint = if (spec.isLightTheme) COLOR_MUTED_LIGHT_OFF else COLOR_MUTED_OFF

            if (isMaterialYou && myConfig != null && widgetCfg != null) {
                val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val (scheme, _) = buildMaterialYouColorScheme(
                    colorConfig = myConfig.color,
                    systemDark = systemDark,
                    dynamicSchemeProvider = { dark ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                        } else {
                            null
                        }
                    }
                )

                val bgAlphaInt = (widgetCfg.bgTransparency.coerceIn(0.25f, 1.0f) * 255f).toInt()
                val rawBgArgb = if (widgetCfg.syncWithMaterialYouTheme) {
                    scheme.surfaceContainerHigh.toArgb()
                } else {
                    widgetCfg.customBgArgb?.toInt() ?: scheme.surfaceContainerHigh.toArgb()
                }
                val bgWithAlpha = (bgAlphaInt shl 24) or (rawBgArgb and 0x00FFFFFF)

                if (spec.kind != CinencciWidgetKind.COVER) {
                    views.setInt(R.id.widget_root, "setBackgroundColor", bgWithAlpha)
                }

                val titleColor = if (widgetCfg.syncWithMaterialYouTheme) {
                    if (spec.kind == CinencciWidgetKind.COVER) android.graphics.Color.WHITE else scheme.onSurface.toArgb()
                } else {
                    widgetCfg.customTitleArgb?.toInt() ?: scheme.onSurface.toArgb()
                }
                val subColor = if (widgetCfg.syncWithMaterialYouTheme) {
                    if (spec.kind == CinencciWidgetKind.COVER) 0xFFE2E8F0.toInt() else scheme.onSurfaceVariant.toArgb()
                } else {
                    widgetCfg.customSubtitleArgb?.toInt() ?: scheme.onSurfaceVariant.toArgb()
                }

                views.setTextColor(R.id.widget_track_title, titleColor)
                views.setTextColor(R.id.widget_track_artist, subColor)
                if (spec.hasAlbumText) {
                    views.setTextColor(R.id.widget_track_album, subColor)
                }

                views.setTextViewTextSize(
                    R.id.widget_track_title,
                    TypedValue.COMPLEX_UNIT_SP,
                    (spec.baseTitleSp * widgetCfg.textScale).coerceIn(10f, 24f)
                )
                views.setTextViewTextSize(
                    R.id.widget_track_artist,
                    TypedValue.COMPLEX_UNIT_SP,
                    (spec.baseArtistSp * widgetCfg.textScale).coerceIn(9f, 19f)
                )

                iconTint = if (widgetCfg.syncWithMaterialYouTheme) {
                    scheme.onSurface.toArgb()
                } else {
                    widgetCfg.customControlTintArgb?.toInt() ?: scheme.onSurface.toArgb()
                }
                activeToggleTint = if (widgetCfg.syncWithMaterialYouTheme) {
                    scheme.primary.toArgb()
                } else {
                    widgetCfg.customPlayBgArgb?.toInt() ?: scheme.primary.toArgb()
                }
                mutedToggleTint = scheme.onSurfaceVariant.toArgb()

                views.setViewVisibility(
                    R.id.widget_progress_bar,
                    if (widgetCfg.progressStyle == WidgetProgressStyle.HIDDEN) View.GONE else View.VISIBLE
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val progColor = if (widgetCfg.syncWithMaterialYouTheme) {
                        scheme.primary.toArgb()
                    } else {
                        widgetCfg.customProgressArgb?.toInt() ?: scheme.primary.toArgb()
                    }
                    views.setColorStateList(
                        R.id.widget_progress_bar,
                        "setProgressTintList",
                        android.content.res.ColorStateList.valueOf(progColor)
                    )
                }
            }

            if (spec.kind != CinencciWidgetKind.COVER && geometry.isCircle) {
                try {
                    views.setInt(
                        R.id.widget_album_art_frame,
                        "setBackgroundColor",
                        android.graphics.Color.TRANSPARENT
                    )
                } catch (_: Throwable) {
                }
            }

            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            views.setInt(R.id.widget_btn_play_pause, "setColorFilter", iconTint)
            views.setInt(R.id.widget_btn_prev, "setColorFilter", iconTint)
            views.setInt(R.id.widget_btn_next, "setColorFilter", iconTint)
            views.setContentDescription(
                R.id.widget_btn_play_pause,
                if (isPlaying) "Pause" else "Play"
            )

            if (spec.hasShuffleAndRepeat) {
                val showExtra = widgetCfg?.showShuffleRepeat ?: true
                val extraVis = if (showExtra) View.VISIBLE else View.GONE
                views.setViewVisibility(R.id.widget_btn_shuffle, extraVis)
                views.setViewVisibility(R.id.widget_btn_repeat, extraVis)

                val activeCyan = if (isMaterialYou) activeToggleTint else {
                    if (spec.isLightTheme) COLOR_CYAN_LIGHT_ACTIVE else COLOR_CYAN_ACTIVE
                }
                val activeBg = if (spec.isLightTheme) R.drawable.bg_widget_toggle_active_light else R.drawable.bg_widget_toggle_active
                val mutedOff = if (isMaterialYou) mutedToggleTint else {
                    if (spec.isLightTheme) COLOR_MUTED_LIGHT_OFF else COLOR_MUTED_OFF
                }

                views.setImageViewResource(R.id.widget_btn_shuffle, R.drawable.ic_widget_shuffle)
                views.setInt(
                    R.id.widget_btn_shuffle,
                    "setColorFilter",
                    if (isShuffle) activeCyan else mutedOff
                )
                views.setInt(
                    R.id.widget_btn_shuffle,
                    "setBackgroundResource",
                    if (isShuffle) activeBg else android.R.color.transparent
                )
                views.setContentDescription(
                    R.id.widget_btn_shuffle,
                    if (isShuffle) "Shuffle On" else "Shuffle Off"
                )

                val (repeatIconRes, defaultRepeatTint, repeatBgRes) = resolveRepeatVisualState(repeatMode, spec.isLightTheme)
                val resolvedRepeatTint = when {
                    !isMaterialYou -> defaultRepeatTint
                    repeatMode == PlaybackRepeatMode.REPEAT_OFF -> mutedOff
                    repeatMode == PlaybackRepeatMode.PLAY_THEN_STOP -> COLOR_AMBER_STOP
                    else -> activeCyan
                }
                views.setImageViewResource(R.id.widget_btn_repeat, repeatIconRes)
                views.setInt(R.id.widget_btn_repeat, "setColorFilter", resolvedRepeatTint)
                views.setInt(
                    R.id.widget_btn_repeat,
                    "setBackgroundResource",
                    if (repeatBgRes != 0) repeatBgRes else android.R.color.transparent
                )
                views.setContentDescription(
                    R.id.widget_btn_repeat,
                    "Repeat: ${repeatMode.label}"
                )
            }

            if (artBitmap != null) {
                views.setImageViewBitmap(R.id.widget_album_art, artBitmap)
            } else {
                views.setImageViewResource(R.id.widget_album_art, artRes)
            }

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

            val playPauseIntent = Intent(context, CinencciPlaybackService::class.java).apply {
                action = CinencciPlaybackService.ACTION_TOGGLE
            }
            val playPausePendingIntent = PendingIntent.getForegroundService(
                context,
                1,
                playPauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_play_pause, playPausePendingIntent)

            val nextIntent = Intent(context, CinencciPlaybackService::class.java).apply {
                action = CinencciPlaybackService.ACTION_NEXT
            }
            val nextPendingIntent = PendingIntent.getForegroundService(
                context,
                2,
                nextIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_next, nextPendingIntent)

            val prevIntent = Intent(context, CinencciPlaybackService::class.java).apply {
                action = CinencciPlaybackService.ACTION_PREV
            }
            val prevPendingIntent = PendingIntent.getForegroundService(
                context,
                3,
                prevIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_prev, prevPendingIntent)

            if (spec.hasShuffleAndRepeat) {
                val shuffleIntent = Intent(context, CinencciPlaybackService::class.java).apply {
                    action = CinencciPlaybackService.ACTION_SHUFFLE
                }
                val shufflePendingIntent = PendingIntent.getForegroundService(
                    context,
                    4,
                    shuffleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_btn_shuffle, shufflePendingIntent)

                val repeatIntent = Intent(context, CinencciPlaybackService::class.java).apply {
                    action = CinencciPlaybackService.ACTION_REPEAT
                }
                val repeatPendingIntent = PendingIntent.getForegroundService(
                    context,
                    5,
                    repeatIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_btn_repeat, repeatPendingIntent)
            }

            try {
                appWidgetManager.updateAppWidget(appWidgetId, views)
            } catch (_: Throwable) {
                var pushedSmaller = false
                if (artBitmap != null && !artBitmap.isRecycled && artBitmap.width > 192) {
                    var stepDown: Bitmap? = null
                    try {
                        stepDown = Bitmap.createScaledBitmap(artBitmap, 192, 192, true)
                        views.setImageViewBitmap(R.id.widget_album_art, stepDown)
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                        pushedSmaller = true
                    } catch (_: Throwable) {
                    } finally {
                        if (stepDown != null && stepDown !== artBitmap && !stepDown.isRecycled) {
                            try { stepDown.recycle() } catch (_: Throwable) {}
                        }
                    }
                }
                if (!pushedSmaller) {
                    try {
                        synchronized(stateLock) {
                            lastArtworkBitmap = null
                        }
                        views.setImageViewResource(R.id.widget_album_art, artRes)
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        @VisibleForTesting
        internal fun resolveGeometryForKindForTest(
            context: Context,
            kind: CinencciWidgetKind,
            options: Bundle? = null,
            cfg: SingleWidgetConfig? = null
        ): WidgetArtworkGeometry {
            val spec = WIDGET_VARIANTS.first { it.kind == kind }
            return WidgetArtworkResolver.resolveGeometry(context, spec, options, cfg)
        }

        @VisibleForTesting
        fun flushPendingArtworkJobsForTest(timeoutMs: Long = 3000L) {
            try {
                artExecutor.submit { }.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: Throwable) {
            }
        }

        @VisibleForTesting
        fun resetInMemoryStateForTest() {
            synchronized(stateLock) {
                hasHydratedFromPrefs = false
                lastTrackTitle = IDLE_TITLE
                lastTrackArtist = IDLE_ARTIST
                lastTrackAlbum = IDLE_ALBUM
                lastIsPlaying = false
                lastArtworkRes = R.drawable.ic_cinencci_splash_logo
                lastArtworkBitmap = null
                lastAdaptiveResolutionPx = 0
                lastProgressPct = 0
                lastIsShuffle = false
                lastRepeatMode = PlaybackRepeatMode.REPEAT_OFF
                lastArtworkDrawable = null
                lastArtworkUri = null
                lastTrackUri = null
                lastTrackFilePath = null
                lastTrackSignatureHash = null
                currentTargetArtKey = ""
                lastDecodedArtKey = ""
                pendingDecodeArtKey = ""
                pendingDecodeRequest = null
                resolvedArtworkTiers.clear()
                pendingTierKeys.clear()
            }
        }

        @VisibleForTesting
        fun getLastDecodedArtworkBitmapForTest(): Bitmap? = synchronized(stateLock) { lastArtworkBitmap }

        @VisibleForTesting
        fun getLastAdaptiveResolutionPxForTest(): Int = synchronized(stateLock) { lastAdaptiveResolutionPx }

        @VisibleForTesting
        fun getLastTrackTitleForTest(): String = synchronized(stateLock) { lastTrackTitle }
    }
}
