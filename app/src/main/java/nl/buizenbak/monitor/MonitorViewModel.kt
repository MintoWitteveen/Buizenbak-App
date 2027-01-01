package nl.buizenbak.monitor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val DEFAULT_ADDRESS = "buizenbak-monitor.local"   // can be changed in the app
private const val OLD_ADDRESS = "buizenbak.local"               // the standard one up to version 1.4; no board has it any more

private const val SETUP_ADDRESS = "192.168.4.1"             // of the board on the network that it makes itself

private const val LOG_INTERVAL_MS = 30_000L
private const val SEARCHING = 202   // the board is still searching for networks
private const val PAUSED = 423      // just switched off: the board leaves its memory alone for 10 seconds

/** What the main screen shows. */
data class BoardState(
    val status: Status? = null,
    val offline: Boolean = false,           // status holds old values, or nothing has been received yet
    val sessions: List<Session> = emptyList(),
    val logMessage: String = "Loading the log...",
    val picture: Bitmap? = null,
)

/** The screen with the usage per day. */
data class UsageState(
    val logged: LoggedUsage? = null,        // null: not read yet
    val status: Status? = null,
    val message: String = "Loading the log...",
)

/** The config screen. The password is only kept in memory, while that screen is open. */
data class ConfigState(
    val board: BoardConfig? = null,         // null: not logged in
    val found: List<FoundNetwork>? = null,  // the answer to a search for networks, until one has been chosen
    val choosePassword: Boolean = false,    // the board has no password yet
    val message: String = "",
    val saved: Boolean = false,
    val busy: Boolean = false,
)

class MonitorViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("app", Application.MODE_PRIVATE)
    private val client = BoardClient(app)
    private val pictureFile = File(app.filesDir, "picture.jpg")     // the last one from a real board, for the demo

    private fun savedAddress() = prefs.getString("address", null)?.takeIf { it != OLD_ADDRESS } ?: DEFAULT_ADDRESS

    var address by mutableStateOf(savedAddress())
        private set
    val isDemo get() = address == DEMO_ADDRESS
    var state by mutableStateOf(BoardState())
        private set
    var config by mutableStateOf<ConfigState?>(null)        // null: the config screen is closed
        private set
    var usage by mutableStateOf<UsageState?>(null)          // null: that screen is closed
        private set
    var notice by mutableStateOf<String?>(null)             // a short message at the bottom of the screen

    private var password = ""

    /** Shows a board that only exists in the app, until [stopDemo] or until the app is closed. */
    fun startDemo() = viewModelScope.launch {
        client.demo = withContext(Dispatchers.IO) {
            val assets = getApplication<Application>().assets
            fun log(name: String) = assets.open("demo/$name").use { it.readBytes().decodeToString() }
            val picture = when {
                pictureFile.exists() -> pictureFile.readBytes()
                "buizenbak.jpg" in assets.list("demo").orEmpty() -> assets.open("demo/buizenbak.jpg").use { it.readBytes() }
                else -> null            // not in the repository, see README.md
            }
            DemoBoard(log("PowerLog.txt"), log("OldLog.txt"), picture)
        }
        state = BoardState()
        address = DEMO_ADDRESS
    }

    fun stopDemo() {
        client.demo = null
        state = BoardState()
        address = savedAddress()
    }

    /** An empty address brings back the standard one. */
    fun changeAddress(text: String) {
        val clean = text.trim().removePrefix("http://").substringBefore('/').trim()
        prefs.edit { if (clean.isEmpty()) remove("address") else putString("address", clean) }
        val new = clean.ifEmpty { DEFAULT_ADDRESS }
        if (new == address) return
        state = BoardState()
        address = new
    }

    /** Keeps [state] up to date until it is cancelled: when the app is not visible, or for another address. */
    suspend fun watch(address: String) {
        var failed = 0
        var logAt = 0L              // when to read the log again
        var pictureTried = state.picture != null
        while (true) {
            val now = System.currentTimeMillis()
            try {
                val old = state.status
                val status = readStatus(address)
                failed = 0
                if (old != null && old.on != status.on) logAt = now + 1000   // give the board a second to write its log
                if (old != null && old.logLines != status.logLines) logAt = 0
                state = state.copy(status = status, offline = false)
                if (now >= logAt) {
                    val paused = readLog(address, status)
                    logAt = now + if (paused) 3000 else LOG_INTERVAL_MS
                }
                if (!pictureTried) {
                    readPicture(address)
                    pictureTried = true
                }
            } catch (_: IOException) {
                failed++
            } catch (_: JSONException) {        // something else answers at this address
                failed++
            }
            if (failed >= 3 || (failed > 0 && state.status == null)) state = state.copy(offline = true)
            delay(1000)
        }
    }

    private suspend fun readStatus(address: String): Status {
        val answer = client.request(address, "/data")
        if (!answer.ok) throw IOException("Error ${answer.code}")
        val json = JSONObject(answer.text)
        fun number(name: String) = if (json.isNull(name)) null else json.getLong(name)
        return Status(
            dateTime = json.getString("datetime"),
            on = json.getBoolean("on"),
            seconds = json.getLong("seconds"),
            tubeSeconds = number("tubeseconds"),
            pickupName = if (json.isNull("pickupname")) null else json.getString("pickupname"),
            pickupSeconds = number("pickupseconds"),
            logLines = json.optInt("loglines", 20),
            logSize = number("logsize"),
            oldLogSize = number("oldlogsize"),
            logRoom = json.optLong("logroom"),
            logSpace = json.optLong("logspace"),
            warning = if (json.isNull("warning")) null else json.getString("warning"),
        )
    }

    /** Returns true when the board can't read its log for a moment: keep the old rows and try again soon. */
    private suspend fun readLog(address: String, status: Status): Boolean {
        val answer = client.request(address, "/log")
        state = when {
            answer.ok -> state.copy(sessions = parseLog(answer.text, status.logLines, status.on), logMessage = "")
            answer.code == PAUSED -> state.copy(logMessage = answer.text)
            else -> state.copy(sessions = emptyList(), logMessage = answer.text)
        }
        return answer.code == PAUSED
    }

    private suspend fun readPicture(address: String) {
        val answer = client.request(address, "/buizenbak.jpg")
        if (!answer.ok) return
        val picture = BitmapFactory.decodeByteArray(answer.body, 0, answer.body.size) ?: return
        state = state.copy(picture = picture)
        if (address != DEMO_ADDRESS) try {
            withContext(Dispatchers.IO) { pictureFile.writeBytes(answer.body) }
        } catch (_: IOException) {          // then the demo has no picture, or the one before
        }
    }

    /** Saves the whole log, or the previous one, in the file that the user has chosen. */
    fun downloadLog(uri: Uri, previous: Boolean = false) = viewModelScope.launch {
        var saved = false
        val result = try {
            val answer = client.request(address, if (previous) "/oldlog" else "/download")
            if (answer.ok) {
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("Can't open the file")
                    out.use { it.write(answer.body) }
                }
                saved = true
                "Log saved"
            } else {
                "Not saved: ${answer.text}"
            }
        } catch (_: IOException) {
            "Log not saved: no connection with the board, or the file can't be written"
        }
        val open = config
        if (open != null) config = open.copy(message = result, saved = saved) else notice = result
    }

    fun openUsage() {
        usage = UsageState()
    }

    fun closeUsage() {
        usage = null
    }

    /** Keeps [usage] up to date until it is cancelled. The logs are only read again when their size has changed. */
    suspend fun watchUsage(address: String) {
        var sizes: Pair<Long?, Long?>? = null       // of the logs in usage
        while (true) {
            var wait = LOG_INTERVAL_MS
            try {
                val status = readStatus(address)
                val now = status.logSize to status.oldLogSize
                var logged = usage?.logged
                if (logged == null || (status.logSize != null && now != sizes)) {
                    // The previous log too: a new log can have been started this week
                    val text = wholeLog(address, "/oldlog") + "\n" + wholeLog(address, "/download")
                    logged = withContext(Dispatchers.Default) { readUsage(text, ZoneId.systemDefault()) }
                    sizes = now
                }
                usage = usage?.copy(logged = logged, status = status, message = "")
            } catch (e: BoardException) {
                usage = usage?.copy(message = e.text)
                wait = 3000
            } catch (_: IOException) {
                usage = usage?.let { it.copy(message = if (it.logged == null) "No connection with $address" else "No connection, these are old values") }
                wait = 3000
            } catch (_: JSONException) {            // something else answers at this address
                usage = usage?.copy(message = "No connection with $address")
                wait = 3000
            }
            delay(wait)
        }
    }

    /** The board answers with an error, [text]. */
    private class BoardException(val text: String) : IOException(text)

    private suspend fun wholeLog(address: String, path: String): String {
        val answer = client.request(address, path)
        return when {
            answer.ok -> answer.text
            answer.code == 404 -> ""                // that log is empty or not there
            else -> throw BoardException(answer.text)
        }
    }

    fun openConfig() {
        password = ""
        config = ConfigState()
    }

    fun closeConfig() {
        password = ""
        config = null
    }

    fun logIn(typed: String, again: String) {
        val choose = config?.choosePassword == true
        if (choose && typed != again) {
            config = config?.copy(message = "The two passwords are not the same")
            return
        }
        password = typed
        post(if (choose) mapOf("choose" to "1") else emptyMap(), "")
    }

    fun save(settings: Settings) = post(
        mapOf(
            "hours" to settings.tubeHours,
            "pickupname" to settings.pickupName,
            "pickuphours" to settings.pickupHours,
            "loglines" to settings.logLines,
        ),
        "Saved",
    )

    fun addNetwork(name: String, networkPassword: String) = post(
        mapOf("addnetwork" to name, "networkpassword" to networkPassword),
        if (address.substringBefore(':') != SETUP_ADDRESS) "Network saved"
        else "Network saved. The board now tries to connect to it, and its own network stops. Go back to your own Wi-Fi",
    )

    /** The board searches when asked, and then has to be asked every second whether it is ready. */
    fun searchNetworks() {
        val before = config ?: return
        if (before.busy) return
        config = before.copy(busy = true, message = "Searching...", saved = true)
        viewModelScope.launch {
            var after = before.copy(message = "The search takes too long, try again", saved = false)
            var step = "start"
            for (attempt in 1..25) {
                if (config == null) return@launch           // the screen has been closed
                try {
                    val answer = client.request(address, "/config", mapOf("password" to password, "scan" to step))
                    if (answer.code != SEARCHING) {
                        after = if (!answer.ok) before.copy(message = answer.text, saved = false)
                        else readFound(JSONArray(answer.text)).let { found ->
                            if (found.isEmpty()) before.copy(message = "No networks found", saved = false)
                            else before.copy(message = "", found = found)
                        }
                        break
                    }
                } catch (_: IOException) {                  // the connection can be gone for a moment during the search
                    after = before.copy(message = "No connection with the board", saved = false)
                } catch (_: JSONException) {
                    after = before.copy(message = "The board has an older program that can't search", saved = false)
                    break
                }
                step = "result"
                delay(1000)
            }
            if (config != null) config = after
        }
    }

    private fun readFound(json: JSONArray) = List(json.length()) {
        val network = json.getJSONObject(it)
        FoundNetwork(network.getString("name"), network.getInt("signal"), network.getBoolean("open"))
    }

    fun closeFound() {
        config = config?.copy(found = null)
    }

    fun removeNetwork(name: String) = post(mapOf("removenetwork" to name), "Network removed")

    /** The runtime of a new part starts at 0 hours, the other one goes on. */
    fun startNewLog(newTubes: Boolean, newPickup: Boolean) = post(
        buildMap {
            put("newlog", "1")
            if (newTubes) put("newtubes", "1")
            if (newPickup) put("newpickup", "1")
        },
        "New log started",
    )

    private fun readConfig(json: JSONObject) = BoardConfig(
        settings = Settings(
            tubeHours = json.getString("hours"),
            pickupName = json.getString("pickupname"),
            pickupHours = json.getString("pickuphours"),
            logLines = json.getString("loglines"),
        ),
        networks = json.optJSONArray("networks")?.let { all -> List(all.length()) { all.getString(it) } },
        setupName = json.getString("setupname"),
        setupPassword = json.getString("setuppassword"),
        hasOldLog = json.getBoolean("oldlog"),
    )

    /** [done] is the message when it worked. */
    private fun post(values: Map<String, String>, done: String) {
        val before = config ?: return
        if (before.busy) return
        config = before.copy(busy = true, message = "", saved = false)
        viewModelScope.launch {
            val after = try {
                val answer = client.request(address, "/config", mapOf("password" to password) + values)
                when {
                    answer.ok -> before.copy(board = readConfig(JSONObject(answer.text)), message = done, saved = true)
                    answer.code == 409 -> before.copy(
                        board = null,
                        choosePassword = true,
                        message = "This board has no password yet. Choose one of 4 to 32 characters",
                    )
                    else -> before.copy(message = answer.text, saved = false)
                }
            } catch (_: IOException) {
                before.copy(message = "No connection with the board", saved = false)
            } catch (_: JSONException) {
                before.copy(message = "The board has an older program without these settings", saved = false)
            }
            if (config != null) config = after      // not when the screen has been closed meanwhile
        }
    }
}
