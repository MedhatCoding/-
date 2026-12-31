package com.medhat.dhikri

internal fun tasbihProgress(count: Int, target: Int): Float {
    if (target <= 0 || count <= 0) return 0f
    val remainder = count % target
    return if (remainder == 0) 1f else remainder.toFloat() / target.toFloat()
}

internal fun isTasbihTargetReached(count: Int, target: Int): Boolean =
    count > 0 && target > 0 && count % target == 0

internal data class ReminderAudioWindow(
    val reminderId: Int,
    val title: String,
    val startMinute: Int,
    val endMinute: Int
)

internal data class ReminderAudioOverlap(
    val first: ReminderAudioWindow,
    val second: ReminderAudioWindow,
    val startMinute: Int,
    val endMinute: Int
)

internal fun findReminderAudioOverlaps(
    windows: List<ReminderAudioWindow>
): List<ReminderAudioOverlap> {
    val sorted = windows.filter { it.endMinute > it.startMinute }
        .sortedBy { it.startMinute }
    val result = mutableListOf<ReminderAudioOverlap>()
    for (i in sorted.indices) {
        val first = sorted[i]
        for (j in i + 1 until sorted.size) {
            val second = sorted[j]
            if (second.startMinute >= first.endMinute) break
            val start = maxOf(first.startMinute, second.startMinute)
            val end = minOf(first.endMinute, second.endMinute)
            if (end > start && first.reminderId != second.reminderId) {
                result += ReminderAudioOverlap(first, second, start, end)
            }
        }
    }
    return result
}
