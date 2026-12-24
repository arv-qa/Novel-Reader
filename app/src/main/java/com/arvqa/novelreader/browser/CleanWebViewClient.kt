package com.arvqa.novelreader.browser

import android.net.Uri
import android.net.http.SslError
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.adblock.FilterRequest
import com.arvqa.novelreader.feedback.SessionLog
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Blocks subresource requests that the filter lists match, so they never reach the network,
 * and stops pages from leaving the site on their own. Turn [filtering] off for Normal Web.
 */
open class CleanWebViewClient(
    private val filter: FilterEngine,
    private val onNavigated: (url: String, canGoBack: Boolean) -> Unit,
) : WebViewClient() {

    @Volatile
    var filtering = true

    /** Logs what the page does. Replaced in an incognito tab, which leaves nothing in the log. */
    var log: (String) -> Unit = SessionLog::log

    private var startedAt = 0L
    private val blocked = AtomicInteger()

    /** Called on the main thread when the top-level page has loaded. */
    var onPageFinished: () -> Unit = {}

    /** Called on the main thread with why the top-level page failed, and with null when a new page starts. */
    var onPageError: (PageError?) -> Unit = {}

    /** The URL of the page that last failed, so its own onPageStarted doesn't clear the error. */
    private var errorUrl: String? = null

    private fun reportError(error: PageError?) {
        errorUrl = error?.url
        onPageError(error)
    }

    /** Top-level page URL. Written on the main thread and WebView's IO threads, read on the IO threads. */
    @Volatile
    private var pageUrl = ""

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        if (request.isForMainFrame) {
            pageUrl = url
            // Posted before the request goes out, so it runs before any error for this load.
            view.post { reportError(null) }
            return null
        }
        if (!filtering) return null
        val type = resourceType(url, request.requestHeaders["Accept"])
        if (!filter.shouldBlock(FilterRequest(url, pageUrl, type))) return null
        blocked.incrementAndGet()
        return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    /** Whether the current top-frame navigation, including its redirects, came from the user. */
    private var navigationFromUser = false

    /** Call before loading an address the user typed. */
    fun userNavigated() {
        navigationFromUser = true
    }

    /**
     * Non-web schemes (intent://, market://) never open. In Clean Web, a page can only send
     * the top frame to another site after a tap, and never to a site on the filter lists.
     */
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false
        val url = request.url
        if (url.scheme != "http" && url.scheme != "https") return true
        if (!filtering) return false
        navigationFromUser = if (request.isRedirect) navigationFromUser else request.hasGesture()
        val current = view.url?.let(Uri::parse)?.host ?: return false
        if (sameSite(current, url.host.orEmpty())) return false
        if (!navigationFromUser) return true
        return filter.shouldBlock(FilterRequest(url.toString(), view.url.orEmpty(), "document")).also { if (it) log("Blocked a page the filter lists name") }
    }

    /** The URL last reloaded after a server error, so a second error for it is shown. */
    private var retriedUrl: String? = null

    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
        pageUrl = url
        startedAt = System.currentTimeMillis()
        blocked.set(0)
        log("Page started")
        if (url != retriedUrl) retriedUrl = null
        // Back and Forward can show a page without a new request.
        if (errorUrl != null && url != errorUrl) reportError(null)
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        reportError(networkError(request.url.toString(), error.errorCode, error.description?.toString().orEmpty()))
    }

    /**
     * A Cloudflare check answers 403 or 503 with a page that passes by itself, so it is
     * left alone. The cf-mitigated header marks it. A server error (5xx) on a GET is
     * often gone a moment later, as on noveldex, so the page is reloaded once first.
     */
    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
        if (!request.isForMainFrame || errorResponse.statusCode < 400) return
        if (errorResponse.responseHeaders.orEmpty().keys.any { it.equals("cf-mitigated", ignoreCase = true) }) return
        val url = request.url.toString()
        if (errorResponse.statusCode >= 500 && request.method == "GET" && url != retriedUrl) {
            retriedUrl = url
            log("Retrying after HTTP ${errorResponse.statusCode}")
            // Not if the reader has gone to another page meanwhile.
            view.postDelayed({ if (pageUrl == url) view.reload() }, SERVER_ERROR_RETRY_MILLIS)
            return
        }
        retriedUrl = null
        reportError(httpError(url, errorResponse.statusCode, errorResponse.reasonPhrase.orEmpty()))
    }

    /** Never loads a page with a bad certificate, as WebView's default, but says why. */
    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        if (error.url == pageUrl) reportError(sslError(error.url, error.primaryError))
    }

    override fun onPageFinished(view: WebView, url: String) {
        log("Page finished in ${System.currentTimeMillis() - startedAt} ms, ${blocked.get()} requests blocked, filters ${if (filtering) "on" else "off"}")
        onPageFinished()
    }

    /** Only logged: as before, the app closes when Android stops the process that draws the pages. */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        log("The page's process ${if (detail.didCrash()) "crashed" else "was stopped for memory"}")
        SessionLog.flush()
        return super.onRenderProcessGone(view, detail)
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        onNavigated(url, view.canGoBack())
    }
}

/**
 * Whether two hosts belong to the same site: equal, or one a subdomain of the other
 * (www.example.com and example.com). Different blogs on blogspot.com are different sites.
 */
internal fun sameSite(a: String, b: String): Boolean {
    val x = a.lowercase()
    val y = b.lowercase()
    return x == y || x.endsWith(".$y") || y.endsWith(".$x")
}

private const val SERVER_ERROR_RETRY_MILLIS = 2_000L

private val IMAGE_EXTENSIONS = listOf(".png", ".jpg", ".jpeg", ".gif", ".webp", ".avif", ".svg", ".ico")
private val FONT_EXTENSIONS = listOf(".woff", ".woff2", ".ttf", ".otf")

/**
 * WebView does not say what a request is for, so guess the adblock resource type
 * from the Accept header Chromium sends and the URL's file extension.
 */
internal fun resourceType(url: String, accept: String?): String {
    val path = url.substringBefore('#').substringBefore('?').lowercase()
    return when {
        accept.orEmpty().startsWith("text/css") || path.endsWith(".css") -> "stylesheet"
        accept.orEmpty().startsWith("image/") || IMAGE_EXTENSIONS.any(path::endsWith) -> "image"
        accept.orEmpty().startsWith("text/html") -> "sub_frame"
        path.endsWith(".js") || path.endsWith(".mjs") -> "script"
        FONT_EXTENSIONS.any(path::endsWith) -> "font"
        else -> "other"
    }
}
