package com.guacrs.aihub.webview

import android.annotation.SuppressLint
import android.app.Dialog
import android.graphics.Bitmap
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.guacrs.aihub.BuildConfig
import com.guacrs.aihub.provider.ProviderId
import com.guacrs.aihub.provider.WebSession
import com.guacrs.aihub.provider.WebViewSession
import com.guacrs.aihub.provider.js.stripWebViewMarker

@SuppressLint("SetJavaScriptEnabled")
fun createProviderWebView(context: android.content.Context, provider: ProviderId): Pair<WebView, WebSession> {
    if (BuildConfig.DEBUG) {
        WebView.setWebContentsDebuggingEnabled(true)
    }
    val webView = WebView(context)
    val client = TrackingWebViewClient()
    val userAgent = stripWebViewMarker(WebSettings.getDefaultUserAgent(context))
    configure(webView, userAgent)
    webView.webViewClient = client
    webView.webChromeClient = PopupChromeClient(userAgent)
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
    return webView to WebViewSession(provider, webView, client)
}

private fun configure(webView: WebView, userAgent: String) {
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        javaScriptCanOpenWindowsAutomatically = true
        setSupportMultipleWindows(true)
        mediaPlaybackRequiresUserGesture = true
        useWideViewPort = true
        loadWithOverviewMode = true
        loadsImagesAutomatically = true
        userAgentString = userAgent
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        cacheMode = WebSettings.LOAD_DEFAULT
    }
    webView.setBackgroundColor(android.graphics.Color.WHITE)
}

class TrackingWebViewClient : WebViewClient() {
    var onFinished: (() -> Unit)? = null

    override fun onPageFinished(view: WebView?, url: String?) {
        onFinished?.invoke()
        onFinished = null
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) {
            onFinished?.invoke()
            onFinished = null
        }
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
}

private class PopupChromeClient(private val userAgent: String) : WebChromeClient() {
    override fun onCreateWindow(
        view: WebView,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message,
    ): Boolean {
        val popup = WebView(view.context)
        configure(popup, userAgent)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
        val dialog = Dialog(view.context)
        dialog.setContentView(
            popup,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        dialog.setOnDismissListener { popup.destroy() }
        popup.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView) {
                dialog.dismiss()
            }
        }
        popup.webViewClient = object : WebViewClient() {
            override fun onPageStarted(page: WebView?, url: String?, favicon: Bitmap?) {
                if (url != null && isProviderHome(url)) {
                    view.loadUrl(url)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
        val transport = resultMsg.obj as WebView.WebViewTransport
        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }
}

private fun isProviderHome(url: String): Boolean {
    val lower = url.lowercase()
    return lower.startsWith("https://claude.ai") ||
        lower.startsWith("https://gemini.google.com") ||
        lower.startsWith("https://grok.com")
}
