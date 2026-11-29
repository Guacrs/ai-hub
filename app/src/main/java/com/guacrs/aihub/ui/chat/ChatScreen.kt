package com.guacrs.aihub.ui.chat

import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.view.ViewGroup
import com.guacrs.aihub.provider.PickerChoice
import com.guacrs.aihub.ui.Banner
import com.guacrs.aihub.ui.ChatMessage
import com.guacrs.aihub.ui.HubViewModel
import com.guacrs.aihub.ui.theme.chipColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: HubViewModel,
    onSignIn: () -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    debugWebView: WebView?,
) {
    val state by viewModel.chat.collectAsState()
    Scaffold(
        modifier = Modifier.testTag("chat_screen").fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("AI Hub", modifier = Modifier.testTag("chat_title")) },
                actions = {
                    IconButton(onClick = { viewModel.clearTranscript() }) {
                        Icon(Icons.Filled.Add, contentDescription = "New local chat")
                    }
                    IconButton(onClick = onSignIn) {
                        Icon(Icons.Filled.Person, contentDescription = "Sign in")
                    }
                    IconButton(onClick = onHistory) {
                        Icon(Icons.Filled.List, contentDescription = "History")
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.messages.isEmpty() && state.loadingNote == null) {
                    item {
                        Text(
                            "Ask one question. Auto picks Grok, Gemini, or Claude. Each question starts a new chat, so earlier questions are not sent along.",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(top = 24.dp),
                        )
                    }
                }
                items(state.messages, key = { it.id }) { message ->
                    when (message) {
                        is ChatMessage.User -> UserBubble(message.text)
                        is ChatMessage.Assistant -> AssistantBubble(message)
                    }
                }
                if (state.loadingNote != null) {
                    item {
                        LoadingRow(
                            note = state.loadingNote ?: "",
                            partial = state.partial,
                            onCancel = viewModel::cancel,
                        )
                    }
                }
            }
            state.banner?.let { banner ->
                BannerCard(banner, onSignIn, viewModel::dismissBanner)
            }
            debugWebView?.let { webView ->
                Text(
                    "Debug view",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    factory = {
                        (webView.parent as? ViewGroup)?.removeView(webView)
                        webView
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                ProviderMenu(state.picker, viewModel::updatePicker)
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = state.input,
                    onValueChange = viewModel::updateInput,
                    modifier = Modifier.weight(1f).testTag("chat_input"),
                    placeholder = { Text("Ask one question") },
                    minLines = 1,
                    maxLines = 6,
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = viewModel::ask,
                    enabled = state.loadingNote == null && state.input.isNotBlank(),
                    modifier = Modifier.testTag("send_button"),
                ) {
                    Icon(Icons.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }
}

@Composable
private fun ProviderMenu(selected: PickerChoice, onSelect: (PickerChoice) -> Unit) {
    var open by remember { mutableStateOf(false) }
    BoxMenu(open = open, onOpen = { open = true }, onDismiss = { open = false }, label = selected.label) {
        PickerChoice.entries.forEach { choice ->
            DropdownMenuItem(
                text = { Text(choice.label) },
                onClick = {
                    onSelect(choice)
                    open = false
                },
            )
        }
    }
}

@Composable
private fun BoxMenu(
    open: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    label: String,
    content: @Composable () -> Unit,
) {
    Column {
        TextButton(onClick = onOpen, modifier = Modifier.testTag("provider_picker")) { Text(label) }
        DropdownMenu(expanded = open, onDismissRequest = onDismiss) { content() }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(0.86f),
        ) {
            Text(text, modifier = Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun AssistantBubble(message: ChatMessage.Assistant) {
    Column(Modifier.fillMaxWidth(0.92f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(color = message.provider.chipColor(), shape = RoundedCornerShape(8.dp)) {
                Text(
                    message.provider.label,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(message.path.label, style = MaterialTheme.typography.labelLarge)
            if (message.auto) {
                Spacer(Modifier.width(6.dp))
                Text("Auto", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        Text(message.reason, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
        if (message.note.isNotBlank()) {
            Text(message.note, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(4.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(message.text, modifier = Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun LoadingRow(note: String, partial: String?, onCancel: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(note, modifier = Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
        if (!partial.isNullOrBlank()) {
            Text(partial, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun BannerCard(banner: Banner, onSignIn: () -> Unit, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                when (banner) {
                    is Banner.Text -> banner.text
                    is Banner.SignIn -> banner.text
                },
            )
            Row {
                if (banner is Banner.SignIn) {
                    Button(onClick = onSignIn) { Text("Sign in") }
                    Spacer(Modifier.width(8.dp))
                }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}
