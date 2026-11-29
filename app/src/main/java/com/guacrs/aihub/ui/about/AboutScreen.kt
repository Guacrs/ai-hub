package com.guacrs.aihub.ui.about

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About / risk") },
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
            Text("What this app does", style = MaterialTheme.typography.titleMedium)
            Text(
                "AI Hub sends one question to one AI: Grok, Gemini, or Claude. It tries that provider's official command-line tool on your own Ubuntu machine first, through a small relay. If the relay is not set up or that tool fails, it types the question into that provider's website inside this app and reads the reply.",
                modifier = Modifier.padding(top = 8.dp),
            )
            Text("CLI relay", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            Text(
                "The CLI route uses the providers' own tools with the login you already created on that computer: Claude Code, Gemini CLI, and Grok Build. That is sturdier than driving the websites, and it does not use a paid API key. You should still read each provider's terms. Automated use of a consumer subscription can be limited or restricted. The relay token is stored encrypted on this phone and is not a provider password.",
                modifier = Modifier.padding(top = 8.dp),
            )
            Text("Website backup", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            Text(
                "The website path automates the public sites with your own signed-in session. It may go against their terms of service. They can rate-limit you or restrict the account. It will break when a site changes its page. Each connector is one small file and is meant to be easy to fix. See docs/FIXING_A_CONNECTOR.md in the project. Google often refuses to sign in inside an app WebView. If Gemini says the browser is not secure, that is Google's block. This app does not try to bypass it, and it never asks for or stores your password.",
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                "There are no ads, no analytics, and no network calls other than the relay you configure and the three provider sites.",
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}
