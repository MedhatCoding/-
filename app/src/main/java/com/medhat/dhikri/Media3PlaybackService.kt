package com.medhat.dhikri

import android.content.Context
import android.os.Build
import android.content.Intent
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Media3 playback engine; Android media controls are backed by a MediaSession. */
class Media3PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var mediaSession: MediaSession? = null
    private var remainingPlays = 1
    private var currentUri: Uri? = null
    private var currentTitle: String = "ذِكري"

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_ALARM)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SONIFICATION)
                    .build(),
                true
            )
            setWakeMode(C.WAKE_MODE_LOCAL)
            addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    testLastPlaybackError = error.message ?: error.errorCodeName
                    stopSelf()
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState != Player.STATE_ENDED) return
                    remainingPlays--
                    testPlayCompletedCount++
                    val uri = currentUri
                    if (remainingPlays > 0 && uri != null) {
                        setMediaItem(MediaItem.fromUri(uri))
                        prepare()
                        play()
                        testPlayStartedCount++
                    } else {
                        stop()
                        clearMediaItems()
                        stopSelf()
                    }
                }
            })
        }
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val serviceResult = super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP, "stop" -> {
                player.stop()
                player.clearMediaItems()
                stopSelf()
                return serviceResult
            }
            ACTION_PAUSE, "pause" -> {
                player.pause()
                return serviceResult
            }
            ACTION_RESUME, "resume" -> {
                player.play()
                return Service.START_NOT_STICKY
            }
        }
        val rawUri = intent?.getStringExtra(EXTRA_AUDIO) ?: return Service.START_NOT_STICKY
        currentUri = Uri.parse(rawUri)
        currentTitle = intent.getStringExtra(EXTRA_TITLE) ?: "ذِكري"
        remainingPlays = intent.getIntExtra(EXTRA_COUNT, 1).coerceAtLeast(1)
        player.volume = intent.getIntExtra(EXTRA_VOLUME, 80).coerceIn(0, 100) / 100f
        player.setMediaItem(
            MediaItem.Builder()
                .setUri(currentUri!!)
                .setMediaMetadata(
                    androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(intent.getStringExtra(EXTRA_TITLE) ?: "ذِكري")
                        .build()
                )
                .build()
        )
        player.prepare()
        player.play()
        testPlayStartedCount++
        return Service.START_NOT_STICKY
    }

    override fun onDestroy() {
        mediaSession?.release()
        player.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        @Volatile var testPlayStartedCount = 0
            private set
        @Volatile var testPlayCompletedCount = 0
            private set
        @Volatile var testLastPlaybackError: String? = null
            private set

        fun resetTestState() { testPlayStartedCount = 0; testPlayCompletedCount = 0; testLastPlaybackError = null }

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
