package nl.buizenbak.monitor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** The two boards. The address can be changed in the app. */
val BOARD_NAMES = listOf("Buizenbak", "Buizenbak MWI")
private val DEFAULT_ADDRESSES = listOf("buizenbak.local", "buizenbakmwi.local")

private const val LOG_INTERVAL_MS = 30_000L
private const val PAUSED = 423      // just switched off: the board leaves its SD card alone for 10 seconds

/** What the main screen shows of one board. */
data class BoardState(
    val status: Status? = null,
    val offline: Boolean = false,           // status holds old values, or nothing has been received yet
    val sessions: List<Session> = emptyList(),
    val logMessage: String = "Loading the log...",
    val picture: Bitmap? = null,
)

/** The config screen. The password is only kept in memory, while that screen is open. */
data class ConfigState(
    val settings: Settings? = null,         // null: not logged in
    val choosePassword: Boolean = false,    // the board has no password yet
    val message: String = "",
    val saved: Boolean = false,
    val busy: Boolean = false,
)

class MonitorViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("app", Application.MODE_PRIVATE)
    private val client = BoardClient(app)

    var board by mutableIntStateOf(prefs.getInt("board", 0).coerceIn(BOARD_NAMES.indices))
        private set
    var address by mutableStateOf(loadAddress(board))
        private set
    var state by mutableStateOf(BoardState())
        private set
    var config by mutableStateOf<ConfigState?>(null)        // null: the config screen is closed
        private set
    var notice by mutableStateOf<String?>(null)             // a short message at the bottom of the screen

    private var password = ""

    private fun loadAddress(board: Int) =
        prefs.getString("address$board", null) ?: DEFAULT_ADDRESSES[board]

    fun selectBoard(index: Int) {
        if (index == board) return
        prefs.edit { putInt("board", index) }
        board = index
        state = BoardState()
        address = loadAddress(index)
    }

    /** An empty address brings back the standard one. */
    fun changeAddress(text: String) {
        val clean = text.trim().removePrefix("http://").substringBefore('/').trim()
        prefs.edit { if (clean.isEmpty()) remove("address$board") else putString("address$board", clean) }
        state = BoardState()
        address = loadAddress(board)
    }

    /** Keeps [state] up to date until it is cancelled: when the app is not visible, or for another board or address. */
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
        fun seconds(name: String) = if (json.isNull(name)) null else json.getLong(name)
        return Status(
            dateTime = json.getString("datetime"),
            on = json.getBoolean("on"),
            seconds = json.getLong("seconds"),
            tubeSeconds = seconds("tubeseconds"),
            pickupName = if (json.isNull("pickupname")) null else json.getString("pickupname"),
            pickupSeconds = seconds("pickupseconds"),
            logLines = json.optInt("loglines", 20),
        )
    }

    /** Returns true when the board can't read its SD card for a moment: keep the old rows and try again soon. */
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
        if (answer.ok) state = state.copy(picture = BitmapFactory.decodeByteArray(answer.body, 0, answer.body.size))
    }

    /** Saves the whole log in the file that the user has chosen. */
    fun downloadLog(uri: Uri) = viewModelScope.launch {
        notice = try {
            val answer = client.request(address, "/download")
            if (answer.ok) {
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("Can't open the file")
                    out.use { it.write(answer.body) }
                }
                "Log saved"
            } else {
                "Not saved: ${answer.text}"
            }
        } catch (_: IOException) {
            "Log not saved: no connection with the board, or the file can't be written"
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
        post(if (choose) mapOf("choose" to "1") else emptyMap(), saved = false)
    }

    fun save(settings: Settings) = post(
        mapOf(
            "hours" to settings.tubeHours,
            "pickupname" to settings.pickupName,
            "pickuphours" to settings.pickupHours,
            "loglines" to settings.logLines,
        ),
        saved = true,
    )

    private fun post(values: Map<String, String>, saved: Boolean) {
        val before = config ?: return
        if (before.busy) return
        config = before.copy(busy = true, message = "", saved = false)
        viewModelScope.launch {
            val after = try {
                val answer = client.request(address, "/config", mapOf("password" to password) + values)
                when {
                    answer.ok -> {
                        val json = JSONObject(answer.text)
                        val settings = Settings(
                            tubeHours = json.getString("hours"),
                            pickupName = json.getString("pickupname"),
                            pickupHours = json.getString("pickuphours"),
                            logLines = json.getString("loglines"),
                        )
                        before.copy(settings = settings, message = if (saved) "Saved" else "", saved = saved)
                    }
                    answer.code == 409 -> before.copy(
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
