package nl.buizenbak.monitor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    Scaffold { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Config of ${BOARD_NAMES[model.board]}", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (config.settings == null) LogIn(config, model::logIn)
            else SettingsForm(config.settings, config.busy) { model.save(it) }
            Text(
                config.message, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold,
                color = if (config.saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            OutlinedButton(onClick = model::closeConfig) { Text("Back") }
        }
    }
}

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
