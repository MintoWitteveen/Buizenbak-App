package nl.buizenbak.monitor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ConfigScreen(model: MonitorViewModel) {
    val config = model.config ?: return
    BackHandler { model.closeConfig() }
    Scaffold(bottomBar = { BottomBar(config, model::closeConfig) }) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(if (model.isDemo) "Config (demo)" else "Config", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (model.isDemo && config.board == null) Text("In the demo, any password is right")
            val board = config.board
            if (board == null) {
                LogIn(config, model::logIn)
            } else {
                SettingsForm(board.settings, config.busy) { model.save(it) }
                HorizontalDivider()
                Networks(board, config, model)
                HorizontalDivider()
                NewLog(board, config.busy, model::startNewLog) { model.downloadLog(it, previous = true) }
            }
        }
    }
}

/** Always visible, because the answer to a button must not be hidden below the screen. */
@Composable
private fun BottomBar(config: ConfigState, onBack: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (config.message.isNotEmpty()) Text(
                config.message, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold,
                color = if (config.saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = onBack) { Text("Back") }
        }
    }
}

@Composable
private fun Networks(board: BoardConfig, config: ConfigState, model: MonitorViewModel) {
    val busy = config.busy
    var name by remember(board) { mutableStateOf("") }          // empty again after the network has been saved
    var password by remember(board) { mutableStateOf("") }
    var remove by remember { mutableStateOf<String?>(null) }
    Title("Wi-Fi networks")
    if (board.networks == null) Text("The networks can't be read now")
    board.networks?.forEach { network ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(network, Modifier.weight(1f))
            TextButton(onClick = { remove = network }, enabled = !busy) { Text("Remove") }
        }
    }
    OutlinedButton(onClick = model::searchNetworks, enabled = !busy) { Text("Search for networks") }
    Field("Name of a new or known network", name) { name = it.take(31) }
    Field("Password of that network", password, KeyboardType.Password) { password = it.take(64) }
    Button(onClick = { model.addNetwork(name, password) }, enabled = name.isNotEmpty() && !busy) { Text("Add network") }
    Text(
        "If the board can't reach a network for a minute, it makes its own: ${board.setupName}, password " +
            "${board.setupPassword}\nWrite this down. Connect to it and open http://192.168.4.1/config",
        fontSize = 14.sp, textAlign = TextAlign.Center,
    )
    remove?.let { network ->
        Confirm("Remove network $network?", "Remove", onCancel = { remove = null }) { remove = null; model.removeNetwork(network) }
    }
    config.found?.let { found ->
        ChooseNetwork(found, onCancel = model::closeFound) {
            name = it.name
            password = ""
            model.closeFound()
        }
    }
}

@Composable
private fun ChooseNetwork(found: List<FoundNetwork>, onCancel: () -> Unit, onChoose: (FoundNetwork) -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    title = { Text("Choose a network") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            found.forEach { network ->
                Text(
                    network.label,
                    Modifier.fillMaxWidth().clickable { onChoose(network) }.padding(vertical = 14.dp), fontSize = 16.sp,
                )
            }
        }
    },
    confirmButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
)

@Composable
private fun NewLog(board: BoardConfig, busy: Boolean, onStart: (Boolean, Boolean) -> Unit, onDownload: (Uri) -> Unit) {
    var tubes by remember(board) { mutableStateOf(false) }
    var pickup by remember(board) { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val chooseFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) onDownload(uri)
    }
    Title("New log")
    Text(
        "Starts an empty log, for example after fitting new parts. " +
            "A part that you don't tick keeps its total runtime, rounded to whole hours.",
        textAlign = TextAlign.Center,
    )
    Check("New KT120 tubes: start at 0 hours", tubes) { tubes = it }
    Check("New pickup element: start at 0 hours", pickup) { pickup = it }
    Button(onClick = { ask = true }, enabled = !busy) { Text("Start a new log") }
    if (board.hasOldLog) {
        OutlinedButton(onClick = { chooseFile.launch("OldLog.txt") }) { Text("Download the previous log") }
        Text("It is kept until you start a new log again", fontSize = 14.sp)
    }
    if (ask) Confirm(
        "Start a new log?\nKT120 tubes: ${if (tubes) "back to 0 hours" else "keep their hours"}.\n" +
            "Pickup element: ${if (pickup) "back to 0 hours" else "keeps its hours"}." +
            if (board.hasOldLog) "\nThis removes the previous log." else "",
        "Start", onCancel = { ask = false },
    ) { ask = false; onStart(tubes, pickup) }
}

@Composable
private fun Title(text: String) = Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Check(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Confirm(question: String, action: String, onCancel: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    text = { Text(question) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(action) } },
    dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
)

@Composable
private fun LogIn(config: ConfigState, onOpen: (String, String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    Field(if (config.choosePassword) "New password" else "Password", password, KeyboardType.Password) { password = it }
    if (config.choosePassword) Field("The same password again", again, KeyboardType.Password) { again = it }
    Button(onClick = { onOpen(password, again) }, enabled = password.isNotEmpty() && !config.busy) { Text("Open") }
}

@Composable
private fun SettingsForm(saved: Settings, busy: Boolean, onSave: (Settings) -> Unit) {
    var s by remember(saved) { mutableStateOf(saved) }
    fun digits(text: String) = text.filter { it in '0'..'9' }.take(6)
    Field("KT120 hours before the logging started", s.tubeHours, KeyboardType.Number) { s = s.copy(tubeHours = digits(it)) }
    Field("Name of the pickup element", s.pickupName) { s = s.copy(pickupName = it.take(40)) }
    Field("Pickup hours before the logging started", s.pickupHours, KeyboardType.Number) { s = s.copy(pickupHours = digits(it)) }
    Field("Number of log lines shown", s.logLines, KeyboardType.Number) { s = s.copy(logLines = digits(it)) }
    Button(onClick = { onSave(s) }, enabled = !busy) { Text("Save") }
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation()
        else VisualTransformation.None,
    )
}
