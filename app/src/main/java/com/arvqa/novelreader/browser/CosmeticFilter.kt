package com.arvqa.novelreader.browser

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.arvqa.novelreader.adblock.FilterEngine
import org.json.JSONArray
import org.json.JSONObject

/**
 * Hides the filter lists' ad elements in Clean Web. A script that runs before the
 * page's own scripts asks for the page's CSS over a message channel and adds it as a
 * style sheet, which also hides elements the page inserts later. It then sends the
 * class and id names it sees, as the page builds, for the lists' generic rules.
 * Without WebView support for both features, pages get network blocking only.
 * Pages get no CSS while [enabled] returns false. [applyCosmeticScript] adds the script.
 */
fun installCosmeticFilter(webView: WebView, filter: FilterEngine, enabled: () -> Boolean) {
    if (!cosmeticSupported()) return
    WebViewCompat.addWebMessageListener(webView, "nrCosmetic", setOf("*")) { _, message, _, _, reply ->
        if (!enabled()) return@addWebMessageListener
        // A message that isn't the script's is ignored.
        val css = runCatching {
            val request = JSONObject(message.data!!)
            val url = request.getString("url")
            if (request.has("classes")) {
                filter.genericCss(url, request.getJSONArray("classes").strings(), request.getJSONArray("ids").strings())
            } else {
                filter.cosmeticCss(url)
            }
        }.getOrDefault("")
        if (css.isNotEmpty()) reply.postMessage(css)
    }
}

/**
 * Runs the script of [installCosmeticFilter] on [tab]'s pages in Clean Web only, as watching
 * a page as it builds slows it down. Takes effect on the next page load.
 */
fun applyCosmeticScript(webView: WebView, tab: Tab) {
    tab.cosmeticScript?.remove()
    tab.cosmeticScript = null
    if (tab.mode == BrowseMode.Clean && cosmeticSupported()) {
        tab.cosmeticScript = WebViewCompat.addDocumentStartJavaScript(webView, COSMETIC_SCRIPT, setOf("*"))
    }
}

private fun cosmeticSupported(): Boolean =
    WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
        WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }

// Messages are {"url"} for the page's own rules, then {"url", "classes", "ids"} with
// names not sent before, batched every 50 ms. Each reply is CSS to add.
private const val COSMETIC_SCRIPT = """
(function () {
  var channel = nrCosmetic, stringify = JSON.stringify.bind(JSON);
  var seenClasses = new Set(), seenIds = new Set(), classes = [], ids = [], queued = false;
  channel.onmessage = function (event) {
    var style = document.createElement('style');
    style.textContent = event.data;
    (document.head || document.documentElement).appendChild(style);
  };
  function send() {
    queued = false;
    channel.postMessage(stringify({ url: location.href, classes: classes, ids: ids }));
    classes = [];
    ids = [];
  }
  function note(el) {
    if (el.nodeType !== 1) return;
    var added = false;
    el.classList.forEach(function (c) {
      if (!seenClasses.has(c)) { seenClasses.add(c); classes.push(c); added = true; }
    });
    if (el.id && !seenIds.has(el.id)) { seenIds.add(el.id); ids.push(el.id); added = true; }
    if (added && !queued) { queued = true; setTimeout(send, 50); }
  }
  function scan(node) {
    note(node);
    if (node.querySelectorAll) node.querySelectorAll('[class],[id]').forEach(note);
  }
  channel.postMessage(stringify({ url: location.href }));
  if (document.documentElement) scan(document.documentElement);
  new MutationObserver(function (records) {
    records.forEach(function (r) {
      if (r.type === 'attributes') note(r.target); else r.addedNodes.forEach(scan);
    });
  }).observe(document,
    { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'id'] });
})();
"""
