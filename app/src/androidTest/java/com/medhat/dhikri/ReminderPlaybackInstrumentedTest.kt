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
        context.stopService(Intent(context, AudioService::class.java))
        context.getSharedPreferences("dhikri_settings", Context.MODE_PRIVATE)
            .edit().remove("reminders").commit()
        audioFile.delete()
    }

    @Test
    fun scheduledReceiverPlaysTheSelectedRecordingTwiceAndCompletes() {
        AudioService.resetPlaybackTestState()
        val alarmIntent = Intent(context, ReminderReceiver::class.java)
            .setAction("reminder")
            .putExtra("reminderId", TEST_REMINDER_ID)

        // Exercise the same BroadcastReceiver entry point used by AlarmManager.
        ReminderReceiver().onReceive(context, alarmIntent)

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val deadline = System.currentTimeMillis() + 10_000
        var progressText: String? = null
        while (System.currentTimeMillis() < deadline && progressText == null) {
            progressText = manager.activeNotifications
                .firstOrNull { it.id == 41 }
                ?.notification
                ?.extras
                ?.getCharSequence(android.app.Notification.EXTRA_TEXT)
                ?.toString()
            if (progressText == null || progressText == "جاري التشغيل") Thread.sleep(200)
            if (progressText == "جاري التشغيل") progressText = null
        }

        assertTrue(
            "The alarm receiver did not reach successful MediaPlayer start. " +
                "Expected progress notification 'متبقي: 2', got: $progressText; " +
                "playback error: ${AudioService.testLastPlaybackError}",
            progressText?.contains("متبقي: 2") == true
        )

        val playbackNotification = manager.activeNotifications
            .firstOrNull { it.id == 41 }?.notification
        val actionLabels = playbackNotification?.actions
            ?.mapNotNull { it.title?.toString() } ?: emptyList()
        assertTrue("Pause action missing: $actionLabels", actionLabels.contains("إيقاف مؤقت"))
        assertTrue("Resume action missing: $actionLabels", actionLabels.contains("استئناف"))
        assertTrue("Stop action missing: $actionLabels", actionLabels.contains("إيقاف"))

        // Wait for both full MediaPlayer completion callbacks. This verifies
        // decoding/playback lifecycle and repeat-count handling, not speaker audibility.
        val playbackDeadline = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < playbackDeadline &&
            AudioService.testPlayCompletedCount < 2 &&
            AudioService.testLastPlaybackError == null
        ) {
            Thread.sleep(200)
        }

        assertTrue(
            "Expected the selected audio to start twice; started=${AudioService.testPlayStartedCount}, " +
                "completed=${AudioService.testPlayCompletedCount}, error=${AudioService.testLastPlaybackError}",
            AudioService.testPlayStartedCount == 2 &&
                AudioService.testPlayCompletedCount == 2 &&
                AudioService.testLastPlaybackError == null
        )

        var completedText: String? = null
        val notificationDeadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < notificationDeadline && completedText != "اكتمل") {
            completedText = manager.activeNotifications
                .firstOrNull { it.id == 41 }
                ?.notification
                ?.extras
                ?.getCharSequence(android.app.Notification.EXTRA_TEXT)
                ?.toString()
            if (completedText != "اكتمل") Thread.sleep(100)
        }
        assertTrue("Expected completion notification, got: $completedText", completedText == "اكتمل")
    }

    private fun writeToneWav(file: File, durationSeconds: Int) {
        val sampleRate = 44_100
        val sampleCount = sampleRate * durationSeconds
        val dataSize = sampleCount * 2
        FileOutputStream(file).use { stream ->
            fun ascii(value: String) = stream.write(value.toByteArray(Charsets.US_ASCII))
            fun littleInt(value: Int) {
                stream.write(value and 0xff)
                stream.write((value shr 8) and 0xff)
                stream.write((value shr 16) and 0xff)
                stream.write((value shr 24) and 0xff)
            }
            fun littleShort(value: Int) {
                stream.write(value and 0xff)
                stream.write((value shr 8) and 0xff)
            }
            ascii("RIFF"); littleInt(36 + dataSize); ascii("WAVE")
            ascii("fmt "); littleInt(16); littleShort(1); littleShort(1)
            littleInt(sampleRate); littleInt(sampleRate * 2); littleShort(2); littleShort(16)
            ascii("data"); littleInt(dataSize)
            repeat(sampleCount) { index ->
                val sample = (sin(2.0 * PI * 440.0 * index / sampleRate) * 8_000).toInt()
                littleShort(sample)
            }
        }
    }

    companion object {
        private const val TEST_REMINDER_ID = 731_904
    }
}
