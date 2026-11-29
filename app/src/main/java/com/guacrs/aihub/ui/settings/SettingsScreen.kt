package com.guacrs.aihub.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import com.guacrs.aihub.provider.ProviderId
import com.guacrs.aihub.ui.HubViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: HubViewModel,
    onAbout: () -> Unit,
    onBack: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()
    val relayMessage by viewModel.relayMessage.collectAsState()
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val saved = viewModel.savedRelay()
        url = saved.url
        token = saved.token
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
        ) {
            Text("CLI relay", style = MaterialTheme.typography.titleMedium)
            Text(
                "When this is filled in, a question goes to the relay on your Ubuntu machine first. The website is the backup for that same AI. Leave both fields empty to use only the websites.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Relay URL") },
                placeholder = { Text("http://100.80.50.31:8787") },
                singleLine = true,
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                label = { Text("Relay token") },
                singleLine = true,
                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            TextButton(onClick = { showToken = !showToken }) {
                Text(if (showToken) "Hide token" else "Show token")
            }
            Row {
                Button(onClick = { viewModel.saveRelay(url, token) }) { Text("Save relay") }
                TextButton(onClick = viewModel::testRelay, modifier = Modifier.padding(start = 8.dp)) {
                    Text("Test relay")
                }
            }
            if (relayMessage.isNotBlank()) {
                Text(relayMessage, modifier = Modifier.padding(top = 8.dp))
            }
            Text("Default AI when Auto ties", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
            ProviderId.entries.forEach { provider ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = settings.defaultProvider == provider,
                        onClick = { viewModel.setDefault(provider) },
                    )
                    Text(provider.label)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Text("Hide WebView debug view", modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.hideWebViewDebug,
                    onCheckedChange = viewModel::setHideDebug,
                )
            }
            TextButton(onClick = onAbout, modifier = Modifier.padding(top = 16.dp)) {
                Text("About / risk")
            }
        }
    }
}
