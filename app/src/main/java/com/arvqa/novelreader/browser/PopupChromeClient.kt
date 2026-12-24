package com.arvqa.novelreader.browser

import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView
import com.arvqa.novelreader.data.isWebUrl

/**
 * Stops pop-ups and dialog loops while [filtering] returns true (Clean Web).
 * A new window opens only for a tapped link to the same site, and then in the current view.
 * Each page gets at most [MAX_DIALOGS] alert or confirm dialogs.
 */
class PopupChromeClient(private val filtering: () -> Boolean) : WebChromeClient() {

    /** Called on the main thread with the page's favicon. */
    var onIcon: (url: String, icon: Bitmap) -> Unit = { _, _ -> }

    private var dialogPageUrl: String? = null
    private var dialogCount = 0

    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        // Only a tapped link says where the new window would go; window.open from script does not.
        val link = view.hitTestResult.takeIf { it.type == WebView.HitTestResult.SRC_ANCHOR_TYPE }?.extra
        val current = view.url?.let(Uri::parse)?.host
        val target = link?.let(Uri::parse)
        val allowed = !filtering() ||
            (isUserGesture && current != null && target?.host != null && sameSite(current, target.host!!))
        if (allowed && link != null && isWebUrl(link)) view.loadUrl(link)
        return false
    }

    override fun onReceivedIcon(view: WebView, icon: Bitmap) {
        view.url?.let { onIcon(it, icon) }
    }

    override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean =
        suppressDialog(url, result)

    override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean =
        suppressDialog(url, result)

    /** Returns true, after cancelling the dialog, once the page has shown its share. */
    private fun suppressDialog(url: String, result: JsResult): Boolean {
        if (url != dialogPageUrl) {
            dialogPageUrl = url
            dialogCount = 0
        }
        if (!filtering() || dialogCount++ < MAX_DIALOGS) return false
        result.cancel()
        return true
    }

    private companion object {
        const val MAX_DIALOGS = 2
    }
}
