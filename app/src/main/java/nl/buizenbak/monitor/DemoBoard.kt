package nl.buizenbak.monitor

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

const val DEMO_ADDRESS = "demo"

private val LOG_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd,HH:mm:ss", Locale.ROOT)
private const val LOG_SPACE = 1277952       // bytes for the logs on a real board

/**
 * A board that only exists in the app, for the demo: it gives the same answers as Webserver.cpp of the firmware, so that all
 * screens work. It has just been switched on. Changes are forgotten when the demo stops.
 * [log] and [oldLog] are real logs; [picture] is the one that the app got from a real board, or null.
 */
class DemoBoard(log: String, oldLog: String, private val picture: ByteArray?) {
    private val switchedOn = LocalDateTime.now()
    private val onLine = "${switchedOn.format(LOG_TIME)},ON\r\n"
    private var log: String
    private var oldLog: String
    private var tubeHours = 450L
    private var pickupHours = 2000L
    private var pickupName = "Benz Micro Ace Medium"
    private var logLines = 5
    private val networks = mutableListOf("Home")
    private var searching = 0

    init {
        val days = daysToShift(log, switchedOn)
        this.log = shiftDays(log, days) + onLine
        this.oldLog = shiftDays(oldLog, days)
    }

    @Synchronized
    fun answer(path: String, form: Map<String, String>?): Answer = when {
        form != null -> config(form)
        path == "/data" -> text(200, data())
        path == "/log" || path == "/download" -> text(200, log)
        path == "/oldlog" && oldLog.isNotEmpty() -> text(200, oldLog)
        path == "/buizenbak.jpg" && picture != null -> Answer(200, picture)
        else -> text(404, "Nothing logged yet")
    }

    private fun text(code: Int, text: String) = Answer(code, text.toByteArray())

    private fun session() = Duration.between(switchedOn, LocalDateTime.now()).seconds.coerceAtLeast(0)

    private fun data(): String {
        val logged = loggedSeconds(log) + session()
        fun blocks(text: String) = (text.length + 4095) / 4096 * 4096       // files take whole blocks
        return JSONObject()
            .put("datetime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss", Locale.ROOT)))
            .put("on", true).put("seconds", session())
            .put("tubeseconds", tubeHours * 3600 + logged)
            .put("pickupname", pickupName).put("pickupseconds", pickupHours * 3600 + logged)
            .put("loglines", logLines).put("logsize", log.length).put("oldlogsize", oldLog.length)
            .put("logroom", LOG_SPACE - blocks(log) - blocks(oldLog)).put("logspace", LOG_SPACE)
            .toString()
    }

    /** Any password is right. */
    private fun config(form: Map<String, String>): Answer {
        if ("scan" in form) {
            searching = if (form["scan"] == "start") 0 else searching + 1
            if (searching < 2) return text(202, "Searching")
            return text(200, JSONArray(listOf("Home" to -52, "Neighbours" to -71, "Guests" to -79).map { (name, signal) ->
                JSONObject().put("name", name).put("signal", signal).put("open", name == "Guests")
            }).toString())
        }
        val numbers = listOf("hours" to 0L..100_000L, "pickuphours" to 0L..100_000L, "loglines" to 1L..200L)
        for ((name, range) in numbers)
            if (name in form && form.getValue(name).toLongOrNull()?.let { it in range } != true) return text(400, "Use a whole number from ${range.first} to ${range.last}")
        form["hours"]?.let { tubeHours = it.toLong() }
        form["pickuphours"]?.let { pickupHours = it.toLong() }
        form["loglines"]?.let { logLines = it.toInt() }
        form["pickupname"]?.trim()?.let { if (it.isEmpty()) return text(400, "The name of the pickup element is empty") else pickupName = it }
        form["addnetwork"]?.trim()?.let { if (it.isNotEmpty() && it !in networks) networks += it }
        form["removenetwork"]?.let { networks -= it }
        if ("newlog" in form) {
            val hours = (loggedSeconds(log) + 1800) / 3600
            tubeHours = if ("newtubes" in form) 0 else tubeHours + hours
            pickupHours = if ("newpickup" in form) 0 else pickupHours + hours
            oldLog = log
            log = onLine
        }
        return text(
            200,
            JSONObject().put("hours", tubeHours).put("pickupname", pickupName).put("pickuphours", pickupHours)
                .put("loglines", logLines).put("networks", JSONArray(networks))
                .put("setupname", "Buizenbak-Monitor-Setup").put("setuppassword", "only-a-demo")
                .put("oldlog", oldLog.isNotEmpty()).toString(),
        )
    }
}

private fun loggedSeconds(log: String): Long = log.lineSequence().sumOf { line ->
    val f = line.trim().split(",")
    if (f.size > 3 && f[2] == "OFF") parseDuration(f[3]) else 0
}

/** The number of days to add to the dates of [log], so that it ends today or, when that would be later than now, yesterday. */
fun daysToShift(log: String, now: LocalDateTime): Long {
    val last = log.lineSequence().map { it.trim().split(",") }.last { it.size >= 3 && it[0] != "unknown" }
    val days = ChronoUnit.DAYS.between(LocalDate.parse(last[0]), now.toLocalDate())
    return if (LocalTime.parse(last[1]) > now.toLocalTime()) days - 1 else days
}

fun shiftDays(log: String, days: Long): String =
    Regex("""^\d{4}-\d\d-\d\d""", RegexOption.MULTILINE).replace(log) { LocalDate.parse(it.value).plusDays(days).toString() }
