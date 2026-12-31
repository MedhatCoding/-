package com.medhat.dhikri

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import androidx.media3.session.MediaSessionService

/** Media3 playback engine with an immediate foreground notification and transport actions. */
@OptIn(UnstableApi::class)
class Media3PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var mediaSession: MediaSession? = null
    private data class PlaybackRequest(val uris: List<Uri>, val title: String, val count: Int, val volume: Int) { val uri: Uri get() = uris.first() }
    private val playbackQueue = java.util.ArrayDeque<PlaybackRequest>()
    private var currentRequest: PlaybackRequest? = null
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
                    startNextQueuedRequestOrFinish()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        testCurrentDurationMs = player.duration
                    }
                    if (playbackState != Player.STATE_ENDED) return
                    remainingPlays--
                    testPlayCompletedCount++
                    val request = currentRequest
                    if (remainingPlays > 0 && request != null) {
                        loadRequest(request)
                    } else {
                        startNextQueuedRequestOrFinish()
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    testIsPlaying = isPlaying
                    updateForegroundNotification(if (isPlaying) "يعمل الآن" else "متوقف مؤقتًا")
                }
            })
        }
        val stopCommand = SessionCommand(ACTION_SESSION_STOP, Bundle.EMPTY)
        val playbackButtons = listOf(
            CommandButton.Builder(CommandButton.ICON_PAUSE)
                .setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
                .setDisplayName("إيقاف مؤقت / استئناف")
                .setSlots(CommandButton.SLOT_CENTRAL)
                .build(),
            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setIconResId(android.R.drawable.ic_menu_close_clear_cancel)
                .setSessionCommand(stopCommand)
                .setDisplayName("إيقاف")
                .setSlots(CommandButton.SLOT_FORWARD, CommandButton.SLOT_OVERFLOW)
                .build()
        )
        mediaSession = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult {
                    val accepted = MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                        .buildUpon()
                        .add(stopCommand)
                        .build()
                    return accepted
                        .setAvailableSessionCommands(commands)
                        .setMediaButtonPreferences(playbackButtons)
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle
                ): ListenableFuture<SessionResult> {
                    if (customCommand.customAction == ACTION_SESSION_STOP) {
                        playbackQueue.clear()
                        testQueuedRequestCount = 0
                        currentRequest = null
                        currentUri = null
                        player.stop()
                        player.clearMediaItems()
                        testIsPlaying = false
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .setMediaButtonPreferences(playbackButtons)
            .build()
        testMediaButtonPreferenceCount = mediaSession?.mediaButtonPreferences?.size ?: 0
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
                playbackQueue.clear()
                testQueuedRequestCount = 0
                currentRequest = null
                currentUri = null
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

        val rawUris = intent?.getStringArrayListExtra(EXTRA_AUDIO_LIST).orEmpty()
        val uris = if (rawUris.isNotEmpty()) {
            rawUris.map { SharedAudioLibrary.resolveUri(this, it) }
        } else {
            val rawUri = intent?.getStringExtra(EXTRA_AUDIO) ?: return serviceResult
            listOf(SharedAudioLibrary.resolveUri(this, rawUri))
        }
        val request = PlaybackRequest(
            uris = uris,
            title = intent?.getStringExtra(EXTRA_TITLE) ?: "ذِكري",
            count = (intent?.getIntExtra(EXTRA_COUNT, 1) ?: 1).coerceAtLeast(1),
            volume = (intent?.getIntExtra(EXTRA_VOLUME, 80) ?: 80).coerceIn(0, 100)
        )
        // A second reminder must never replace an already playing long recording.
        // Queue it and start it only after the current recording and its repeats finish.
        if (currentRequest != null) {
            // A long recording can span several repeats of the same alarm.
            // Keep one pending copy of a reminder rather than growing an unbounded
            // queue of identical requests while the current recording is still active.
            val alreadyPending = playbackQueue.any { it.uri == request.uri && it.title == request.title }
            val alreadyPlaying = currentUri == request.uri && currentTitle == request.title
            if (!alreadyPending && !alreadyPlaying) playbackQueue.addLast(request)
            testQueuedRequestCount = playbackQueue.size
            updateForegroundNotification(
                if (alreadyPending || alreadyPlaying) "التذكير موجود بالفعل في التشغيل أو الانتظار"
                else "يوجد تذكير آخر في الانتظار"
            )
        } else {
            beginRequest(request)
        }
        return serviceResult
    }

    private fun beginRequest(request: PlaybackRequest) {
        currentRequest = request
        currentTitle = request.title
        currentUri = request.uri
        remainingPlays = request.count
        loadRequest(request)
    }

    private fun loadRequest(request: PlaybackRequest) {
        currentRequest = request
        currentTitle = request.title
        currentUri = request.uri
        player.volume = request.volume / 100f
        val metadata = androidx.media3.common.MediaMetadata.Builder().setTitle(request.title).build()
        player.setMediaItems(request.uris.map { uri ->
            MediaItem.Builder().setUri(uri).setMediaMetadata(metadata).build()
        })
        player.prepare()
        player.play()
        testPlayStartedCount++
        testCurrentTitle = currentTitle
        updateForegroundNotification("جارٍ تشغيل التسجيل")
    }

    private fun startNextQueuedRequestOrFinish() {
        if (playbackQueue.isNotEmpty()) {
            val next = playbackQueue.removeFirst()
            testQueuedRequestCount = playbackQueue.size
            beginRequest(next)
        } else {
            currentRequest = null
            currentUri = null
            player.stop()
            player.clearMediaItems()
            testIsPlaying = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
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
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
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
        playbackQueue.clear()
        testQueuedRequestCount = 0
        currentRequest = null
        currentUri = null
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
        @Volatile var testQueuedRequestCount: Int = 0
            private set
        @Volatile var testCurrentTitle: String = ""
            private set
        @Volatile var testMediaButtonPreferenceCount: Int = 0
            private set

        fun resetTestState() {
            testPlayStartedCount = 0
            testPlayCompletedCount = 0
            testForegroundStartCount = 0
            testLastPlaybackError = null
            testCurrentDurationMs = C.TIME_UNSET
            testIsPlaying = false
            testQueuedRequestCount = 0
            testCurrentTitle = ""
            testMediaButtonPreferenceCount = 0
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

        fun startPlaylist(context: Context, audioUrls: List<String>, title: String, volume: Int) {
            require(audioUrls.isNotEmpty()) { "Audio playlist cannot be empty" }
            val intent = Intent(context, Media3PlaybackService::class.java)
                .putStringArrayListExtra(EXTRA_AUDIO_LIST, ArrayList(audioUrls))
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_COUNT, 1)
                .putExtra(EXTRA_VOLUME, volume)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }

        const val ACTION_SESSION_STOP = "com.medhat.dhikri.SESSION_STOP"
        const val ACTION_PAUSE = "com.medhat.dhikri.MEDIA_PAUSE"
        const val ACTION_RESUME = "com.medhat.dhikri.MEDIA_RESUME"
        const val ACTION_STOP = "com.medhat.dhikri.MEDIA_STOP"
        const val EXTRA_AUDIO = "audio"
        const val EXTRA_AUDIO_LIST = "audio_list"
        const val EXTRA_TITLE = "title"
        const val EXTRA_COUNT = "count"
        const val EXTRA_VOLUME = "volume"
    }
}
