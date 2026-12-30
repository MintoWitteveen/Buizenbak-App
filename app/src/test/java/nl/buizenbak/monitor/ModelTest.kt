package nl.buizenbak.monitor

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelTest {
    private val log = "026-12-29,21:28:39,OF\r\n2026-12-29,21:29:20,ON\r\n2026-12-29,21:52:27,OFF,00:23:07,estimated\r\n" +
        "2026-12-29,21:53:05,ON\r\n2026-12-29,21:53:43,OFF,00:00:39\r\n2026-12-29,21:55:37,ON\r\n"

    @Test fun sessionsNewestFirst() = assertEquals(
        listOf(
            Session("2026-12-29  21:55:37", "still on", ""),
            Session("2026-12-29  21:53:05", "2026-12-29  21:53:43", "00:00:39"),
            Session("2026-12-29  21:29:20", "2026-12-29  21:52:27 (estimated)", "00:23:07"),
        ),
        parseLog(log, 20, deviceOn = true),
    )

    @Test fun limitsRowsAndOpenSessionWhileOff() =
        assertEquals(listOf(Session("2026-12-29  21:55:37", "not recorded", "")), parseLog(log, 1, deviceOn = false))

    @Test fun offWithoutOnAndUnknownTime() = assertEquals(
        listOf(Session("unknown", "not recorded", ""), Session("not recorded", "unknown", "00:00:10")),
        parseLog("unknown,unknown,OFF,00:00:10\nunknown,unknown,ON\n", 20, deviceOn = false),
    )

    @Test fun durations() {
        assertEquals("00:00:00", formatDuration(0))
        assertEquals("1002:32:38", formatDuration(1002 * 3600 + 32 * 60 + 38))
    }

    @Test fun logSize() {
        val space = 1277952L
        fun text(size: Long?, room: Long, space: Long, old: Long? = null) =
            formatLogSize(Status("", true, 0, null, null, null, 20, logSize = size, oldLogSize = old, logRoom = room, logSpace = space))
        assertEquals("Log size: 2.1 KB, memory 0.3% full", text(2142, space - 4096, space))
        assertEquals("Log size: 1246.1 KB, memory 100.0% full", text(1276024, 0, space))
        assertEquals("Log size: 1243.0 KB, memory 99.9% full", text(1272832, 100, space))
        assertEquals("Log size: 0.0 KB", text(0, 0, 0))
        assertEquals("Log size: 2.1 KB, memory 0.3% full", text(2142, space - 4096, space, old = 0))
        assertEquals("Log size: 1.0 KB (previous log 4.8 KB), memory 0.9% full", text(1044, space - 12288, space, old = 4916))
        assertEquals(null, text(null, 0, space))
    }

    @Test fun foundNetworks() {
        assertEquals("Home (strong)", FoundNetwork("Home", -60, false).label)
        assertEquals("Home (good)", FoundNetwork("Home", -75, false).label)
        assertEquals("Café (weak, no password)", FoundNetwork("Café", -76, true).label)
    }

    @Test fun age() {
        val zone = ZoneId.of("Europe/Amsterdam")
        assertEquals("21 years, 0 days, 00:00:00", formatAge(ZonedDateTime.of(2026, 3, 28, 18, 0, 0, 0, zone)))
        assertEquals("20 years, 364 days, 23:59:59", formatAge(ZonedDateTime.of(2026, 3, 28, 17, 59, 59, 0, zone)))
    }
}
