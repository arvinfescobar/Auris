package com.example.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import androidx.annotation.VisibleForTesting
import com.example.MainActivity
import com.example.R
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.service.AudioEngineHolder
import com.example.audio.service.AurisPlaybackService
import com.example.data.art.ArtworkManager
import com.example.data.model.Track
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal data class WidgetVariantSpec(
    val providerClass: Class<out AppWidgetProvider>,
    val layoutResId: Int,
    val isLightTheme: Boolean,
    val hasAlbumText: Boolean,
    val hasShuffleAndRepeat: Boolean
)

class AurisMusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = try { goAsync() } catch (_: Throwable) { null }
        handleWidgetUpdate(context, appWidgetManager, appWidgetIds, AurisMusicWidgetProvider::class.java, pending)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val pending = try { goAsync() } catch (_: Throwable) { null }
        handleWidgetReceive(context, AurisMusicWidgetProvider::class.java, pending)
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

        private val WIDGET_VARIANTS: List<WidgetVariantSpec> = listOf(
            WidgetVariantSpec(
                providerClass = AurisMusicWidgetProvider::class.java,
                layoutResId = R.layout.widget_auris_glass,
                isLightTheme = false,
                hasAlbumText = true,
                hasShuffleAndRepeat = true
            ),
            WidgetVariantSpec(
                providerClass = AurisCompactWidgetProvider::class.java,
                layoutResId = R.layout.widget_auris_compact_pill,
                isLightTheme = false,
                hasAlbumText = false,
                hasShuffleAndRepeat = false
            ),
            WidgetVariantSpec(
                providerClass = AurisCoverWidgetProvider::class.java,
                layoutResId = R.layout.widget_auris_square_cover,
                isLightTheme = false,
                hasAlbumText = false,
                hasShuffleAndRepeat = false
            ),
            WidgetVariantSpec(
                providerClass = AurisFrostWidgetProvider::class.java,
                layoutResId = R.layout.widget_auris_light_frost,
                isLightTheme = true,
                hasAlbumText = true,
                hasShuffleAndRepeat = true
            ),
            WidgetVariantSpec(
                providerClass = AurisStudioWidgetProvider::class.java,
                layoutResId = R.layout.widget_auris_studio_editorial,
                isLightTheme = false,
                hasAlbumText = true,
                hasShuffleAndRepeat = true
            )
        )

        private const val IDLE_TITLE = "No Active Track"
        private const val IDLE_ARTIST = "Auris Audio Engine • Idle"
        private const val IDLE_ALBUM = "Tap to open Auris"

        private const val PREFS_NAME = "auris_widget_state_v1"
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

        private const val WIDGET_MAX_ARTWORK_PX = 288
        private const val WIDGET_MAX_IPC_BYTES = 262_144 // 256 KB Binder IPC cap

        private val stateLock = Any()
        private val artExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "AurisWidgetArtwork").apply { isDaemon = true }
        }

        @Volatile private var hasHydratedFromPrefs: Boolean = false
        @Volatile private var lastTrackTitle: String = IDLE_TITLE
        @Volatile private var lastTrackArtist: String = IDLE_ARTIST
        @Volatile private var lastTrackAlbum: String = IDLE_ALBUM
        @Volatile private var lastIsPlaying: Boolean = false
        @Volatile private var lastArtworkRes: Int = R.drawable.auris_splash_logo
        @Volatile private var lastArtworkBitmap: Bitmap? = null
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
            val trackSignatureHash: String?
        )

        @Volatile
        private var pendingDecodeRequest: ArtDecodeRequest? = null

        internal fun handleWidgetUpdate(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            providerClass: Class<out AppWidgetProvider>,
            pendingResult: BroadcastReceiver.PendingResult? = null
        ) {
            val appCtx = context.applicationContext ?: context
            val spec = WIDGET_VARIANTS.firstOrNull { it.providerClass == providerClass } ?: WIDGET_VARIANTS.first()
            val decodeJobKey = prepareWidgetStateForReceiver(appCtx)
            for (appWidgetId in appWidgetIds) {
                updateAppWidgetForSpec(appCtx, appWidgetManager, appWidgetId, spec)
            }
            if (decodeJobKey != null) {
                scheduleArtworkDecode(appCtx, decodeJobKey) {
                    try {
                        pendingResult?.finish()
                    } catch (_: Throwable) {
                    }
                }
            } else {
                try {
                    pendingResult?.finish()
                } catch (_: Throwable) {
                }
            }
        }

        internal fun handleWidgetReceive(
            context: Context,
            providerClass: Class<out AppWidgetProvider>,
            pendingResult: BroadcastReceiver.PendingResult? = null
        ) {
            val appCtx = context.applicationContext ?: context
            val spec = WIDGET_VARIANTS.firstOrNull { it.providerClass == providerClass } ?: WIDGET_VARIANTS.first()
            val decodeJobKey = prepareWidgetStateForReceiver(appCtx)
            try {
                val appWidgetManager = AppWidgetManager.getInstance(appCtx)
                val ids = appWidgetManager.getAppWidgetIds(ComponentName(appCtx, providerClass))
                for (id in ids) {
                    updateAppWidgetForSpec(appCtx, appWidgetManager, id, spec)
                }
            } catch (_: Throwable) {
            }
            if (decodeJobKey != null) {
                scheduleArtworkDecode(appCtx, decodeJobKey) {
                    try {
                        pendingResult?.finish()
                    } catch (_: Throwable) {
                    }
                }
            } else {
                try {
                    pendingResult?.finish()
                } catch (_: Throwable) {
                }
            }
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
            if (artworkDrawable.isNullOrBlank()) return R.drawable.auris_splash_logo
            val resId = context.resources.getIdentifier(artworkDrawable, "drawable", context.packageName)
            return if (resId != 0) resId else R.drawable.auris_splash_logo
        }

        private fun hydrateFromPrefsIfNeededLocked(context: Context) {
            if (hasHydratedFromPrefs) return
            hasHydratedFromPrefs = true
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val savedTitle = prefs.getString(KEY_TITLE, null)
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
            repeatMode: PlaybackRepeatMode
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
                // Immediately drop stale bitmap from previous track so it never flashes or persists
                lastArtworkBitmap = null
            }

            persistStateLocked(context)

            if (newArtKey.isEmpty()) {
                lastDecodedArtKey = ""
                pendingDecodeArtKey = ""
                pendingDecodeRequest = null
                return null
            }

            val cachedValid = lastDecodedArtKey == newArtKey &&
                lastArtworkBitmap?.let { !it.isRecycled && it.width > 0 && it.height > 0 } == true
            if (cachedValid || (lastDecodedArtKey == newArtKey && lastArtworkBitmap == null && pendingDecodeArtKey != newArtKey)) {
                return null
            }

            if (pendingDecodeArtKey == newArtKey) {
                return null
            }

            pendingDecodeArtKey = newArtKey
            val req = ArtDecodeRequest(
                artKey = newArtKey,
                title = lastTrackTitle,
                artist = lastTrackArtist,
                album = lastTrackAlbum,
                artworkDrawable = artworkDrawable,
                artworkUri = artworkUri,
                trackUri = trackUri,
                trackFilePath = trackFilePath,
                trackSignatureHash = trackSignatureHash
            )
            pendingDecodeRequest = req
            return req
        }

        private fun prepareWidgetStateForReceiver(context: Context): ArtDecodeRequest? {
            return synchronized(stateLock) {
                hydrateFromPrefsIfNeededLocked(context)
                val engine = AudioEngineHolder.instance
                if (engine != null) {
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
                        repeatMode = engine.repeatMode.value
                    )
                }

                // Engine is inactive (e.g. cold boot / process restart): decode persisted artwork if needed
                val targetKey = currentTargetArtKey
                val needsDecode = targetKey.isNotEmpty() &&
                    (lastDecodedArtKey != targetKey || lastArtworkBitmap == null || lastArtworkBitmap?.isRecycled == true) &&
                    pendingDecodeArtKey != targetKey
                if (needsDecode) {
                    pendingDecodeArtKey = targetKey
                    ArtDecodeRequest(
                        artKey = targetKey,
                        title = lastTrackTitle,
                        artist = lastTrackArtist,
                        album = lastTrackAlbum,
                        artworkDrawable = lastArtworkDrawable,
                        artworkUri = lastArtworkUri,
                        trackUri = lastTrackUri,
                        trackFilePath = lastTrackFilePath,
                        trackSignatureHash = lastTrackSignatureHash
                    ).also { pendingDecodeRequest = it }
                } else {
                    null
                }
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
                    val trackFallback = if (!request.trackUri.isNullOrBlank() ||
                        !request.trackFilePath.isNullOrBlank() ||
                        !request.trackSignatureHash.isNullOrBlank()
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

                    val decoded = downsampleWidgetBitmapSafe(
                        context = appCtx,
                        artworkUri = request.artworkUri,
                        artworkDrawable = request.artworkDrawable,
                        trackFallback = trackFallback
                    )

                    var shouldPush = false
                    synchronized(stateLock) {
                        if (pendingDecodeArtKey == request.artKey) {
                            pendingDecodeArtKey = ""
                        }
                        if (currentTargetArtKey == request.artKey) {
                            lastDecodedArtKey = request.artKey
                            lastArtworkBitmap = decoded
                            shouldPush = true
                        }
                    }
                    if (shouldPush) {
                        pushAllWidgets(appCtx)
                    }
                } catch (_: Throwable) {
                    synchronized(stateLock) {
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
                    repeatMode = repeatMode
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
            spec: WidgetVariantSpec
        ) {
            val views = RemoteViews(context.packageName, spec.layoutResId)

            val title: String
            val artist: String
            val album: String
            val progressPct: Int
            val isPlaying: Boolean
            val isShuffle: Boolean
            val repeatMode: PlaybackRepeatMode
            val artBitmap: Bitmap?
            val artRes: Int

            synchronized(stateLock) {
                hydrateFromPrefsIfNeededLocked(context)
                title = lastTrackTitle
                artist = lastTrackArtist
                album = lastTrackAlbum
                progressPct = lastProgressPct
                isPlaying = lastIsPlaying
                isShuffle = lastIsShuffle
                repeatMode = lastRepeatMode
                val bmp = lastArtworkBitmap
                artBitmap = if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) bmp else null
                artRes = lastArtworkRes
            }

            views.setTextViewText(R.id.widget_track_title, title)
            views.setTextViewText(R.id.widget_track_artist, artist)
            if (spec.hasAlbumText) {
                views.setTextViewText(R.id.widget_track_album, album)
            }
            views.setProgressBar(R.id.widget_progress_bar, 100, progressPct, false)

            val iconTint = if (spec.isLightTheme) COLOR_ICON_LIGHT_THEME else COLOR_ICON_DARK_THEME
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
                val activeCyan = if (spec.isLightTheme) COLOR_CYAN_LIGHT_ACTIVE else COLOR_CYAN_ACTIVE
                val activeBg = if (spec.isLightTheme) R.drawable.bg_widget_toggle_active_light else R.drawable.bg_widget_toggle_active
                val mutedOff = if (spec.isLightTheme) COLOR_MUTED_LIGHT_OFF else COLOR_MUTED_OFF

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

                val (repeatIconRes, repeatTint, repeatBgRes) = resolveRepeatVisualState(repeatMode, spec.isLightTheme)
                views.setImageViewResource(R.id.widget_btn_repeat, repeatIconRes)
                views.setInt(R.id.widget_btn_repeat, "setColorFilter", repeatTint)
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

            val playPauseIntent = Intent(context, AurisPlaybackService::class.java).apply {
                action = AurisPlaybackService.ACTION_TOGGLE
            }
            val playPausePendingIntent = PendingIntent.getService(
                context,
                1,
                playPauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_play_pause, playPausePendingIntent)

            val nextIntent = Intent(context, AurisPlaybackService::class.java).apply {
                action = AurisPlaybackService.ACTION_NEXT
            }
            val nextPendingIntent = PendingIntent.getService(
                context,
                2,
                nextIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_next, nextPendingIntent)

            val prevIntent = Intent(context, AurisPlaybackService::class.java).apply {
                action = AurisPlaybackService.ACTION_PREV
            }
            val prevPendingIntent = PendingIntent.getService(
                context,
                3,
                prevIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_prev, prevPendingIntent)

            if (spec.hasShuffleAndRepeat) {
                val shuffleIntent = Intent(context, AurisPlaybackService::class.java).apply {
                    action = AurisPlaybackService.ACTION_SHUFFLE
                }
                val shufflePendingIntent = PendingIntent.getService(
                    context,
                    4,
                    shuffleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_btn_shuffle, shufflePendingIntent)

                val repeatIntent = Intent(context, AurisPlaybackService::class.java).apply {
                    action = AurisPlaybackService.ACTION_REPEAT
                }
                val repeatPendingIntent = PendingIntent.getService(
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

        private fun downsampleWidgetBitmapSafe(
            context: Context,
            artworkUri: String?,
            artworkDrawable: String?,
            trackFallback: Track?
        ): Bitmap? {
            return try {
                // Never recycle a Bitmap returned from ArtworkManager.loadSampledBitmapBlocking because it may live in ArtworkManager.memoryCache
                val decodedFromManager = if (!artworkUri.isNullOrBlank() || trackFallback != null) {
                    ArtworkManager.loadSampledBitmapBlocking(
                        context = context,
                        source = artworkUri,
                        targetWidth = WIDGET_MAX_ARTWORK_PX,
                        targetHeight = WIDGET_MAX_ARTWORK_PX,
                        trackFallback = trackFallback
                    )
                } else {
                    null
                }

                val candidate = decodedFromManager ?: decodeBoundedDrawableBitmap(context, artworkDrawable) ?: return null
                val cameFromCache = decodedFromManager === candidate

                var ownScaledBitmap: Bitmap? = null
                val sized = if (candidate.width > WIDGET_MAX_ARTWORK_PX || candidate.height > WIDGET_MAX_ARTWORK_PX) {
                    val ratio = minOf(
                        WIDGET_MAX_ARTWORK_PX.toFloat() / candidate.width.coerceAtLeast(1),
                        WIDGET_MAX_ARTWORK_PX.toFloat() / candidate.height.coerceAtLeast(1)
                    )
                    val w = (candidate.width * ratio).toInt().coerceIn(1, WIDGET_MAX_ARTWORK_PX)
                    val h = (candidate.height * ratio).toInt().coerceIn(1, WIDGET_MAX_ARTWORK_PX)
                    val s = Bitmap.createScaledBitmap(candidate, w, h, true)
                    if (s !== candidate) {
                        ownScaledBitmap = s
                        if (!cameFromCache) {
                            candidate.recycle()
                        }
                    }
                    s
                } else {
                    candidate
                }

                val compact = if (sized.config != Bitmap.Config.RGB_565) {
                    val converted = sized.copy(Bitmap.Config.RGB_565, false)
                    if (converted != null) {
                        if (converted !== sized && (ownScaledBitmap === sized || !cameFromCache)) {
                            sized.recycle()
                        }
                        converted
                    } else {
                        sized
                    }
                } else {
                    sized
                }

                if (compact.allocationByteCount > WIDGET_MAX_IPC_BYTES) {
                    if (!cameFromCache || compact !== decodedFromManager) {
                        compact.recycle()
                    }
                    null
                } else {
                    compact
                }
            } catch (_: Throwable) {
                null
            }
        }

        private fun decodeBoundedDrawableBitmap(context: Context, artworkDrawable: String?): Bitmap? {
            if (artworkDrawable.isNullOrBlank()) return null
            val resId = context.resources.getIdentifier(artworkDrawable, "drawable", context.packageName)
            if (resId == 0) return null
            return try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeResource(context.resources, resId, bounds)
                var sample = 1
                while ((bounds.outWidth / (sample * 2)) >= WIDGET_MAX_ARTWORK_PX &&
                    (bounds.outHeight / (sample * 2)) >= WIDGET_MAX_ARTWORK_PX
                ) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val bmp = BitmapFactory.decodeResource(context.resources, resId, opts)
                if (ArtworkManager.validateBitmap(bmp)) bmp else null
            } catch (_: Throwable) {
                null
            }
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
                lastArtworkRes = R.drawable.auris_splash_logo
                lastArtworkBitmap = null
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
            }
        }

        @VisibleForTesting
        fun getLastDecodedArtworkBitmapForTest(): Bitmap? = synchronized(stateLock) { lastArtworkBitmap }

        @VisibleForTesting
        fun getLastTrackTitleForTest(): String = synchronized(stateLock) { lastTrackTitle }
    }
}
