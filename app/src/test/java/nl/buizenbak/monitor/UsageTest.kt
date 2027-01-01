package nl.buizenbak.monitor

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val phoneTime = ZonedDateTime.of(2026, 12, 30, 12, 0, 0, 0, zone)
    private fun day(text: String) = LocalDate.parse(text)
    private fun status(dateTime: String, on: Boolean = false, seconds: Long = 0) =
        Status(dateTime, on, seconds, null, null, null, 20)

    @Test fun divideAtMidnight() = assertEquals(
        mapOf(day("2026-12-26") to 3600L, day("2026-12-27") to 86400L, day("2026-12-28") to 1800L),
        readUsage("2026-12-26,23:00:00,ON\r\n2026-12-28,00:30:00,OFF,25:30:00,estimated\r\n", zone).days,
    )

    @Test fun clockChange() = assertEquals(      // the night of October 25th has an hour more
        mapOf(day("2026-10-24") to 3600L, day("2026-10-25") to 5 * 3600L),
        readUsage("2026-10-25,04:00:00,OFF,06:00:00\n", zone).days,
    )

    @Test fun unknownDates() {
        val log = readUsage(
            "unknown,unknown,OFF,00:01:00\n2026-12-20,10:00:00,ON\nunknown,unknown,OFF,01:00:00\n" +
                "unknown,unknown,ON\nunknown,unknown,OFF,00:00:10\ngarbage\n,,\n", zone,
        )
        assertEquals(mapOf(day("2026-12-20") to 3600L), log.days)
        assertEquals(listOf(null to 60L, day("2026-12-20") to 10L), log.undated)
        assertEquals(0L, usagePeriod(log, status("2026-12-30  12:00:00"), 7, phoneTime).undated)
        val month = usagePeriod(log, status("2026-12-30  12:00:00"), 30, phoneTime)
        assertEquals(70L, month.undated)
        assertEquals(day("2026-12-20"), month.logStart)
    }

    @Test fun periodWithCurrentSession() {
        val log = readUsage("2026-12-24,20:00:00,OFF,01:00:00\n2026-12-23,20:00:00,OFF,01:00:00\n", zone)
        val week = usagePeriod(log, status("2026-12-30  00:30:00", on = true, seconds = 3600), 7, phoneTime)
        assertEquals(List(7) { day("2026-12-24").plusDays(it.toLong()) }, week.days.map { it.date })
        assertEquals(listOf(3600L, 0, 0, 0, 0, 1800, 1800), week.days.map { it.seconds })
        assertEquals(7200L to 3, week.total to week.used)
        // the board doesn't know the time: by the clock of the phone
        assertEquals(60L, usagePeriod(readUsage("", zone), status("No time yet", on = true, seconds = 60), 7, phoneTime).days.last().seconds)
    }

    @Test fun texts() {
        assertEquals(
            listOf("not used", "less than 1 min", "1 min", "1 h", "47 h 55 min"),
            listOf(0L, 29, 30, 3600, 172476).map(::formatHours),
        )
        assertEquals(listOf(300L, 300, 600, 7200, 14400, 21600), listOf(0L, 1800, 1801, 43200, 86400, 90000).map(::scaleUnit))
    }
}
