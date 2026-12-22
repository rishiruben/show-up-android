// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * The website, shown inside the app. Only pages from [origin] stay here, and only they can talk to the
 * app; src/lib/app-bridge.ts on the website is the other end. Every other link opens in the phone's browser.
 */
@SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
class Site(private val activity: Activity, val origin: String, private val host: Host) {
    interface Host {
        /** The page is there. */
        fun onShown()

        /** The page didn't load. */
        fun onUnreachable()

        /** The person went to another page, so "back" may have changed. */
        fun onMoved()

        /** A sign-in link on a page. It never opens here, so the person always sees whose it is first. */
        fun onSignInLink(link: Links.SignIn)
        fun onOutsideLink(url: Uri)
        fun onMessage(message: JSONObject)

        /** Android stopped the web view, usually to free memory. This Site can't be used any more. */
        fun onStopped()
    }

    val view = WebView(activity)

    /** The page being shown. */
    var url = "$origin/"
        private set

    /** The last page didn't load, so the web view has nothing worth showing. */
    var failed = false
        private set

    private var page: JavaScriptReplyProxy? = null
    private var forgetHistory = false

    init {
        // The page is laid out at the width of the screen: useWideViewPort stays off.
        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = "$userAgentString ShowUpApp/${BuildConfig.VERSION_NAME}"
        }
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
        view.webViewClient = Client()
        view.webChromeClient = Dialogs()
        WebViewCompat.addWebMessageListener(view, "showUpApp", setOf(origin)) { _, message, _, isMainFrame, reply ->
            if (isMainFrame) {
                page = reply
                runCatching { JSONObject(message.data.orEmpty()) }.getOrNull()?.let(host::onMessage)
            }
        }
    }

    /** [forget] drops the pages before this one, so "back" can't return to them. */
    fun load(target: String, forget: Boolean = false) {
        failed = false
        forgetHistory = forgetHistory || forget
        url = target
        view.loadUrl(target)
    }

    fun back() {
        failed = false
        view.goBack()
    }

    fun send(message: JSONObject) {
        page?.postMessage(message.toString())
    }

    fun close() {
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    private fun fail() {
        failed = true
        host.onUnreachable()
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val link = Links.parse(request.url.toString())
            return when {
                link?.origin != origin -> true.also { host.onOutsideLink(request.url) }
                link is Links.SignIn -> true.also { host.onSignInLink(link) }
                else -> false
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (Links.parse(url)?.origin == origin) this@Site.url = url
            host.onMoved()
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (failed) return
            if (forgetHistory) {
                view.clearHistory()
                forgetHistory = false
            }
            host.onShown()
            host.onMoved()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) fail()
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame && response.statusCode >= 500) fail()
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (error.url == url) fail()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            host.onStopped()
            return true
        }
    }

    private inner class Dialogs : WebChromeClient() {
        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
            AlertDialog.Builder(activity)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok) { _, _ -> result.confirm() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result.cancel() }
                .setOnCancelListener { result.cancel() }
                .show()
            return true
        }
    }

    companion object {
        /** The first Chrome with light-dark(), which every colour on the website is written in. */
        private const val OLDEST_CHROME = 123

        /** False when the phone's web view is missing, or too old to show the website or to talk to it safely. */
        fun isSupported(context: Context): Boolean = runCatching {
            val chrome = Regex("""Chrome/(\d+)""").find(WebSettings.getDefaultUserAgent(context))?.groupValues?.get(1)?.toInt() ?: 0
            chrome >= OLDEST_CHROME && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        }.getOrDefault(false)
    }
}
