package com.medhat.dhikri

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Media3 playback engine with an immediate foreground notification and transport actions. */
class Media3PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var mediaSession: MediaSession? = null
    private var remainingPlays = 1
    private var currentUri: Uri? = null
    private var currentTitle: String = "ذِكري"

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_ALARM)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SONIFICATION)
                    .build(),
                false
            )
            setWakeMode(C.WAKE_MODE_LOCAL)
            addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    testLastPlaybackError = error.message ?: error.errorCodeName
                    updateForegroundNotification("تعذر تشغيل التسجيل")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        testCurrentDurationMs = player.duration
                    }
                    if (playbackState != Player.STATE_ENDED) return
                    remainingPlays--
                    testPlayCompletedCount++
                    val uri = currentUri
                    if (remainingPlays > 0 && uri != null) {
                        setMediaItem(MediaItem.fromUri(uri))
                        prepare()
                        play()
                        testPlayStartedCount++
                        updateForegroundNotification("جارٍ تشغيل التسجيل")
                    } else {
                        stop()
                        clearMediaItems()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    testIsPlaying = isPlaying
                    updateForegroundNotification(if (isPlaying) "يعمل الآن" else "متوقف مؤقتًا")
                }
            })
        }
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    // Use the app's notification with explicit pause/resume/stop actions instead of
    // Media3's generic notification. Keep foreground promotion under this service's control.
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        ensureForeground(if (player.isPlaying) "يعمل الآن" else "متوقف مؤقتًا")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService() must be promoted immediately, before preparing/decoding media.
        ensureForeground("جارٍ تجهيز التسجيل")
        val serviceResult = super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP, "stop" -> {
                player.stop()
                player.clearMediaItems()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return serviceResult
            }
            ACTION_PAUSE, "pause" -> {
                player.pause()
                updateForegroundNotification("متوقف مؤقتًا")
                return serviceResult
            }
            ACTION_RESUME, "resume" -> {
                player.play()
                updateForegroundNotification("يعمل الآن")
                return serviceResult
            }
        }

        val rawUri = intent?.getStringExtra(EXTRA_AUDIO) ?: return serviceResult
        currentUri = Uri.parse(rawUri)
        currentTitle = intent.getStringExtra(EXTRA_TITLE) ?: "ذِكري"
        remainingPlays = intent.getIntExtra(EXTRA_COUNT, 1).coerceAtLeast(1)
        player.volume = intent.getIntExtra(EXTRA_VOLUME, 80).coerceIn(0, 100) / 100f
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(currentUri!!)
                .setMediaMetadata(
                    androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(currentTitle)
                        .build()
                )
                .build()
        )
        player.prepare()
        player.play()
        testPlayStartedCount++
        updateForegroundNotification("جارٍ تشغيل التسجيل")
        return serviceResult
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(NOTIFICATION_CHANNEL, "تشغيل الأذكار", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val actionIntent = Intent(this, AudioActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            this, requestCode, actionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildPlaybackNotification(status: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, NOTIFICATION_CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(currentTitle)
            .setContentText(status)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(
                android.R.drawable.ic_media_pause, "إيقاف مؤقت",
                actionPendingIntent(ACTION_PAUSE, 42)
            ).build())
            .addAction(Notification.Action.Builder(
                android.R.drawable.ic_media_play, "استئناف",
                actionPendingIntent(ACTION_RESUME, 43)
            ).build())
            .addAction(Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel, "إيقاف",
                actionPendingIntent(ACTION_STOP, 44)
            ).build())
        return builder.build()
    }

    private fun ensureForeground(status: String) {
        val notification = buildPlaybackNotification(status)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        testForegroundStartCount++
    }

    private fun updateForegroundNotification(status: String) {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildPlaybackNotification(status))
        }
    }

    override fun onDestroy() {
        mediaSession?.release()
        player.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 41
        private const val NOTIFICATION_CHANNEL = "dhikri_media_playback"

        @Volatile var testPlayStartedCount = 0
            private set
        @Volatile var testPlayCompletedCount = 0
            private set
        @Volatile var testForegroundStartCount = 0
            private set
        @Volatile var testLastPlaybackError: String? = null
            private set
        @Volatile var testCurrentDurationMs: Long = C.TIME_UNSET
            private set
        @Volatile var testIsPlaying: Boolean = false
            private set

        fun resetTestState() {
            testPlayStartedCount = 0
            testPlayCompletedCount = 0
            testForegroundStartCount = 0
            testLastPlaybackError = null
            testCurrentDurationMs = C.TIME_UNSET
            testIsPlaying = false
        }

        fun start(context: Context, audio: String, title: String, count: Int, volume: Int) {
            val intent = Intent(context, Media3PlaybackService::class.java)
                .putExtra(EXTRA_AUDIO, audio)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_COUNT, count)
                .putExtra(EXTRA_VOLUME, volume)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }

        const val ACTION_PAUSE = "com.medhat.dhikri.MEDIA_PAUSE"
        const val ACTION_RESUME = "com.medhat.dhikri.MEDIA_RESUME"
        const val ACTION_STOP = "com.medhat.dhikri.MEDIA_STOP"
        const val EXTRA_AUDIO = "audio"
        const val EXTRA_TITLE = "title"
        const val EXTRA_COUNT = "count"
        const val EXTRA_VOLUME = "volume"
    }
}
