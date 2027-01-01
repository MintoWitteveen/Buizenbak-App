package nl.buizenbak.monitor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.ZonedDateTime
import kotlinx.coroutines.delay

@Composable
fun MonitorScreen(model: MonitorViewModel) {
    val state = model.state
    val snackbar = remember { SnackbarHostState() }
    var editAddress by rememberSaveable { mutableStateOf(false) }
    val chooseFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) model.downloadLog(uri)
    }

    // Only asks the board for data while the app is visible
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model.address) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch(model.address) }
    }
    LaunchedEffect(model.notice) {
        model.notice?.let {
            snackbar.showSnackbar(it)
            model.notice = null
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { insets ->
        LazyColumn(
            Modifier.fillMaxSize().padding(insets).padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (model.isDemo) item { DemoBar(model::stopDemo) }
            item { Header(state) }
            if (state.offline) item { Offline(state.status != null, model.address) { model.startDemo() } }
            state.status?.let { status -> item { Values(status, Modifier.alpha(if (state.offline) 0.3f else 1f)) } }
            state.status?.warning?.let { warning ->
                item {
                    Text(
                        warning, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                        color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                }
            }
            if (state.sessions.isNotEmpty()) item { LogHeader() }
            itemsIndexed(state.sessions) { index, session -> LogRow(session, shaded = index % 2 == 1) }
            if (state.logMessage.isNotEmpty() && !state.offline) item {
                Text(state.logMessage, Modifier.padding(12.dp), textAlign = TextAlign.Center)
            }
            state.status?.let(::formatLogSize)?.let { size ->
                item { Text(size, Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            item { Button(onClick = model::openUsage, Modifier.padding(top = 12.dp)) { Text("Usage per day") } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { chooseFile.launch("PowerLog.txt") }) { Text("Download log") }
                    Button(onClick = model::openConfig) { Text("Config") }
                }
            }
            if (!model.isDemo) item {
                TextButton(onClick = { editAddress = true }, Modifier.padding(bottom = 16.dp)) {
                    Text("Address: ${model.address}")
                }
            }
        }
    }

    if (editAddress) AddressDialog(
        address = model.address,
        onDone = { model.changeAddress(it); editAddress = false },
        onCancel = { editAddress = false },
    )
}

@Composable
private fun Header(state: BoardState) {
    val age by produceState(formatAge(ZonedDateTime.now())) {
        while (true) {
            value = formatAge(ZonedDateTime.now())
            delay(1000)
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Oomsjaak's Buizenbak", fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        state.picture?.let {
            Image(it.asImageBitmap(), contentDescription = "Oomsjaak's Buizenbak", Modifier.width(250.dp).height(188.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text("Birthdate: March 28th 2005\nAge: $age", fontSize = 14.sp, textAlign = TextAlign.Center)
        Text(
            "ламповый усилитель дает красивый тёплый звук",
            fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Offline(oldValues: Boolean, address: String, onDemo: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
        if (oldValues) "No connection, these are old values"
        else "No connection with $address.\nIs the board on, and is the phone on the same Wi-Fi network?",
        Modifier.padding(16.dp),
        color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    )
    Button(onClick = onDemo, Modifier.padding(bottom = 12.dp)) { Text("Show a demo") }
}

@Composable
private fun DemoBar(onStop: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Demo: not connected to a board", Modifier.weight(1f), fontWeight = FontWeight.Bold)
        TextButton(onClick = onStop) { Text("Stop demo") }
    }
}

@Composable
private fun Values(status: Status, modifier: Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(status.dateTime, fontSize = 26.sp)
        if (status.on) {
            Text("Switched on for", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatDuration(status.seconds), fontSize = 36.sp)
        } else {
            Text("Oomsjaak's Buizenbak is off", fontSize = 22.sp)
        }
        Spacer(Modifier.height(12.dp))
        Runtime("KT120 tubes", status.tubeSeconds)
        status.pickupName?.let { Runtime(it, status.pickupSeconds) }
    }
}

@Composable
private fun Runtime(name: String, seconds: Long?) {
    Text(
        buildAnnotatedString {
            append("Total runtime of the $name is ")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(seconds?.let { "${it / 3600}" } ?: "...") }
            append(" hours")
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    )
}

@Composable
private fun LogHeader() = LogCells(
    Session("Switched on", "Switched off", "Time on"),
    Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), FontWeight.Bold,
)

@Composable
private fun LogRow(session: Session, shaded: Boolean) = LogCells(
    session,
    if (shaded) Modifier.background(MaterialTheme.colorScheme.surfaceContainer) else Modifier, FontWeight.Normal,
)

@Composable
private fun LogCells(session: Session, modifier: Modifier, weight: FontWeight) {
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(session.switchedOn to 4f, session.switchedOff to 4f, session.timeOn to 2.4f).forEach { (text, width) ->
            Text(text, Modifier.weight(width), fontSize = 13.sp, fontWeight = weight, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun AddressDialog(address: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(address) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Address of this board") },
        text = {
            Column {
                Text("If the name doesn't work, use the IP address. Leave it empty for the standard name.")
                OutlinedTextField(text, { text = it }, Modifier.padding(top = 12.dp), singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(text) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}
