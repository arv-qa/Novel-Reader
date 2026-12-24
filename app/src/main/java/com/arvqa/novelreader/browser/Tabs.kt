package com.arvqa.novelreader.browser

import android.os.Bundle
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.ScriptHandler
import com.arvqa.novelreader.feedback.SessionLog

/**
 * One browser tab. Its [webView] is null until the tab is shown, and again after it is
 * unloaded to save memory; [savedState] then keeps its Back and Forward list to reload from.
 * An [incognito] tab's pages use their own cookies and storage, and leave no history.
 */
class Tab(url: String = "", val incognito: Boolean = false) {
    var url by mutableStateOf(url)
    var title by mutableStateOf<String?>(null)
    var mode by mutableStateOf(BrowseMode.Normal)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var pageError by mutableStateOf<PageError?>(null)
    var webView by mutableStateOf<WebView?>(null)
    var client: CleanWebViewClient? = null
    var savedState: Bundle? = null

    /** The ad-hiding script, while the tab is in Clean Web; see [applyCosmeticScript]. */
    var cosmeticScript: ScriptHandler? = null

    /** Shows pages as a computer gets them; see [applyDesktopSite]. */
    var desktop by mutableStateOf(false)
    var desktopScript: ScriptHandler? = null

    /** Opens Reader Mode when the page that is loading has finished. */
    var readAfterLoad = false

    /** Logs what happens in this tab, unless it is [incognito], which leaves nothing on the phone. */
    fun log(message: String) {
        if (!incognito) SessionLog.log(message)
    }
}

/**
 * The open tabs in the order they were opened, and the selected one. Always holds at least
 * one tab. Closing the selected tab selects the one shown before it.
 */
class Tabs<T>(first: T) {
    val all = mutableStateListOf(first)

    var selected by mutableStateOf(first)
        private set

    /** The tabs, most recently shown first; tabs never shown come last. */
    val recent: List<T> get() = shown
    private val shown = mutableListOf(first)

    fun open(tab: T, select: Boolean) {
        all.add(tab)
        shown.add(tab)
        if (select) select(tab)
    }

    fun select(tab: T) {
        selected = tab
        shown.remove(tab)
        shown.add(0, tab)
    }

    /** Closes [tab], which must not be the only one. */
    fun close(tab: T) {
        require(all.size > 1) { "The last tab can't be closed" }
        all.remove(tab)
        shown.remove(tab)
        if (tab == selected) select(shown.first())
    }
}
