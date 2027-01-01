package nl.buizenbak.monitor

import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class DemoTest {
    private val log = "unknown,unknown,ON\r\n2026-02-28,23:00:00,ON\r\n2027-01-01,17:30:03,OFF,00:00:09,estimated\r\n"

    @Test fun endsTodayOrYesterday() {
        assertEquals(9L, daysToShift(log, LocalDateTime.parse("2027-01-10T17:30:03")))
        assertEquals(8L, daysToShift(log, LocalDateTime.parse("2027-01-10T17:30:02")))
    }

    @Test fun onlyTheDatesChange() = assertEquals(
        "unknown,unknown,ON\r\n2026-03-01,23:00:00,ON\r\n2027-01-02,17:30:03,OFF,00:00:09,estimated\r\n", shiftDays(log, 1),
    )

    @Test fun logsInTheApp() {
        val text = File("src/main/assets/demo/PowerLog.txt").readText()
        assertEquals(25, parseLog(text, 200, deviceOn = false).size)
        assertEquals(0L, daysToShift(text, LocalDateTime.parse("2027-01-01T18:00:00")))
    }
}
