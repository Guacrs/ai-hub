package com.guacrs.aihub

import android.os.Bundle
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.guacrs.aihub.provider.ProviderId
import com.guacrs.aihub.ui.HubRoot
import com.guacrs.aihub.ui.HubViewModel
import com.guacrs.aihub.ui.theme.AiHubTheme
import com.guacrs.aihub.webview.createProviderWebView

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AiHubApplication).container
        setContent {
            val context = LocalContext.current
            val webViews = remember {
                ProviderId.entries.associateWith { id ->
                    val (webView, session) = createProviderWebView(context, id)
                    container.sessions.attach(id, session)
                    webView
                }
            }
            val viewModel: HubViewModel = viewModel(factory = HubViewModel.factory(container))
            AiHubTheme {
                HubRoot(viewModel = viewModel, webViews = webViews)
            }
        }
    }

    override fun onPause() {
        runCatching { CookieManager.getInstance().flush() }
        super.onPause()
    }
}
