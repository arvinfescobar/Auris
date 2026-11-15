package com.example.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.service.AudioEngineHolder
import com.example.audio.service.AurisPlaybackService
import java.io.File

class AurisMusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        syncFromActiveEngineIfPresent()
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        syncFromActiveEngineIfPresent()
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val ids = appWidgetManager.getAppWidgetIds(ComponentName(context, AurisMusicWidgetProvider::class.java))
        for (id in ids) {
            updateAppWidget(context, appWidgetManager, id)
        }
    }

    companion object {
        private const val COLOR_CYAN_ACTIVE = 0xFF00D9F5.toInt()
        private const val COLOR_AMBER_STOP = 0xFFFFB347.toInt()
        private const val COLOR_MUTED_OFF = 0xFF64748B.toInt()

        private var lastTrackTitle: String = "Auris Master"
        private var lastTrackArtist: String = "Audiophile Artist"
        private var lastTrackAlbum: String = "Master Studio Album"
        private var lastIsPlaying: Boolean = false
        private var lastArtworkRes: Int = R.drawable.auris_splash_logo
        private var lastArtworkBitmap: Bitmap? = null
        private var lastProgressPct: Int = 0
        private var lastIsShuffle: Boolean = false
        private var lastRepeatMode: PlaybackRepeatMode = PlaybackRepeatMode.REPEAT_ALL

        private fun syncFromActiveEngineIfPresent() {
            val engine = AudioEngineHolder.instance ?: return
            lastIsShuffle = engine.isShuffle.value
            lastRepeatMode = engine.repeatMode.value
            lastIsPlaying = engine.isPlaying.value
            engine.currentTrack.value?.let { track ->
                lastTrackTitle = track.title
                lastTrackArtist = track.artist
                lastTrackAlbum = track.album
            }
            val dur = engine.durationMs.value
            val pos = engine.playbackPositionMs.value
            if (dur > 0L) {
                lastProgressPct = ((pos.toFloat() / dur) * 100f).toInt().coerceIn(0, 100)
            }
        }

        fun resolveRepeatVisualState(repeatMode: PlaybackRepeatMode): Triple<Int, Int, Int> {
            return when (repeatMode) {
                PlaybackRepeatMode.REPEAT_OFF -> Triple(R.drawable.ic_widget_repeat, COLOR_MUTED_OFF, 0)
                PlaybackRepeatMode.REPEAT_ALL -> Triple(R.drawable.ic_widget_repeat, COLOR_CYAN_ACTIVE, R.drawable.bg_widget_toggle_active)
                PlaybackRepeatMode.REPEAT_ONE -> Triple(R.drawable.ic_widget_repeat_one, COLOR_CYAN_ACTIVE, R.drawable.bg_widget_toggle_active)
                PlaybackRepeatMode.PLAY_THEN_STOP -> Triple(R.drawable.ic_widget_repeat_stop, COLOR_AMBER_STOP, R.drawable.bg_widget_toggle_amber)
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
            repeatMode: PlaybackRepeatMode = lastRepeatMode
        ) {
            lastTrackTitle = title ?: "Auris Master"
            lastTrackArtist = artist ?: "Audiophile Artist"
            lastTrackAlbum = album ?: "Master Studio Album"
            lastIsPlaying = isPlaying
            lastIsShuffle = isShuffle
            lastRepeatMode = repeatMode
            lastProgressPct = if (durationMs > 0) ((positionMs.toFloat() / durationMs) * 100).toInt().coerceIn(0, 100) else 0

            lastArtworkBitmap = if (!artworkUri.isNullOrEmpty()) {
                com.example.data.art.ArtworkManager.loadSampledBitmapBlocking(
                    context = context,
                    source = artworkUri,
                    targetWidth = 200,
                    targetHeight = 200
                )
            } else {
                null
            }

            if (lastArtworkBitmap == null && !artworkDrawable.isNullOrEmpty()) {
                val resId = context.resources.getIdentifier(artworkDrawable, "drawable", context.packageName)
                lastArtworkRes = if (resId != 0) resId else R.drawable.auris_splash_logo
            } else if (lastArtworkBitmap == null) {
                lastArtworkRes = R.drawable.auris_splash_logo
            }

            val appWidgetManager = AppWidgetManager.getInstance(context)
            val ids = appWidgetManager.getAppWidgetIds(ComponentName(context, AurisMusicWidgetProvider::class.java))
            for (id in ids) {
                updateAppWidget(context, appWidgetManager, id)
            }
        }

        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_auris_glass)

            views.setTextViewText(R.id.widget_track_title, lastTrackTitle)
            views.setTextViewText(R.id.widget_track_artist, lastTrackArtist)
            views.setTextViewText(R.id.widget_track_album, lastTrackAlbum)
            views.setProgressBar(R.id.widget_progress_bar, 100, lastProgressPct, false)

            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (lastIsPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            views.setContentDescription(
                R.id.widget_btn_play_pause,
                if (lastIsPlaying) "Pause" else "Play"
            )

            // Distinct visual indicator for Shuffle ON vs OFF
            views.setImageViewResource(R.id.widget_btn_shuffle, R.drawable.ic_widget_shuffle)
            views.setInt(
                R.id.widget_btn_shuffle,
                "setColorFilter",
                if (lastIsShuffle) COLOR_CYAN_ACTIVE else COLOR_MUTED_OFF
            )
            views.setInt(
                R.id.widget_btn_shuffle,
                "setBackgroundResource",
                if (lastIsShuffle) R.drawable.bg_widget_toggle_active else android.R.color.transparent
            )
            views.setContentDescription(
                R.id.widget_btn_shuffle,
                if (lastIsShuffle) "Shuffle On" else "Shuffle Off"
            )

            // Distinct visual indicator for Repeat mode (Off / All / One / Play & Stop)
            val (repeatIconRes, repeatTint, repeatBgRes) = resolveRepeatVisualState(lastRepeatMode)
            views.setImageViewResource(R.id.widget_btn_repeat, repeatIconRes)
            views.setInt(R.id.widget_btn_repeat, "setColorFilter", repeatTint)
            views.setInt(
                R.id.widget_btn_repeat,
                "setBackgroundResource",
                if (repeatBgRes != 0) repeatBgRes else android.R.color.transparent
            )
            views.setContentDescription(
                R.id.widget_btn_repeat,
                "Repeat: ${lastRepeatMode.label}"
            )

            if (lastArtworkBitmap != null) {
                views.setImageViewBitmap(R.id.widget_album_art, lastArtworkBitmap)
            } else {
                views.setImageViewResource(R.id.widget_album_art, lastArtworkRes)
            }

            // Open app on root click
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

            // Play/Pause pending intent directed to AurisPlaybackService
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

            // Next track pending intent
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

            // Prev track pending intent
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

            // Shuffle pending intent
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

            // Repeat pending intent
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

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
