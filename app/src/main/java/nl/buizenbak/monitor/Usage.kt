package nl.buizenbak.monitor

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeParseException

/*
 * The usage per day, added up from the log. The same rules as data/usage.html of the firmware: change both together.
 */

/** What the logs say. */
class LoggedUsage(
    val days: Map<LocalDate, Long>,                 // seconds
    val undated: List<Pair<LocalDate?, Long>>,      // sessions that can't be placed: the last known day before it, seconds
    val first: LocalDate?,                          // the first day in the logs
)

data class DayUsage(val date: LocalDate, val seconds: Long)

/** The days in the graph, oldest first. */
data class UsagePeriod(val days: List<DayUsage>, val undated: Long, val logStart: LocalDate?) {
    val total = days.sumOf { it.seconds }
    val used = days.count { it.seconds > 0 }
}

/** Null when the board didn't know the time. */
private fun moment(day: String, time: String, zone: ZoneId): ZonedDateTime? = try {
    LocalDateTime.parse("${day}T$time").atZone(zone)
} catch (_: DateTimeParseException) {
    null
}

private fun parseDuration(text: String): Long {
    val parts = text.split(":").map { it.toLongOrNull() ?: return 0 }
    return if (parts.size == 3) 3600 * parts[0] + 60 * parts[1] + parts[2] else 0
}

/** A session that goes on after midnight counts for both days. */
private fun MutableMap<LocalDate, Long>.addSession(end: ZonedDateTime, seconds: Long) {
    var from = end.minusSeconds(seconds)
    while (from.isBefore(end)) {
        val midnight = from.toLocalDate().plusDays(1).atStartOfDay(end.zone)
        val until = if (midnight.isBefore(end)) midnight else end
        merge(from.toLocalDate(), Duration.between(from, until).seconds, Long::plus)
        from = until
    }
}

fun readUsage(text: String, zone: ZoneId): LoggedUsage {
    val days = mutableMapOf<LocalDate, Long>()
    val undated = mutableListOf<Pair<LocalDate?, Long>>()
    var first: LocalDate? = null
    var last: LocalDate? = null
    var on: ZonedDateTime? = null
    for (line in text.lineSequence()) {
        val f = line.trim().split(",")              // date,time,ON  or  date,time,OFF,duration[,estimated]
        if (f.size < 3) continue
        val moment = moment(f[0], f[1], zone)
        if (moment != null) {
            last = moment.toLocalDate()
            if (first == null) first = last
        }
        when (f[2]) {
            "ON" -> on = moment
            "OFF" -> {
                val seconds = parseDuration(f.getOrElse(3) { "" })
                val end = moment ?: on?.plusSeconds(seconds)
                if (end != null) days.addSession(end, seconds)
                else if (seconds > 0) undated += last to seconds
                on = null
            }
        }
    }
    return LoggedUsage(days, undated, first)
}

/** The last [count] days including today, with the current session, which is not in the log yet. */
fun usagePeriod(logged: LoggedUsage, status: Status, count: Int, phoneTime: ZonedDateTime): UsagePeriod {
    val parts = status.dateTime.split(Regex(" +"))  // the clock of the board; without it the one of the phone
    val now = moment(parts[0], parts.getOrElse(1) { "" }, phoneTime.zone) ?: phoneTime
    val days = logged.days.toMutableMap()
    if (status.on) days.addSession(now, status.seconds)
    val today = now.toLocalDate()
    val firstDay = today.minusDays(count - 1L)
    return UsagePeriod(
        days = List(count) { i -> firstDay.plusDays(i.toLong()).let { DayUsage(it, days[it] ?: 0) } },
        undated = logged.undated.filter { (day, _) -> (day ?: logged.first ?: today) >= firstDay }.sumOf { it.second },
        logStart = logged.first?.takeIf { it > firstDay },
    )
}

fun formatHours(seconds: Long): String {
    val minutes = (seconds + 30) / 60
    if (minutes == 0L) return if (seconds > 0) "less than 1 min" else "not used"
    return listOfNotNull(
        (minutes / 60).takeIf { it > 0 }?.let { "$it h" },
        (minutes % 60).takeIf { it > 0 }?.let { "$it min" },
    ).joinToString(" ")
}

/** Seconds between the lines of the graph: at most 6 of them above 0, on whole numbers. */
fun scaleUnit(most: Long): Long =
    listOf(300L, 600, 900, 1800, 3600, 7200, 10800, 14400).firstOrNull { 6 * it >= most } ?: (6 * 3600L)
