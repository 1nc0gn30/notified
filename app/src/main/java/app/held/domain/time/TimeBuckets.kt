package app.held.domain.time

import app.held.domain.model.DateRange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

object TimeBuckets {
    /** Monday = 0 … Sunday = 6, plus the local hour. */
    fun cell(postedAtMillis: Long, zone: ZoneId): Pair<Int, Int> {
        val zdt = Instant.ofEpochMilli(postedAtMillis).atZone(zone)
        val mondayIndex = (zdt.dayOfWeek.value + 6) % 7
        return mondayIndex to zdt.hour
    }

    fun isQuietHour(postedAtMillis: Long, zone: ZoneId): Boolean {
        val hour = Instant.ofEpochMilli(postedAtMillis).atZone(zone).hour
        return hour >= 22 || hour < 7
    }

    fun bounds(range: DateRange, now: Long, zone: ZoneId): Pair<Long, Long> {
        val start = when (range) {
            DateRange.TODAY -> LocalDate.ofInstant(Instant.ofEpochMilli(now), zone)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
            DateRange.WEEK -> now - 7L * 24 * 60 * 60 * 1000
            DateRange.MONTH -> now - 30L * 24 * 60 * 60 * 1000
            DateRange.ALL -> 0L
        }
        return start to Long.MAX_VALUE
    }

    fun tomorrowMorning(now: Long, zone: ZoneId): Long {
        val zdt: ZonedDateTime = Instant.ofEpochMilli(now).atZone(zone)
            .plusDays(1)
            .withHour(8)
            .withMinute(0)
            .withSecond(0)
            .withNano(0)
        return zdt.toInstant().toEpochMilli()
    }
}
