package com.example.audio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.example.MainActivity
import com.example.R
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.PlaybackLifecycleState
import com.example.audio.engine.PlaybackRepeatMode
import com.example.data.art.ArtworkManager
import com.example.data.model.Track
import com.example.ui.widget.WidgetArtworkResolver
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class CinencciPlaybackService : Service() {

    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var becomingNoisyReceiver: BroadcastReceiver? = null
    private var lastWakeLockAcquireMs: Long = 0L
    @Volatile
    private var isForegroundActive: Boolean = false

    override fun onCreate() {
        super.onCreate()
        activeServiceInstance = this
        ensureNotificationChannel(this)
        setupWakeLock()
        applyWakeLockForState(currentLifecycleStateCache)
        setupBecomingNoisyReceiver()
        setupMediaSession()

        // Immediate startForeground call prevents Android 8+ crash
        val initialNotification = buildNotification(
            context = this,
            track = currentTrackCache,
            isPlaying = currentIsPlayingCache,
            positionMs = currentPositionMsCache,
            durationMs = currentDurationMsCache,
            transportBadge = currentBadgeCache,
            lifecycleState = currentLifecycleStateCache
        )
        startForegroundTyped(initialNotification)
    }

    private fun startForegroundTyped(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForegroundActive = true
        } catch (e: Exception) {
            Log.e("CinencciPlaybackService", "Error starting foreground service", e)
        }
    }

    private fun setupWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Cinencci:PlaybackLock").apply {
            setReferenceCounted(false)
        }
    }

    private fun setupBecomingNoisyReceiver() {
        becomingNoisyReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    val engine = AudioEngineHolder.instance
                    if (engine?.shouldIgnoreBecomingNoisyBroadcast() == true) {
                        Log.d("CinencciPlaybackService", "Ignoring kernel-detach BECOMING_NOISY while Generic USB DAC remains attached")
                        return
                    }
                    Log.d("CinencciPlaybackService", "Audio becoming noisy (headset unplugged / BT disconnected) -> Auto-pausing")
                    engine?.recordBecomingNoisyInterruption()
                    engine?.pause()
                }
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        registerReceiver(becomingNoisyReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { action ->
            when (action) {
                ACTION_PLAY -> AudioEngineHolder.instance?.resume()
                ACTION_PAUSE -> AudioEngineHolder.instance?.pause()
                ACTION_TOGGLE -> AudioEngineHolder.instance?.togglePlayPause()
                ACTION_NEXT -> AudioEngineHolder.instance?.skipToNext()
                ACTION_PREV -> AudioEngineHolder.instance?.skipToPrevious()
                ACTION_SHUFFLE -> AudioEngineHolder.instance?.toggleShuffle()
                ACTION_REPEAT -> AudioEngineHolder.instance?.cycleRepeatMode()
                ACTION_STOP -> {
                    AudioEngineHolder.instance?.pause()
                    releaseWakeLock()
                    isForegroundActive = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }

        // Re-ensure foreground state on start command
        applyWakeLockForState(currentLifecycleStateCache)
        val notification = buildNotification(
            context = this,
            track = currentTrackCache,
            isPlaying = currentIsPlayingCache,
            positionMs = currentPositionMsCache,
            durationMs = currentDurationMsCache,
            transportBadge = currentBadgeCache,
            lifecycleState = currentLifecycleStateCache
        )
        startForegroundTyped(notification)

        val shouldStaySticky = AudioEngineHolder.instance?.isPlaying?.value == true ||
            currentLifecycleStateCache.isWakeLockRequired
        return if (shouldStaySticky) START_STICKY else START_NOT_STICKY
    }

    private fun setupMediaSession() {
        mediaSession = MediaSession(this, "CinencciMasterMediaSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    AudioEngineHolder.instance?.resume()
                }

                override fun onPause() {
                    AudioEngineHolder.instance?.pause()
                }

                override fun onSkipToNext() {
                    AudioEngineHolder.instance?.skipToNext()
                }

                override fun onSkipToPrevious() {
                    AudioEngineHolder.instance?.skipToPrevious()
                }

                override fun onSeekTo(pos: Long) {
                    AudioEngineHolder.instance?.seekTo(pos)
                }

                override fun onStop() {
                    AudioEngineHolder.instance?.pause()
                    releaseWakeLock()
                    isForegroundActive = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            })
            isActive = true
        }
        activeMediaSession = mediaSession
        applyRemoteVolumeBindingLocked(cachedUseRemoteBitPerfectVol, cachedRemoteVolStep100)
    }

    private fun applyWakeLockForState(state: PlaybackLifecycleState) {
        if (state.isWakeLockRequired) {
            acquireWakeLock()
        } else {
            releaseWakeLock()
        }
    }

    private fun acquireWakeLock() {
        try {
            val now = SystemClock.elapsedRealtime()
            val held = wakeLock?.isHeld == true
            if (!held || (now - lastWakeLockAcquireMs) > 30 * 60 * 1000L) {
                wakeLock?.acquire(6 * 3600 * 1000L) // Safe 6-hour renewable hold
                lastWakeLockAcquireMs = now
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            lastWakeLockAcquireMs = 0L
        } catch (_: Exception) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isForegroundActive = false
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        try {
            becomingNoisyReceiver?.let { unregisterReceiver(it) }
        } catch (_: Exception) {}
        releaseWakeLock()
        mediaSession?.release()
        activeMediaSession = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "cinencci_playback_channel_v2"
        const val NOTIFICATION_ID = 1001

        const val ACTION_PLAY = "com.example.cinencci.ACTION_PLAY"
        const val ACTION_PAUSE = "com.example.cinencci.ACTION_PAUSE"
        const val ACTION_TOGGLE = "com.example.cinencci.ACTION_TOGGLE"
        const val ACTION_NEXT = "com.example.cinencci.ACTION_NEXT"
        const val ACTION_PREV = "com.example.cinencci.ACTION_PREV"
        const val ACTION_SHUFFLE = "com.example.cinencci.ACTION_SHUFFLE"
        const val ACTION_REPEAT = "com.example.cinencci.ACTION_REPEAT"
        const val ACTION_STOP = "com.example.cinencci.ACTION_STOP"

        @Volatile
        private var activeServiceInstance: CinencciPlaybackService? = null
        private var activeMediaSession: MediaSession? = null
        private var currentTrackCache: Track? = null
        private var currentIsPlayingCache: Boolean = false
        private var currentPositionMsCache: Long = 0L
        private var currentDurationMsCache: Long = 0L
        private var currentBadgeCache: String = "STANDARD"
        private var currentLifecycleStateCache: PlaybackLifecycleState = PlaybackLifecycleState.IDLE
        private var currentIsShuffleCache: Boolean = false
        private var currentRepeatModeCache: PlaybackRepeatMode = PlaybackRepeatMode.REPEAT_OFF
        private var lastMediaSessionMetadataKey: String = ""
        @Volatile private var cachedUseRemoteBitPerfectVol: Boolean = false
        @Volatile private var cachedRemoteVolStep100: Int = 100
        private var activeVolumeProvider: VolumeProvider? = null
        private var appliedRemoteVolMode: Boolean? = null

        private val notifArtExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "CinencciNotifArtwork").apply { isDaemon = true }
        }
        private val pendingRemoteArtUrls = ConcurrentHashMap.newKeySet<String>()
        private val cachedRemoteArtPaths = ConcurrentHashMap<String, String>()

        fun syncRemoteVolumeState(useRemoteBitPerfect: Boolean, step100: Int) {
            val safeStep = step100.coerceIn(0, 100)
            cachedUseRemoteBitPerfectVol = useRemoteBitPerfect
            cachedRemoteVolStep100 = safeStep
            applyRemoteVolumeBindingLocked(useRemoteBitPerfect, safeStep)
        }

        private fun applyRemoteVolumeBindingLocked(useRemoteBitPerfect: Boolean, step100: Int) {
            val session = activeMediaSession ?: return
            if (useRemoteBitPerfect) {
                val existing = activeVolumeProvider
                if (appliedRemoteVolMode != true || existing == null) {
                    val provider = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, 100, step100) {
                        override fun onAdjustVolume(direction: Int) {
                            AudioEngineHolder.instance?.adjustBitPerfectVolumeStep(direction)
                        }

                        override fun onSetVolumeTo(volume: Int) {
                            AudioEngineHolder.instance?.setBitPerfectVolumeStep100(volume)
                        }
                    }
                    activeVolumeProvider = provider
                    try {
                        session.setPlaybackToRemote(provider)
                        appliedRemoteVolMode = true
                    } catch (_: Throwable) {}
                } else if (existing.currentVolume != step100) {
                    try {
                        existing.currentVolume = step100
                    } catch (_: Throwable) {}
                }
            } else if (appliedRemoteVolMode != false) {
                activeVolumeProvider = null
                try {
                    session.setPlaybackToLocal(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    appliedRemoteVolMode = false
                } catch (_: Throwable) {}
            }
        }

        private fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (notificationManager.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Cinencci Master Playback",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Cinencci Audiophile Media Playback and Notification Controls"
                        setShowBadge(false)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    }
                    notificationManager.createNotificationChannel(channel)
                }
            }
        }

        fun updateNotification(
            context: Context,
            track: Track?,
            isPlaying: Boolean,
            positionMs: Long,
            durationMs: Long,
            transportBadge: String,
            isShuffle: Boolean = currentIsShuffleCache,
            repeatMode: PlaybackRepeatMode = currentRepeatModeCache,
            lifecycleState: PlaybackLifecycleState = if (isPlaying) PlaybackLifecycleState.PLAYING else PlaybackLifecycleState.PAUSED
        ) {
            ensureNotificationChannel(context)
            currentTrackCache = track
            currentIsPlayingCache = isPlaying
            currentPositionMsCache = positionMs
            currentDurationMsCache = durationMs
            currentBadgeCache = transportBadge
            currentLifecycleStateCache = lifecycleState
            currentIsShuffleCache = isShuffle
            currentRepeatModeCache = repeatMode

            val svc = activeServiceInstance
            svc?.applyWakeLockForState(lifecycleState)

            if (track == null) return

            // Start the foreground service only when it is not already active in foreground;
            // avoids background startForegroundService() calls during screen-off progress ticks.
            if (svc == null || !svc.isForegroundActive) {
                val serviceIntent = Intent(context, CinencciPlaybackService::class.java)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(serviceIntent)
                    } else {
                        context.startService(serviceIntent)
                    }
                } catch (_: Exception) {}
            }

            val notification = buildNotification(
                context = context,
                track = track,
                isPlaying = isPlaying,
                positionMs = positionMs,
                durationMs = durationMs,
                transportBadge = transportBadge,
                isShuffle = isShuffle,
                repeatMode = repeatMode,
                lifecycleState = lifecycleState
            )

            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                notificationManager.notify(NOTIFICATION_ID, notification)
            } catch (_: Exception) {}
        }

        private fun buildNotification(
            context: Context,
            track: Track?,
            isPlaying: Boolean,
            positionMs: Long,
            durationMs: Long,
            transportBadge: String,
            isShuffle: Boolean = currentIsShuffleCache,
            repeatMode: PlaybackRepeatMode = currentRepeatModeCache,
            lifecycleState: PlaybackLifecycleState = currentLifecycleStateCache
        ): Notification {
            val title = track?.title ?: "No Active Track"
            val artist = track?.artist ?: "Cinencci Audio Engine"
            val album = track?.album ?: "Idle"

            val artworkBitmap = decodeNotificationArtwork(
                context = context,
                track = track,
                artworkUri = track?.artworkUri,
                artworkDrawable = track?.artworkDrawable
            )

            activeMediaSession?.let { session ->
                val sessionState = when (lifecycleState) {
                    PlaybackLifecycleState.PLAYING -> PlaybackState.STATE_PLAYING
                    PlaybackLifecycleState.SELECTED,
                    PlaybackLifecycleState.PREPARING,
                    PlaybackLifecycleState.OPENING,
                    PlaybackLifecycleState.CONFIGURED -> PlaybackState.STATE_BUFFERING
                    PlaybackLifecycleState.STARTING,
                    PlaybackLifecycleState.RECOVERING -> PlaybackState.STATE_CONNECTING
                    PlaybackLifecycleState.PAUSED -> PlaybackState.STATE_PAUSED
                    PlaybackLifecycleState.ERROR -> PlaybackState.STATE_ERROR
                    PlaybackLifecycleState.IDLE,
                    PlaybackLifecycleState.STOPPED -> PlaybackState.STATE_STOPPED
                }
                val stateBuilder = PlaybackState.Builder()
                    .setState(
                        sessionState,
                        positionMs,
                        if (lifecycleState == PlaybackLifecycleState.PLAYING) 1.0f else 0.0f
                    )
                    .setActions(
                        PlaybackState.ACTION_PLAY or
                                PlaybackState.ACTION_PAUSE or
                                PlaybackState.ACTION_PLAY_PAUSE or
                                PlaybackState.ACTION_SKIP_TO_NEXT or
                                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                                PlaybackState.ACTION_SEEK_TO or
                                PlaybackState.ACTION_STOP
                    )
                session.setPlaybackState(stateBuilder.build())

                val artKey = "${track?.signatureHash.orEmpty()}|${track?.artworkUri.orEmpty()}|${track?.artworkDrawable.orEmpty()}|${artworkBitmap != null}"
                val metadataKey = "$title|$artist|$album|${durationMs.coerceAtLeast(0L)}|$artKey"
                if (metadataKey != lastMediaSessionMetadataKey) {
                    lastMediaSessionMetadataKey = metadataKey
                    val metaBuilder = MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                        .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
                        .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs.coerceAtLeast(0L))
                    if (artworkBitmap != null) {
                        metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, artworkBitmap)
                    }
                    session.setMetadata(metaBuilder.build())
                }
            }

            val contentIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val shuffleIntent = PendingIntent.getService(
                context,
                10,
                Intent(context, CinencciPlaybackService::class.java).apply { action = ACTION_SHUFFLE },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val prevIntent = PendingIntent.getService(
                context,
                11,
                Intent(context, CinencciPlaybackService::class.java).apply { action = ACTION_PREV },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val toggleIntent = PendingIntent.getService(
                context,
                12,
                Intent(context, CinencciPlaybackService::class.java).apply { action = ACTION_TOGGLE },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val nextIntent = PendingIntent.getService(
                context,
                13,
                Intent(context, CinencciPlaybackService::class.java).apply { action = ACTION_NEXT },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val repeatIntent = PendingIntent.getService(
                context,
                14,
                Intent(context, CinencciPlaybackService::class.java).apply { action = ACTION_REPEAT },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val isRadioTrack = track?.id == -1001L
            val formatSpec = when {
                track == null -> transportBadge
                isRadioTrack -> "LIVE STREAM • ${track.format} • $transportBadge"
                else -> "${track.format} • ${track.sampleRateFormatted} • $transportBadge"
            }

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }

            builder
                .setSmallIcon(R.drawable.ic_cinencci_notif_mono)
                .setContentTitle(title)
                .setContentText("$artist — $album")
                .setSubText(formatSpec)
                .setContentIntent(contentIntent)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(lifecycleState == PlaybackLifecycleState.PLAYING || lifecycleState.isTransitioning)
                .setProgress(durationMs.toInt().coerceAtLeast(100), positionMs.toInt().coerceAtLeast(0), isRadioTrack && lifecycleState == PlaybackLifecycleState.PREPARING)

            if (artworkBitmap != null) {
                builder.setLargeIcon(artworkBitmap)
            }

            val shuffleAction = Notification.Action.Builder(
                R.drawable.ic_widget_shuffle,
                if (isShuffle) "Shuffle On" else "Shuffle Off",
                shuffleIntent
            ).build()

            val prevAction = Notification.Action.Builder(
                R.drawable.ic_widget_prev,
                "Previous",
                prevIntent
            ).build()

            val toggleAction = Notification.Action.Builder(
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                if (isPlaying) "Pause" else "Play",
                toggleIntent
            ).build()

            val nextAction = Notification.Action.Builder(
                R.drawable.ic_widget_next,
                "Next",
                nextIntent
            ).build()

            val (repeatIcon, repeatLabel) = when (repeatMode) {
                PlaybackRepeatMode.REPEAT_OFF -> R.drawable.ic_widget_repeat to "Repeat Off"
                PlaybackRepeatMode.REPEAT_ALL -> R.drawable.ic_widget_repeat to "Repeat All"
                PlaybackRepeatMode.REPEAT_ONE -> R.drawable.ic_widget_repeat_one to "Repeat One"
                PlaybackRepeatMode.PLAY_THEN_STOP -> R.drawable.ic_widget_repeat_stop to "Play & Stop"
            }
            val repeatAction = Notification.Action.Builder(
                repeatIcon,
                repeatLabel,
                repeatIntent
            ).build()

            builder.addAction(shuffleAction)
            builder.addAction(prevAction)
            builder.addAction(toggleAction)
            builder.addAction(nextAction)
            builder.addAction(repeatAction)

            val mediaStyle = Notification.MediaStyle()
                .setShowActionsInCompactView(1, 2, 3)
            activeMediaSession?.let {
                mediaStyle.setMediaSession(it.sessionToken)
            }
            builder.style = mediaStyle

            return builder.build()
        }

        private var lastNotifArtKey: String = ""
        private var lastNotifArtBitmap: Bitmap? = null
        private val notifArtLock = Any()

        private fun decodeNotificationArtwork(
            context: Context,
            track: Track?,
            artworkUri: String?,
            artworkDrawable: String?,
            targetSize: Int = 256
        ): Bitmap? {
            val resolvedUri = if (!artworkUri.isNullOrBlank() &&
                (artworkUri.startsWith("http://", ignoreCase = true) ||
                    artworkUri.startsWith("https://", ignoreCase = true))
            ) {
                val cachedPath = cachedRemoteArtPaths[artworkUri]
                if (cachedPath != null) {
                    cachedPath
                } else {
                    scheduleRemoteArtworkFetch(context, artworkUri)
                    null
                }
            } else {
                artworkUri
            }

            val artKey = "${track?.signatureHash.orEmpty()}|${resolvedUri.orEmpty()}|${artworkDrawable.orEmpty()}|${track?.uri.orEmpty()}|${track?.filePath.orEmpty()}"
            if (artKey == "||||") {
                synchronized(notifArtLock) {
                    lastNotifArtKey = ""
                    lastNotifArtBitmap = null
                }
                return null
            }
            synchronized(notifArtLock) {
                val cached = lastNotifArtBitmap
                if (artKey == lastNotifArtKey && cached != null && !cached.isRecycled && cached.width > 0 && cached.height > 0) {
                    return cached
                }
            }

            val remoteLocalBmp = if (!resolvedUri.isNullOrBlank() && resolvedUri != artworkUri) {
                WidgetArtworkResolver.decodeLocalFileTrueColor(resolvedUri, targetSize)
            } else {
                null
            }
            if (remoteLocalBmp != null) {
                synchronized(notifArtLock) {
                    lastNotifArtKey = artKey
                    lastNotifArtBitmap = remoteLocalBmp
                }
                return remoteLocalBmp
            }

            val sampled = if (!resolvedUri.isNullOrBlank() || (track != null && track.id != -1001L)) {
                ArtworkManager.loadSampledBitmapBlocking(
                    context = context,
                    source = resolvedUri,
                    targetWidth = targetSize,
                    targetHeight = targetSize,
                    trackFallback = track?.takeIf { it.id != -1001L }
                )
            } else {
                null
            }
            if (sampled != null) {
                synchronized(notifArtLock) {
                    lastNotifArtKey = artKey
                    lastNotifArtBitmap = sampled
                }
                return sampled
            }

            val drawableBmp = WidgetArtworkResolver.decodeBoundedDrawableBitmap(
                context = context,
                artworkDrawable = artworkDrawable,
                maxPx = targetSize,
                config = Bitmap.Config.ARGB_8888
            )
            if (drawableBmp != null) {
                synchronized(notifArtLock) {
                    lastNotifArtKey = artKey
                    lastNotifArtBitmap = drawableBmp
                }
                return drawableBmp
            }

            synchronized(notifArtLock) {
                lastNotifArtKey = artKey
                lastNotifArtBitmap = null
            }
            return null
        }

        private fun scheduleRemoteArtworkFetch(context: Context, imageUrl: String) {
            if (!pendingRemoteArtUrls.add(imageUrl)) return
            val appCtx = context.applicationContext ?: context
            notifArtExecutor.submit {
                try {
                    val downloaded = WidgetArtworkResolver.loadRemoteImageBoundedToDisk(appCtx, imageUrl)
                    if (!downloaded.isNullOrBlank()) {
                        cachedRemoteArtPaths[imageUrl] = downloaded
                        val activeTrack = currentTrackCache
                        if (activeTrack != null && activeTrack.artworkUri == imageUrl) {
                            updateNotification(
                                context = appCtx,
                                track = activeTrack,
                                isPlaying = currentIsPlayingCache,
                                positionMs = currentPositionMsCache,
                                durationMs = currentDurationMsCache,
                                transportBadge = currentBadgeCache,
                                isShuffle = currentIsShuffleCache,
                                repeatMode = currentRepeatModeCache,
                                lifecycleState = currentLifecycleStateCache
                            )
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    pendingRemoteArtUrls.remove(imageUrl)
                }
            }
        }
    }
}

object AudioEngineHolder {
    var instance: AudioEngine? = null
}
