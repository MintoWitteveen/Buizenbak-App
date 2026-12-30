package nl.buizenbak.monitor

import java.time.Duration
import java.time.ZonedDateTime
import java.util.Locale

/** The answer of the board to /data. The runtimes are null while the board has not read its log yet. */
data class Status(
    val dateTime: String,
    val on: Boolean,
    val seconds: Long,
    val tubeSeconds: Long?,
    val pickupName: String?,
    val pickupSeconds: Long?,
    val logLines: Int,
)

/** One row of the log table. */
data class Session(val switchedOn: String, val switchedOff: String, val timeOn: String)

/** The settings on the config page of the board. */
data class Settings(
    val tubeHours: String,
    val pickupName: String,
    val pickupHours: String,
    val logLines: String,
)

fun formatDuration(seconds: Long): String =
    String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

/**
 * Combines the ON and OFF lines of the log into one row per session, newest first.
 * The same rules as sessions() in data/index.html of the firmware: change both together.
 */
fun parseLog(text: String, maxRows: Int, deviceOn: Boolean): List<Session> {
    val rows = mutableListOf<Session>()
    var open = false                                    // the last row has no OFF line yet
    for (line in text.lineSequence()) {
        val f = line.trim().split(",")                  // date,time,ON  or  date,time,OFF,duration[,estimated]
        if (f.size < 3) continue
        val moment = if (f[0] == "unknown") "unknown" else "${f[0]}  ${f[1]}"
        when (f[2]) {
            "ON" -> {
                rows += Session(moment, "not recorded", "")
                open = true
            }
            "OFF" -> {
                val off = moment + if (f.size > 4) " (${f[4]})" else ""
                val timeOn = f.getOrElse(3) { "" }
                if (open) rows[rows.lastIndex] = rows.last().copy(switchedOff = off, timeOn = timeOn)
                else rows += Session("not recorded", off, timeOn)
                open = false
            }
        }
    }
    if (open && deviceOn) rows[rows.lastIndex] = rows.last().copy(switchedOff = "still on")
    return rows.takeLast(maxRows).reversed()
}

/** Time since March 28th 2005, 18:00, by the clock of the phone. */
fun formatAge(now: ZonedDateTime): String {
    fun birthday(year: Int) = ZonedDateTime.of(year, 3, 28, 18, 0, 0, 0, now.zone)
    val year = if (now.isBefore(birthday(now.year))) now.year - 1 else now.year
    val seconds = Duration.between(birthday(year), now).seconds
    return "${year - 2005} years, ${seconds / 86400} days, ${formatDuration(seconds % 86400)}"
}
