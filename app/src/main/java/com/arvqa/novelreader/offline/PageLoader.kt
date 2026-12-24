package com.arvqa.novelreader.offline

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.browser.CleanWebViewClient
import com.arvqa.novelreader.browser.chromeUserAgent
import org.json.JSONTokener
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val TIMEOUT_SECONDS = 45L
private const val SLOW_PAGE_MILLIS = 20_000L
private const val POLL_MILLIS = 500L
private const val MAX_POLLS = 10
private const val SHORT_PAGE_POLLS = 6
private const val SHORT_PAGE_CHARS = 1500
private const val CHALLENGE_WAIT_MILLIS = 3_000L
private const val CHALLENGE_WAITS = 6
private const val IDLE_MILLIS = 30_000L

/**
 * Renders pages for the downloader in a WebView that is never shown, so a chapter is
 * read from the page as the site's own scripts built it, as Reader Mode reads it. The
 * WebView filters ads as Clean Web does, loads no images, and shares the browser's
 * cookies, so a site the reader signed in to stays signed in. It is freed when no page
 * has been asked for in a while.
 */
class PageLoader(private val app: NovelReaderApp) {
    private val main = Handler(Looper.getMainLooper())

    // Everything below is used on the main thread only.
    private var view: WebView? = null
    private var client: CleanWebViewClient? = null
    private var waiting: CompletableFuture<Page>? = null
    private var settling = false
    private var status = 200
    private var retryAfter: Int? = null
    private val free = Runnable {
        view?.destroy()
        view = null
        client = null
    }

    /**
     * Loads [url] and returns the page once its text has stopped changing. Blocks for up
     * to a few minutes, so call it off the main thread, one page at a time.
     */
    fun load(url: String): Page {
        var page = await(url) { open(url, it) }
        // A check such as Cloudflare's passes by itself in a few seconds and then shows the page.
        var waits = 0
        while (page.status != 0 && isChallenge(page.html) && waits++ < CHALLENGE_WAITS) {
            Thread.sleep(CHALLENGE_WAIT_MILLIS)
            page = await(url) {
                settling = true
                settle(it)
            }
        }
        main.post {
            view?.stopLoading()
            main.postDelayed(free, IDLE_MILLIS)
        }
        return page
    }

    /** Runs [step] on the main thread and waits for the page it leads to. No answer in time counts as no connection. */
    private fun await(url: String, step: (CompletableFuture<Page>) -> Unit): Page {
        val result = CompletableFuture<Page>()
        main.post {
            waiting = result
            step(result)
        }
        return try {
            result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            main.post { if (waiting === result) waiting = null }
            Page(url, "", status = 0)
        }
    }

    private fun open(url: String, result: CompletableFuture<Page>) {
        if (result !== waiting) return
        main.removeCallbacks(free)
        val engine = app.filterEngine
        if (engine == null) {
            // The filter lists are still loading, just after the app started.
            main.postDelayed({ open(url, result) }, POLL_MILLIS)
            return
        }
        val view = view ?: create(engine)
        settling = false
        answered(200, null)
        client?.userNavigated()
        view.loadUrl(url)
        // A page that never finishes loading is read as far as it got.
        main.postDelayed({ startSettling(result) }, SLOW_PAGE_MILLIS)
    }

    private fun answered(status: Int, retryAfter: Int?) {
        this.status = status
        this.retryAfter = retryAfter
    }

    private fun startSettling(result: CompletableFuture<Page>?) {
        if (result == null || result !== waiting || settling) return
        settling = true
        settle(result)
    }

    /**
     * Waits until the page's text is the same length twice in a row, for pages that
     * draw the chapter with script after loading. A page with little text gets longer.
     */
    private fun settle(result: CompletableFuture<Page>, last: Int = -1, polls: Int = 0) {
        val view = view
        if (result !== waiting || view == null) return
        view.evaluateJavascript("document.body ? document.body.innerText.length : 0") { json ->
            val length = json?.toIntOrNull() ?: 0
            val stable = length == last && (length >= SHORT_PAGE_CHARS || polls >= SHORT_PAGE_POLLS)
            if (stable || polls >= MAX_POLLS) capture(result) else main.postDelayed({ settle(result, length, polls + 1) }, POLL_MILLIS)
        }
    }

    private fun capture(result: CompletableFuture<Page>) {
        val view = view
        if (result !== waiting || view == null) return
        view.evaluateJavascript("document.documentElement.outerHTML") { json ->
            if (result !== waiting) return@evaluateJavascript
            waiting = null
            val html = JSONTokener(json.orEmpty().ifEmpty { "null" }).nextValue() as? String
            result.complete(Page(view.url ?: "", html.orEmpty(), status, retryAfter))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(engine: FilterEngine): WebView = WebView(app).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.blockNetworkImage = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.userAgentString = chromeUserAgent(settings.userAgentString)
        // Android slows down the pages of a WebView that isn't on screen, unless told it matters.
        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        // Never on screen, so it has no size until given one, and pages lay out to it.
        layout(0, 0, 1080, 1920)
        val pageClient = object : CleanWebViewClient(engine, { _, _ -> }) {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // A new page, or a check reloading into the real one: posted before the request
                // goes out, so it runs before any error for this load.
                if (request.isForMainFrame) main.post { answered(200, null) }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                if (request.isForMainFrame) {
                    val wait = errorResponse.responseHeaders.orEmpty().entries.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
                    answered(errorResponse.statusCode, wait?.value?.trim()?.toIntOrNull())
                }
                // Not the browser's own retry: the downloader retries with its pacing.
            }
        }
        pageClient.log = {} // The downloader logs how each chapter went.
        pageClient.onPageFinished = { startSettling(waiting) }
        // An error that isn't the site's own answer means no connection.
        pageClient.onPageError = { if (it != null && status == 200) status = 0 }
        webViewClient = pageClient
        view = this
        client = pageClient
    }
}
