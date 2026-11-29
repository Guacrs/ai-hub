package com.guacrs.aihub.ui

import android.webkit.WebView
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.guacrs.aihub.provider.ClaudeSite
import com.guacrs.aihub.provider.GeminiSite
import com.guacrs.aihub.provider.GrokSite
import com.guacrs.aihub.provider.ProviderId
import com.guacrs.aihub.ui.about.AboutScreen
import com.guacrs.aihub.ui.chat.ChatScreen
import com.guacrs.aihub.ui.history.HistoryScreen
import com.guacrs.aihub.ui.signin.SignInScreen
import com.guacrs.aihub.ui.settings.SettingsScreen

object Routes {
    const val CHAT = "chat"
    const val SIGN_IN = "sign-in"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
}

@Composable
fun HubRoot(viewModel: HubViewModel, webViews: Map<ProviderId, WebView>) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: Routes.CHAT
    val settings by viewModel.settings.collectAsState()
    val chat by viewModel.chat.collectAsState()
    var signInProvider by remember { mutableStateOf(ProviderId.CLAUDE) }
    val hosted = when {
        route == Routes.SIGN_IN -> signInProvider
        !settings.hideWebViewDebug -> chat.loadingProvider() ?: ProviderId.CLAUDE
        else -> null
    }

    LaunchedEffect(webViews) {
        webViews.forEach { (id, webView) ->
            val home = when (id) {
                ProviderId.CLAUDE -> ClaudeSite.spec.homeUrl
                ProviderId.GEMINI -> GeminiSite.spec.homeUrl
                ProviderId.GROK -> GrokSite.spec.homeUrl
            }
            if (webView.url.isNullOrBlank()) webView.loadUrl(home)
        }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(navController = nav, startDestination = Routes.CHAT, modifier = Modifier.fillMaxSize()) {
            composable(Routes.CHAT) {
                ChatScreen(
                    viewModel = viewModel,
                    onSignIn = { nav.navigate(Routes.SIGN_IN) },
                    onHistory = { nav.navigate(Routes.HISTORY) },
                    onSettings = { nav.navigate(Routes.SETTINGS) },
                    debugWebView = hosted?.let { id ->
                        if (!settings.hideWebViewDebug && route == Routes.CHAT) webViews.getValue(id) else null
                    },
                )
            }
            composable(Routes.SIGN_IN) {
                SignInScreen(
                    viewModel = viewModel,
                    selected = signInProvider,
                    onSelect = { signInProvider = it },
                    webView = webViews.getValue(signInProvider),
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.HISTORY) {
                HistoryScreen(
                    viewModel = viewModel,
                    onOpen = { turn ->
                        viewModel.showTurn(turn)
                        nav.popBackStack()
                    },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    viewModel = viewModel,
                    onAbout = { nav.navigate(Routes.ABOUT) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.ABOUT) {
                AboutScreen(onBack = { nav.popBackStack() })
            }
        }
        ProviderId.entries.filter { it != hosted }.forEach { id ->
            WebViewSlot(
                webView = webViews.getValue(id),
                modifier = Modifier.requiredSize(420.dp, 800.dp).offset(x = (-2400).dp),
            )
        }
    }
}

private fun ChatState.loadingProvider(): ProviderId? {
    val note = loadingNote ?: return null
    return ProviderId.entries.firstOrNull { note.contains(it.label) }
}

@Composable
fun WebViewSlot(webView: WebView, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView
        },
    )
}
