package com.medhat.dhikri

import android.Manifest
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.net.Uri
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class ReminderPlaybackInstrumentedTest {
    private lateinit var context: Context
    private lateinit var audioFile: File

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        runCatching {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        audioFile = File(context.cacheDir, "ci-reminder-tone.wav")
        writeToneWav(audioFile, durationSeconds = 5)
        val reminder = JSONObject()
            .put("id", TEST_REMINDER_ID)
            .put("text", "اختبار التذكير المجدول")
            .put("audio", Uri.fromFile(audioFile).toString())
            .put("audioName", audioFile.name)
            .put("startTime", "08:00")
            .put("intervalMinutes", 30)
            .put("count", 2)
            .put("enabled", true)
            .put("mode", "interval")
        context.getSharedPreferences("dhikri_settings", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("active", true)
            .putString("reminders", JSONArray().put(reminder).toString())
            .putInt("playback_volume", 80)
            .commit()
    }

    @After
    fun tearDown() {
        context.stopService(Intent(context, Media3PlaybackService::class.java))
        context.getSharedPreferences("dhikri_settings", Context.MODE_PRIVATE)
            .edit().remove("reminders").commit()
        audioFile.delete()
    }

    @Test
    fun scheduledReceiverPlaysTheSelectedRecordingTwiceAndCompletes() {
        Media3PlaybackService.resetTestState()
        val alarmIntent = Intent(context, ReminderReceiver::class.java)
            .setAction("reminder")
            .putExtra("reminderId", TEST_REMINDER_ID)

        // Exercise the same BroadcastReceiver entry point used by AlarmManager.
        ReminderReceiver().onReceive(context, alarmIntent)

        // Wait for Media3 to start and finish the selected recording twice.
        // Wait for both full ExoPlayer completion callbacks. This verifies
        // decoding/playback lifecycle and repeat-count handling, not speaker audibility.
        val playbackDeadline = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < playbackDeadline &&
            Media3PlaybackService.testPlayCompletedCount < 2 &&
            Media3PlaybackService.testLastPlaybackError == null
        ) {
            Thread.sleep(200)
        }

        assertTrue(
            "Expected the selected audio to start twice; started=${Media3PlaybackService.testPlayStartedCount}, " +
                "completed=${Media3PlaybackService.testPlayCompletedCount}, error=${Media3PlaybackService.testLastPlaybackError}",
            Media3PlaybackService.testPlayStartedCount == 2 &&
                Media3PlaybackService.testPlayCompletedCount == 2 &&
                Media3PlaybackService.testLastPlaybackError == null
        )


