package com.factory.ledger

import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

private fun tz(): TimeZone = TimeZone.currentSystemDefault()

private fun two(n: Int): String = if (n < 10) "0$n" else "$n"

fun todayStr(): String = Clock.System.now().toLocalDateTime(tz()).date.toString()

fun nowStamp(): String {
    val dt: LocalDateTime = Clock.System.now().toLocalDateTime(tz())
    return "${dt.date}T${two(dt.hour)}:${two(dt.minute)}:${two(dt.second)}"
}

fun dayKeyOf(at: Long): String =
    Instant.fromEpochMilliseconds(at).toLocalDateTime(tz()).date.toString()

fun timeOfDay(at: Long): String {
    val dt = Instant.fromEpochMilliseconds(at).toLocalDateTime(tz())
    return "${two(dt.hour)}:${two(dt.minute)}"
}

fun friendlyDay(key: String): String {
    val tz = tz()
    val today = Clock.System.now().toLocalDateTime(tz).date
    val yesterday = today.minus(1, DateTimeUnit.DAY)
    val date = runCatching { LocalDate.parse(key) }.getOrNull()
    val md = if (date != null) "${two(date.monthNumber)}月${two(date.dayOfMonth)}日" else key
    return when {
        date == today -> "今天 · $md"
        date == yesterday -> "昨天 · $md"
        date != null -> "${date.year}年$md"
        else -> key
    }
}

/** 本周一（周一为一周开始） */
fun weekStartStr(): String {
    val today = Clock.System.now().toLocalDateTime(tz()).date
    val diff = when (today.dayOfWeek) {
        DayOfWeek.MONDAY -> 0
        DayOfWeek.TUESDAY -> 1
        DayOfWeek.WEDNESDAY -> 2
        DayOfWeek.THURSDAY -> 3
        DayOfWeek.FRIDAY -> 4
        DayOfWeek.SATURDAY -> 5
        else -> 6
    }
    return today.minus(diff, DateTimeUnit.DAY).toString()
}

fun monthStartStr(): String {
    val today = Clock.System.now().toLocalDateTime(tz()).date
    return LocalDate(today.year, today.monthNumber, 1).toString()
}

fun quarterStartStr(): String {
    val today = Clock.System.now().toLocalDateTime(tz()).date
    val m = ((today.monthNumber - 1) / 3) * 3 + 1
    return LocalDate(today.year, m, 1).toString()
}

fun fmtClock(totalSeconds: Int): String = "${two(totalSeconds / 60)}:${two(totalSeconds % 60)}"
