package com.medhat.dhikri

import java.time.LocalDate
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

    fun nextWeekly(nowMillis: Long, startTime: String, dayOfWeek: Int, zone: ZoneId): Long {
        require(dayOfWeek in 1..7)
        val time=parse(startTime)
        val now=ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis),zone)
        var date=now.toLocalDate().with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.of(dayOfWeek)))
        var candidate=date.atTime(time).atZone(zone)
        if(candidate.toInstant().toEpochMilli()<=nowMillis) {
            date=date.plusWeeks(1)
            candidate=date.atTime(time).atZone(zone)
        }
        return candidate.toInstant().toEpochMilli()
    }

    fun nextMonthly(nowMillis: Long, startTime: String, dayOfMonth: Int, zone: ZoneId): Long {
        require(dayOfMonth in 1..31)
        val time=parse(startTime)
        val now=ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis),zone)
        var date=now.toLocalDate().withDayOfMonth(minOf(dayOfMonth,now.toLocalDate().lengthOfMonth()))
        var candidate=date.atTime(time).atZone(zone)
        if(candidate.toInstant().toEpochMilli()<=nowMillis) {
            val nextMonth=now.toLocalDate().plusMonths(1)
            date=nextMonth.withDayOfMonth(minOf(dayOfMonth,nextMonth.lengthOfMonth()))
            candidate=date.atTime(time).atZone(zone)
        }
        return candidate.toInstant().toEpochMilli()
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

    /** Whether the app is currently inside its configured daily operating window. */
    fun isWithinDailyWindow(nowMillis: Long, startTime: String, endTime: String, zone: ZoneId): Boolean {
        val start = parse(startTime)
        val end = parse(endTime)
        if (start == end) return true
        val current = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone).toLocalTime()
        return if (end.isAfter(start)) {
            !current.isBefore(start) && current.isBefore(end)
        } else {
            !current.isBefore(start) || current.isBefore(end)
        }
    }

    /**
     * Returns the next interval occurrence inside a daily active window.
     * The window may cross midnight (for example 22:00 -> 06:00).
     * The end is exclusive (the stop time itself never fires); equal start/end means a full 24-hour window.
     */
    fun nextIntervalInWindow(
        nowMillis: Long,
        startTime: String,
        endTime: String,
        intervalMinutes: Int,
        zone: ZoneId
    ): Long {
        require(intervalMinutes >= 1) { "intervalMinutes must be positive" }
        val start = parse(startTime)
        val end = parse(endTime)
        val now = Instant.ofEpochMilli(nowMillis)
        val today = ZonedDateTime.ofInstant(now, zone).toLocalDate()
        val candidates = mutableListOf<Long>()

        // Yesterday is included so an overnight window's after-midnight ticks
        // remain part of the previous day's schedule.
        for (offset in -1L..2L) {
            val date = today.plusDays(offset)
            val windowStart = date.atTime(start)
            val endDate = if (end.isAfter(start)) date else date.plusDays(1)
            val windowEnd = endDate.atTime(end)
            var occurrence = windowStart
            while (occurrence.isBefore(windowEnd)) {
                val instant = occurrence.atZone(zone).toInstant()
                val millis = instant.toEpochMilli()
                if (millis > nowMillis) candidates += millis
                occurrence = occurrence.plusMinutes(intervalMinutes.toLong())
            }
        }
        return candidates.minOrNull()
            ?: today.plusDays(3).atTime(start).atZone(zone).toInstant().toEpochMilli()
    }

    /** All occurrences from any active window that fall on the requested local date. */
    fun occurrencesOnDay(
        date: LocalDate,
        startTime: String,
        endTime: String,
        intervalMinutes: Int,
        zone: ZoneId
    ): List<LocalTime> {
        require(intervalMinutes >= 1) { "intervalMinutes must be positive" }
        val start = parse(startTime)
        val end = parse(endTime)
        val result = mutableListOf<LocalTime>()
        for (offset in -1L..0L) {
            val windowDate = date.plusDays(offset)
            val windowStart = windowDate.atTime(start)
            val endDate = if (end.isAfter(start)) windowDate else windowDate.plusDays(1)
            val windowEnd = endDate.atTime(end)
            var occurrence = windowStart
            while (occurrence.isBefore(windowEnd)) {
                if (occurrence.toLocalDate() == date) result += occurrence.toLocalTime()
                occurrence = occurrence.plusMinutes(intervalMinutes.toLong())
            }
        }
        return result.sorted()
    }

    /** Legacy calculation retained for compatibility with existing tests/callers. */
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
        require(parts.size == 2) { "time must be HH:mm" }
        return LocalTime.of(parts[0].toInt(), parts[1].toInt())
    }
}
