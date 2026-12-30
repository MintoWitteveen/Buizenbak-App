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
    val logSize: Long? = null,      // bytes; null while the board can't read its log, or with an older program
    val oldLogSize: Long? = null,   // the same for the previous log; 0: there is none
    val logRoom: Long = 0,          // bytes left of logSpace, for the log and the previous log together
    val logSpace: Long = 0,
    val warning: String? = null,    // the memory for the log is almost full
)

/** One row of the log table. */
data class Session(val switchedOn: String, val switchedOff: String, val timeOn: String)

/** What the config page of the board shows. */
data class BoardConfig(
    val settings: Settings,
    val networks: List<String>?,    // names of the Wi-Fi networks; null: can't be read now
    val setupName: String,          // the network that the board makes itself when it can't reach any of those
    val setupPassword: String,
    val hasOldLog: Boolean,
)

/** A Wi-Fi network that the board can receive; [signal] in dBm. */
data class FoundNetwork(val name: String, val signal: Int, val open: Boolean) {
    /** The same words as showFound() in data/config.html of the firmware. */
    val label: String
        get() {
            val strength = if (signal >= -60) "strong" else if (signal >= -75) "good" else "weak"
            return "$name ($strength${if (open) ", no password" else ""})"
        }
}

/** The settings that are saved together. */
data class Settings(
    val tubeHours: String,
    val pickupName: String,
    val pickupHours: String,
    val logLines: String,
)

fun formatDuration(seconds: Long): String =
    String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

/** Rounded down: 100% is really full. */
fun formatLogSize(status: Status): String? = status.logSize?.let { size ->
    val full = if (status.logSpace <= 0) ""
    else String.format(Locale.ROOT, ", memory %.1f%% full", (1000 * (status.logSpace - status.logRoom) / status.logSpace) / 10.0)
    fun kilobytes(bytes: Long) = String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    val previous = status.oldLogSize?.takeIf { it > 0 }?.let { " (previous log ${kilobytes(it)})" } ?: ""
    "Log size: ${kilobytes(size)}$previous$full"
}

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
