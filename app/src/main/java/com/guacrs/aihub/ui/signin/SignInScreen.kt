package com.guacrs.aihub.ui.signin

import android.webkit.WebView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.guacrs.aihub.provider.ProviderId
import com.guacrs.aihub.ui.HubViewModel
import com.guacrs.aihub.ui.WebViewSlot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignInScreen(
    viewModel: HubViewModel,
    selected: ProviderId,
    onSelect: (ProviderId) -> Unit,
    webView: WebView,
    onBack: () -> Unit,
) {
    val site by viewModel.signIn.collectAsState()
    val cli by viewModel.cli.collectAsState()
    LaunchedEffect(Unit) { viewModel.refreshSignIn() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshSignIn() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Check again")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "Sign in once in the page below. The WebView keeps its own cookies. AI Hub has no password field and does not save a password. Google often blocks sign-in inside an app WebView and may say this browser or app may not be secure. That is Google's restriction. This app does not try to get around it. Grok and Claude usually sign in here. The sturdier path is the CLI relay in Settings, which uses the official tools on your Ubuntu machine.",
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(Modifier.padding(vertical = 8.dp)) {
                    ProviderId.entries.forEach { id ->
                        val detail = site[id]
                        val cliStatus = cli[id]
                        val website = when {
                            detail == null -> "Checking"
                            detail.blockedByGoogle -> "Blocked by Google"
                            detail.signedIn -> "Signed in"
                            else -> "Not signed in"
                        }
                        val cliLabel = when {
                            cliStatus == null -> "CLI ?"
                            cliStatus.signedIn -> "CLI ready"
                            cliStatus.installed -> "CLI not signed in"
                            else -> "CLI missing"
                        }
                        FilterChip(
                            selected = id == selected,
                            onClick = { onSelect(id) },
                            label = { Text("${id.label}: $website · $cliLabel") },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
            }
            WebViewSlot(webView, Modifier.fillMaxWidth().weight(1f))
        }
    }
}
