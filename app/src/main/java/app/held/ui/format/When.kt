package app.held.ui.format

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
private val monthDay: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")
private val weekday: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE · MMM d")

fun formatClock(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(millis).atZone(zone).format(clock)

fun formatDay(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    return dayLabel(date, zone)
}

fun dayLabel(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
    val today = LocalDate.now(zone)
    return when (date) {
        today -> "Today · ${date.format(monthDay)}"
        today.minusDays(1) -> "Yesterday · ${date.format(monthDay)}"
        else -> date.format(weekday)
    }
}

fun localDateOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

fun formatStamp(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val zdt = Instant.ofEpochMilli(millis).atZone(zone)
    return zdt.format(DateTimeFormatter.ofPattern("MMM d · h:mm a"))
}
