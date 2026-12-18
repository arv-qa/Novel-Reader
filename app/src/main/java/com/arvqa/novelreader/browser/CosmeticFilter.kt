package com.arvqa.novelreader.browser

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.arvqa.novelreader.adblock.FilterEngine

/**
 * Hides the filter lists' ad elements on every page. A script that runs before the
 * page's own scripts asks for the page's CSS over a message channel and adds it as a
 * style sheet, which also hides elements the page inserts later. Without WebView
 * support for both features, pages get network blocking only. Pages get no CSS
 * while [enabled] returns false.
 */
fun installCosmeticFilter(webView: WebView, filter: FilterEngine, enabled: () -> Boolean) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) ||
        !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    ) return
    val allOrigins = setOf("*")
    WebViewCompat.addWebMessageListener(webView, "nrCosmetic", allOrigins) { _, message, _, _, reply ->
        if (!enabled()) return@addWebMessageListener
        val css = filter.cosmeticCss(message.data ?: return@addWebMessageListener)
        if (css.isNotEmpty()) reply.postMessage(css)
    }
    WebViewCompat.addDocumentStartJavaScript(webView, COSMETIC_SCRIPT, allOrigins)
}

private const val COSMETIC_SCRIPT = """
nrCosmetic.onmessage = function (event) {
  var style = document.createElement('style');
  style.textContent = event.data;
  (document.head || document.documentElement).appendChild(style);
};
nrCosmetic.postMessage(location.href);
"""
