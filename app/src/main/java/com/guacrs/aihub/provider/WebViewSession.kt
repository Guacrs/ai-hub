package com.guacrs.aihub.provider

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import com.guacrs.aihub.webview.TrackingWebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

class WebViewSession(
    override val provider: ProviderId,
    private val webView: WebView,
    private val client: TrackingWebViewClient,
) : WebSession {
    private val main = Handler(Looper.getMainLooper())

    override suspend fun load(url: String) = suspendCancellableCoroutine { continuation ->
        val resumed = AtomicBoolean(false)
        fun finish() {
            if (resumed.compareAndSet(false, true) && continuation.isActive) {
                continuation.resume(Unit)
            }
        }
        continuation.invokeOnCancellation {
            main.post { client.onFinished = null }
        }
        main.post {
            client.onFinished = { finish() }
            val current = webView.url
            if (current != null && current == url) webView.reload() else webView.loadUrl(url)
        }
    }

    override suspend fun currentUrl(): String = suspendCancellableCoroutine { continuation ->
        main.post {
            if (continuation.isActive) continuation.resume(webView.url ?: "")
        }
    }

    override suspend fun evaluate(script: String): String? = suspendCancellableCoroutine { continuation ->
        main.post {
            webView.evaluateJavascript(script) { value ->
                if (continuation.isActive) continuation.resume(value)
            }
        }
    }
}
