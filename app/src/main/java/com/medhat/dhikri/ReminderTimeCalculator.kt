package com.medhat.dhikri

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Computes the next wall-clock occurrence for reminder alarms.
 * Interval reminders are anchored to the configured local start time and
 * remain on that minute grid across midnight. Daily reminders stay on local time.
 */
internal object ReminderTimeCalculator {
    fun nextDaily(nowMillis: Long, startTime: String, zone: ZoneId): Long {
        val time = parse(startTime)
        val now = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), zone)
        var candidate = now.toLocalDate().atTime(time).atZone(zone)
        if (candidate.toInstant().toEpochMilli() <= nowMillis) {
            candidate = candidate.toLocalDate().plusDays(1).atTime(time).atZone(zone)
        }
        return candidate.toInstant().toEpochMilli()
    }

    fun nextInterval(
        nowMillis: Long,
        startTime: String,
        intervalMinutes: Int,
        zone: ZoneId
    ): Long {
        require(intervalMinutes >= 1) { "intervalMinutes must be positive" }
        val time = parse(startTime)
        val now = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), zone)
        val todayAnchor = now.toLocalDate().atTime(time).atZone(zone)
        // Before today's configured start, the active grid began yesterday.
        val anchorDate = if (nowMillis < todayAnchor.toInstant().toEpochMilli()) {
            now.toLocalDate().minusDays(1)
        } else {
            now.toLocalDate()
        }
        val anchor = anchorDate.atTime(time).atZone(zone).toInstant()
        val nowInstant = java.time.Instant.ofEpochMilli(nowMillis)
        if (nowInstant.isBefore(anchor)) return anchor.toEpochMilli()

        val elapsedMillis = Duration.between(anchor, nowInstant).toMillis()
        val intervalMillis = intervalMinutes.toLong() * 60_000L
        val nextIndex = elapsedMillis / intervalMillis + 1L
        return anchor.plusMillis(nextIndex * intervalMillis).toEpochMilli()
    }

    private fun parse(value: String): LocalTime {
        val parts = value.trim().split(":")
        require(parts.size == 2) { "startTime must be HH:mm" }
        return LocalTime.of(parts[0].toInt(), parts[1].toInt())
    }
}
