package com.arvqa.novelreader.browser

import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Shows [tab]'s pages as a computer would get them, or as a phone would when [Tab.desktop]
 * is off. Desktop pages get a computer's browser ID, a page 1024 pixels wide zoomed out
 * to fit the screen, and pinch zoom. Takes effect on the next page load.
 */
fun applyDesktopSite(webView: WebView, tab: Tab) {
    val phoneAgent = chromeUserAgent(WebSettings.getDefaultUserAgent(webView.context))
    webView.settings.apply {
        userAgentString = if (tab.desktop) desktopUserAgent(phoneAgent) else phoneAgent
        useWideViewPort = tab.desktop
        loadWithOverviewMode = tab.desktop
        builtInZoomControls = tab.desktop
        displayZoomControls = false
    }
    tab.desktopScript?.remove()
    tab.desktopScript = null
    // Responsive sites send phones and computers the same page, so its viewport is widened too.
    if (tab.desktop && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        tab.desktopScript = WebViewCompat.addDocumentStartJavaScript(webView, DESKTOP_VIEWPORT_SCRIPT, setOf("*"))
    }
}

/** [chromeAgent], Chrome on a phone, as Chrome on a Linux computer. */
internal fun desktopUserAgent(chromeAgent: String): String =
    chromeAgent.replace(Regex("""\(Linux; Android[^)]*\)"""), "(X11; Linux x86_64)").replace(" Mobile ", " ")

private const val DESKTOP_VIEWPORT_SCRIPT = """
document.addEventListener('DOMContentLoaded', function () {
  var meta = document.querySelector('meta[name=viewport]');
  if (!meta) {
    meta = document.createElement('meta');
    meta.name = 'viewport';
    document.head.appendChild(meta);
  }
  meta.content = 'width=1024, initial-scale=' + (screen.width / 1024);
});
"""
