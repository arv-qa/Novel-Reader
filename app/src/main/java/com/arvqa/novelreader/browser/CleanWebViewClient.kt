package com.arvqa.novelreader.browser

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.adblock.FilterRequest
import java.io.ByteArrayInputStream

/**
 * Blocks subresource requests that the filter lists match, so they never reach the network.
 * Turn [filtering] off for Normal Web.
 */
class CleanWebViewClient(
    private val filter: FilterEngine,
    private val onNavigated: (url: String, canGoBack: Boolean) -> Unit,
) : WebViewClient() {

    @Volatile
    var filtering = true

    /** Top-level page URL. Written on the main thread and WebView's IO threads, read on the IO threads. */
    @Volatile
    private var pageUrl = ""

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        if (request.isForMainFrame) {
            pageUrl = url
            return null
        }
        if (!filtering) return null
        val type = resourceType(url, request.requestHeaders["Accept"])
        if (!filter.shouldBlock(FilterRequest(url, pageUrl, type))) return null
        return WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
        pageUrl = url
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        onNavigated(url, view.canGoBack())
    }
}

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
