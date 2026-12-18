package com.medhat.dhikri

import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.Instant

/** Pure wall-clock calculations for daily and interval reminder alarms. */
internal object ReminderTimeCalculator {
    fun anchorForToday(nowMillis: Long, startTime: String, zone: ZoneId): Long {
        val time = parse(startTime)
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        return now.toLocalDate().atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    fun nextDaily(nowMillis: Long, startTime: String, zone: ZoneId): Long {
        val time = parse(startTime)
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        var candidate = now.toLocalDate().atTime(time).atZone(zone)
        if (candidate.toInstant().toEpochMilli() <= nowMillis) {
            candidate = candidate.toLocalDate().plusDays(1).atTime(time).atZone(zone)
        }
        return candidate.toInstant().toEpochMilli()
    }

    /** True while local clock time is inside the configured daily active window. */
    fun isWithinActiveWindow(nowMinute: Int, morningMinute: Int, sleepMinute: Int): Boolean {
        require(nowMinute in 0..1439 && morningMinute in 0..1439 && sleepMinute in 0..1439)
        if (morningMinute == sleepMinute) return true
        return if (morningMinute < sleepMinute) {
            nowMinute >= morningMinute && nowMinute < sleepMinute
        } else {
            nowMinute >= morningMinute || nowMinute < sleepMinute
        }
    }

    /** Returns the first interval tick strictly after now, preserving the saved original anchor. */
    fun nextInterval(nowMillis: Long, anchorMillis: Long, intervalMinutes: Int): Long {
        require(intervalMinutes >= 1) { "intervalMinutes must be positive" }
        val intervalMillis = intervalMinutes.toLong() * 60_000L
        if (nowMillis < anchorMillis) return anchorMillis
        val elapsedMillis = nowMillis - anchorMillis
        val nextIndex = elapsedMillis / intervalMillis + 1L
        return anchorMillis + nextIndex * intervalMillis
    }

    private fun parse(value: String): LocalTime {
        val parts = value.trim().split(":")
        require(parts.size == 2) { "startTime must be HH:mm" }
        return LocalTime.of(parts[0].toInt(), parts[1].toInt())
    }
}
