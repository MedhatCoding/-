package com.medhat.dhikri

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.Instant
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

        val foregroundDeadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < foregroundDeadline &&
            Media3PlaybackService.testForegroundStartCount < 1
        ) {
            Thread.sleep(100)
        }
        assertTrue(
            "Playback service did not enter foreground immediately",
            Media3PlaybackService.testForegroundStartCount >= 1
        )
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val notificationDeadline = System.currentTimeMillis() + 5_000
        var playbackNotification = notificationManager.activeNotifications.firstOrNull { it.id == 41 }
        while (playbackNotification == null && System.currentTimeMillis() < notificationDeadline) {
            Thread.sleep(100)
            playbackNotification = notificationManager.activeNotifications.firstOrNull { it.id == 41 }
        }
        assertTrue("Playback notification was not posted after foreground promotion", playbackNotification != null)
        assertTrue(
            "Expected pause, resume, and stop notification actions",
            playbackNotification!!.notification.actions?.size == 3
        )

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
    }

    @Test
    fun notificationPauseResumeAndStopActionsControlActualPlayback() {
        Media3PlaybackService.resetTestState()
        Media3PlaybackService.start(
            context,
            Uri.fromFile(audioFile).toString(),
            "اختبار أزرار الإشعار",
            1,
            80
        )

        fun waitFor(timeoutMs: Long, condition: () -> Boolean): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline && !condition()) Thread.sleep(100)
            return condition()
        }

        assertTrue("Playback did not start", waitFor(5_000) { Media3PlaybackService.testIsPlaying })
        val manager = context.getSystemService(NotificationManager::class.java)
        var notification = manager.activeNotifications.firstOrNull { it.id == 41 }?.notification
        assertTrue("Playback notification missing", notification != null)
        val actions = notification!!.actions
        assertTrue("Expected three notification actions", actions != null && actions.size == 3)
        assertTrue("Media session must publish Android playback controls", Media3PlaybackService.testMediaButtonPreferenceCount >= 2)

        // Send the actual PendingIntent attached to each notification action.
        actions!![0].actionIntent.send()
        assertTrue("Pause action did not pause ExoPlayer", waitFor(5_000) { !Media3PlaybackService.testIsPlaying })

        actions[1].actionIntent.send()
        assertTrue("Resume action did not resume ExoPlayer", waitFor(5_000) { Media3PlaybackService.testIsPlaying })

        // Refresh after resume and use the current stop PendingIntent.
        notification = manager.activeNotifications.firstOrNull { it.id == 41 }?.notification
        assertTrue("Notification disappeared before stop action", notification != null)
        val stopAction = notification!!.actions?.firstOrNull { it.title?.toString() == "إيقاف" }
        assertTrue("Stop action missing from notification", stopAction != null)
        stopAction!!.actionIntent.send()

        assertTrue(
            "Stop action did not remove the playback notification",
            waitFor(5_000) { manager.activeNotifications.none { it.id == 41 } }
        )
        assertTrue("Player still reports active playback after stop", !Media3PlaybackService.testIsPlaying)
    }



    @Test
    fun appOperatingWindowCorrectlyStartsStopsAndSupportsOvernightHours() {
        val zone = ZoneId.of("UTC")
        fun millis(value: String) = LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()
        assertTrue(ReminderTimeCalculator.isWithinDailyWindow(millis("2026-12-10T07:00:00"), "07:00", "23:00", zone))
        assertTrue(ReminderTimeCalculator.isWithinDailyWindow(millis("2026-12-10T22:59:59"), "07:00", "23:00", zone))
        assertTrue(!ReminderTimeCalculator.isWithinDailyWindow(millis("2026-12-10T23:00:00"), "07:00", "23:00", zone))
        assertTrue(!ReminderTimeCalculator.isWithinDailyWindow(millis("2026-12-10T06:59:59"), "07:00", "23:00", zone))
        assertTrue(ReminderTimeCalculator.isWithinDailyWindow(millis("2026-12-10T23:30:00"), "22:00", "06:00", zone))
        assertTrue(ReminderTimeCalculator.isWithinDailyWindow(millis("2026-12-11T05:59:59"), "22:00", "06:00", zone))
        assertTrue(!ReminderTimeCalculator.isWithinDailyWindow(millis("2026-12-11T06:00:00"), "22:00", "06:00", zone))
    }
    @Test
    fun intervalWindowHonorsStopTimeAndOvernightWindows() {
        val zone = ZoneId.of("UTC")
        fun millis(value: String) = LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()
        fun local(value: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(value), zone).toString()
        assertTrue(local(ReminderTimeCalculator.nextIntervalInWindow(millis("2026-12-10T09:29:00"), "08:00", "10:00", 30, zone)) == "2026-12-10T09:30")
        assertTrue(local(ReminderTimeCalculator.nextIntervalInWindow(millis("2026-12-10T09:45:00"), "08:00", "10:00", 30, zone)) == "2026-12-11T08:00")
        assertTrue(local(ReminderTimeCalculator.nextIntervalInWindow(millis("2026-12-10T10:00:01"), "08:00", "10:00", 30, zone)) == "2026-12-11T08:00")
        assertTrue(local(ReminderTimeCalculator.nextIntervalInWindow(millis("2026-12-11T05:00:00"), "22:00", "06:00", 120, zone)) == "2026-12-11T22:00")
        assertTrue(local(ReminderTimeCalculator.nextIntervalInWindow(millis("2026-12-11T06:00:01"), "22:00", "06:00", 120, zone)) == "2026-12-11T22:00")
        val times = ReminderTimeCalculator.occurrencesOnDay(LocalDateTime.parse("2026-12-11T12:00:00").toLocalDate(), "22:00", "06:00", 120, zone).map { it.toString() }
        assertTrue(times == listOf("00:00", "02:00", "04:00", "22:00"))
    }

    @Test
    fun selectedRecordingCompletesAllSeventyConsecutivePlays() {
        val shortFile = File(context.cacheDir, "ci-seventy-repeat.wav")
        writeToneWav(shortFile, durationSeconds = 1)
        Media3PlaybackService.resetTestState()
        Media3PlaybackService.start(context, Uri.fromFile(shortFile).toString(), "اختبار 70 تكرارًا", 70, 80)
        val deadline = System.currentTimeMillis() + 100_000
        while (System.currentTimeMillis() < deadline && Media3PlaybackService.testPlayCompletedCount < 70 && Media3PlaybackService.testLastPlaybackError == null) Thread.sleep(200)
        // ExoPlayer reports STATE_ENDED and updates the play counters on its playback
        // thread. Allow the final state transition to settle before asserting exact
        // counts; otherwise the test can observe completed=70 while the final
        // completion callback is still dispatching its service cleanup.
        Thread.sleep(1_500)
        assertTrue("Expected all 70 plays. started=${Media3PlaybackService.testPlayStartedCount}, completed=${Media3PlaybackService.testPlayCompletedCount}, error=${Media3PlaybackService.testLastPlaybackError}",
            Media3PlaybackService.testPlayStartedCount == 70 && Media3PlaybackService.testPlayCompletedCount == 70 && Media3PlaybackService.testLastPlaybackError == null)
        shortFile.delete()
    }
    @Test
    fun intervalScheduleUsesSavedAnchorAcrossMidnightAndSleepWake() {
        val zone = ZoneId.of("UTC")
        fun millis(value: String) = LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()
        fun local(value: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(value), zone).toString()
        val anchor = ReminderTimeCalculator.anchorForToday(millis("2026-12-10T07:00:00"), "08:00", zone)

        assertTrue(local(ReminderTimeCalculator.nextInterval(millis("2026-12-10T07:00:00"), anchor, 30)) == "2026-12-10T08:00")
        assertTrue(local(ReminderTimeCalculator.nextInterval(millis("2026-12-10T08:10:00"), anchor, 30)) == "2026-12-10T08:30")
        assertTrue(local(ReminderTimeCalculator.nextInterval(millis("2026-12-10T08:30:00"), anchor, 30)) == "2026-12-10T09:00")

        val lateAnchor = millis("2026-12-10T23:00:00")
        assertTrue(local(ReminderTimeCalculator.nextInterval(millis("2026-12-10T23:50:00"), lateAnchor, 30)) == "2026-12-11T00:00")
        assertTrue(local(ReminderTimeCalculator.nextInterval(millis("2026-12-11T00:10:00"), lateAnchor, 30)) == "2026-12-11T00:30")
        // Reopening or waking after a sleep window retains the original interval grid.
        assertTrue(local(ReminderTimeCalculator.nextInterval(millis("2026-12-11T07:10:00"), anchor, 30)) == "2026-12-11T07:30")
    }

    @Test
    fun weeklyAndMonthlySchedulesChooseNextMatchingCalendarDate() {
        val zone = ZoneId.of("UTC")
        fun millis(value: String) = LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()
        fun local(value: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(value), zone).toString()

        // Thursday 2026-12-24: next Friday is tomorrow; after Friday's time, advance one week.
        assertTrue(local(ReminderTimeCalculator.nextWeekly(millis("2026-12-24T10:00:00"), "08:00", 5, zone)) == "2026-12-25T08:00")
        assertTrue(local(ReminderTimeCalculator.nextWeekly(millis("2026-12-25T09:00:00"), "08:00", 5, zone)) == "2027-01-01T08:00")

        // The 31st clamps to the last day of shorter months.
        assertTrue(local(ReminderTimeCalculator.nextMonthly(millis("2026-02-01T10:00:00"), "08:00", 31, zone)) == "2026-02-28T08:00")
        assertTrue(local(ReminderTimeCalculator.nextMonthly(millis("2026-02-28T09:00:00"), "08:00", 31, zone)) == "2026-03-31T08:00")
    }

    @Test
    fun dailyScheduleUsesLocalClockAndMovesToTomorrowAfterMissedTime() {
        val zone = ZoneId.of("UTC")
        fun millis(value: String) = LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()
        fun local(value: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(value), zone).toString()

        assertTrue(local(ReminderTimeCalculator.nextDaily(millis("2026-12-10T06:59:00"), "07:00", zone)) == "2026-12-10T07:00")
        assertTrue(local(ReminderTimeCalculator.nextDaily(millis("2026-12-10T07:00:00"), "07:00", zone)) == "2026-12-11T07:00")
    }

    @Test
    fun media3KeepsTwentyOneMinuteRecordingLoadedAndPlaying() {
        val longFile = File(context.cacheDir, "ci-long-reminder.wav")
        writeSilentWav(longFile, durationSeconds = 21 * 60)
        Media3PlaybackService.resetTestState()
        Media3PlaybackService.start(context, Uri.fromFile(longFile).toString(), "اختبار تسجيل طويل", 1, 80)

        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline &&
            (Media3PlaybackService.testCurrentDurationMs <= 20 * 60 * 1000L ||
                !Media3PlaybackService.testIsPlaying) &&
            Media3PlaybackService.testLastPlaybackError == null
        ) {
            Thread.sleep(200)
        }

        assertTrue(
            "A recording longer than 20 minutes must load and remain in playback. " +
                "durationMs=${Media3PlaybackService.testCurrentDurationMs}, " +
                "playing=${Media3PlaybackService.testIsPlaying}, error=${Media3PlaybackService.testLastPlaybackError}",
            Media3PlaybackService.testCurrentDurationMs > 20 * 60 * 1000L &&
                Media3PlaybackService.testIsPlaying &&
                Media3PlaybackService.testLastPlaybackError == null
        )
        context.stopService(Intent(context, Media3PlaybackService::class.java))
        longFile.delete()
    }

    @Test
    fun aSecondReminderQueuesInsteadOfInterruptingLongMorningAdhkar() {
        val longFile = File(context.cacheDir, "ci-long-morning-adhkar.wav")
        val shortFile = File(context.cacheDir, "ci-next-reminder.wav")
        writeSilentWav(longFile, durationSeconds = 21 * 60)
        writeToneWav(shortFile, durationSeconds = 5)
        Media3PlaybackService.resetTestState()

        Media3PlaybackService.start(context, Uri.fromFile(longFile).toString(), "أذكار الصباح الطويلة", 1, 80)
        Media3PlaybackService.start(context, Uri.fromFile(shortFile).toString(), "التذكير التالي", 1, 80)
        // Repeated alarm delivery while the same request is pending must not duplicate it.
        Media3PlaybackService.start(context, Uri.fromFile(shortFile).toString(), "التذكير التالي", 1, 80)

        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline &&
            (Media3PlaybackService.testCurrentDurationMs <= 20 * 60 * 1000L ||
                !Media3PlaybackService.testIsPlaying ||
                Media3PlaybackService.testQueuedRequestCount != 1) &&
            Media3PlaybackService.testLastPlaybackError == null
        ) {
            Thread.sleep(200)
        }

        assertTrue(
            "The second reminder must wait while the >20-minute recording continues. " +
                "durationMs=${Media3PlaybackService.testCurrentDurationMs}, " +
                "playing=${Media3PlaybackService.testIsPlaying}, " +
                "queued=${Media3PlaybackService.testQueuedRequestCount}, " +
                "title=${Media3PlaybackService.testCurrentTitle}, " +
                "error=${Media3PlaybackService.testLastPlaybackError}",
            Media3PlaybackService.testCurrentDurationMs > 20 * 60 * 1000L &&
                Media3PlaybackService.testIsPlaying &&
                Media3PlaybackService.testQueuedRequestCount == 1 &&
                Media3PlaybackService.testCurrentTitle == "أذكار الصباح الطويلة" &&
                Media3PlaybackService.testLastPlaybackError == null
        )

        context.stopService(Intent(context, Media3PlaybackService::class.java))
        longFile.delete()
        shortFile.delete()
    }

    @Test
    fun tasbihProgressMarksTheExactTargetAsComplete() {
        assertEquals(0f, tasbihProgress(0, 33), 0.0001f)
        assertEquals(1f, tasbihProgress(33, 33), 0.0001f)
        assertEquals(1f, tasbihProgress(66, 33), 0.0001f)
        assertEquals(1f / 33f, tasbihProgress(34, 33), 0.0001f)
        assertTrue(isTasbihTargetReached(33, 33))
        assertTrue(isTasbihTargetReached(66, 33))
        assertTrue(!isTasbihTargetReached(34, 33))
        assertTrue(!isTasbihTargetReached(0, 33))
    }

    @Test
    fun timelineDetectsRealAudioDurationOverlapEvenWhenStartTimesDiffer() {
        val first = ReminderAudioWindow(1, "أذكار الصباح", 8 * 60, 8 * 60 + 45)
        val second = ReminderAudioWindow(2, "الاستغفار", 8 * 60 + 20, 8 * 60 + 30)
        val overlaps = findReminderAudioOverlaps(listOf(first, second))
        assertEquals(1, overlaps.size)
        assertEquals(8 * 60 + 20, overlaps.single().startMinute)
        assertEquals(8 * 60 + 30, overlaps.single().endMinute)
    }

    @Test
    fun timelineDoesNotTreatTouchingAudioWindowsAsOverlap() {
        val first = ReminderAudioWindow(1, "الأول", 480, 510)
        val second = ReminderAudioWindow(2, "الثاني", 510, 540)
        assertTrue(findReminderAudioOverlaps(listOf(first, second)).isEmpty())
    }

    private fun writeSilentWav(file: File, durationSeconds: Int) {
        val sampleRate = 8_000
        val dataSize = sampleRate * durationSeconds * 2
        FileOutputStream(file).use { output ->
            fun writeAscii(value: String) = output.write(value.toByteArray(Charsets.US_ASCII))
            fun writeIntLE(value: Int) {
                output.write(value and 0xff); output.write((value shr 8) and 0xff)
                output.write((value shr 16) and 0xff); output.write((value shr 24) and 0xff)
            }
            fun writeShortLE(value: Int) {
                output.write(value and 0xff); output.write((value shr 8) and 0xff)
            }
            writeAscii("RIFF"); writeIntLE(36 + dataSize); writeAscii("WAVE")
            writeAscii("fmt "); writeIntLE(16); writeShortLE(1); writeShortLE(1)
            writeIntLE(sampleRate); writeIntLE(sampleRate * 2); writeShortLE(2); writeShortLE(16)
            writeAscii("data"); writeIntLE(dataSize)
            val silence = ByteArray(64 * 1024)
            var remaining = dataSize
            while (remaining > 0) {
                val chunk = minOf(remaining, silence.size)
                output.write(silence, 0, chunk)
                remaining -= chunk
            }
        }
    }

    private fun writeToneWav(file: File, durationSeconds: Int) {
        val sampleRate = 44_100
        val channels = 1
        val bitsPerSample = 16
        val sampleCount = sampleRate * durationSeconds
        val dataSize = sampleCount * channels * bitsPerSample / 8
        FileOutputStream(file).use { output ->
            fun writeAscii(value: String) = output.write(value.toByteArray(Charsets.US_ASCII))
            fun writeIntLE(value: Int) {
                output.write(value and 0xff)
                output.write((value shr 8) and 0xff)
                output.write((value shr 16) and 0xff)
                output.write((value shr 24) and 0xff)
            }
            fun writeShortLE(value: Int) {
                output.write(value and 0xff)
                output.write((value shr 8) and 0xff)
            }
            writeAscii("RIFF")
            writeIntLE(36 + dataSize)
            writeAscii("WAVE")
            writeAscii("fmt ")
            writeIntLE(16)
            writeShortLE(1)
            writeShortLE(channels)
            writeIntLE(sampleRate)
            writeIntLE(sampleRate * channels * bitsPerSample / 8)
            writeShortLE(channels * bitsPerSample / 8)
            writeShortLE(bitsPerSample)
            writeAscii("data")
            writeIntLE(dataSize)
            for (i in 0 until sampleCount) {
                val envelope = minOf(1.0, i / 300.0, (sampleCount - i) / 300.0)
                val sample = (sin(2.0 * PI * 440.0 * i / sampleRate) * 8_000.0 * envelope).toInt()
                writeShortLE(sample)
            }
        }
    }

    companion object {
        private const val TEST_REMINDER_ID = 987654
    }
}
