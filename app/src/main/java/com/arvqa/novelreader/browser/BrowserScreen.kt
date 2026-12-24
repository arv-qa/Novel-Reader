package com.arvqa.novelreader.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.Bookmark
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.Highlight
import com.arvqa.novelreader.data.HistoryEntry
import com.arvqa.novelreader.data.isWebUrl
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ChapterExtractor
import com.arvqa.novelreader.extract.ExtractionResult
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.feedback.feedbackUrl
import com.arvqa.novelreader.about.AboutScreen
import com.arvqa.novelreader.backup.exportBackup
import com.arvqa.novelreader.backup.importBackup
import com.arvqa.novelreader.books.isEpubDownload
import com.arvqa.novelreader.home.HomeBanner
import com.arvqa.novelreader.home.RecentSiteIcons
import com.arvqa.novelreader.home.RecentSites
import com.arvqa.novelreader.library.LibraryScreen
import com.arvqa.novelreader.offline.DownloadScreen
import com.arvqa.novelreader.offline.DownloadsScreen
import com.arvqa.novelreader.offline.Downloads
import com.arvqa.novelreader.offline.OfflineChapters
import com.arvqa.novelreader.reader.ReaderScreen
import com.arvqa.novelreader.reader.TEXT_AT_TOP_SCRIPT
import com.arvqa.novelreader.reader.blockAt
import com.arvqa.novelreader.reader.pickScript
import com.arvqa.novelreader.reader.scrollToTextScript
import com.arvqa.novelreader.reader.textOf
import com.arvqa.novelreader.settings.SearchEngine
import com.arvqa.novelreader.settings.SearchEngineDialog
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONTokener
import java.net.URLEncoder

/**
 * Address bar over a filtered WebView, with Reader Mode drawn over the page. The page
 * area waits until [filterEngine] has loaded. The home screen puts the address bar in the
 * middle with the recent sites below it, over the page, which stays loaded underneath.
 * A site opens in the mode last chosen for it with the mode buttons.
 * Each tab has its own WebView; the page area shows the selected tab's.
 * [downloads] is the offline library of whole novels. [onBooks] opens the Books section,
 * which covers this one while [shown] is false. A link in a book opens here through [link],
 * and [onLinkOpened] is called once it has. An EPUB the reader downloads here goes to
 * Books with [onAddBook].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    filterEngine: FilterEngine?,
    database: AppDatabase,
    settings: Settings,
    downloads: Downloads,
    shown: Boolean,
    onBooks: () -> Unit,
    link: String?,
    onLinkOpened: () -> Unit,
    onAddBook: (url: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = database.chapterProgress()
    val tabs = remember { Tabs(Tab()) }
    // Android keeps saved state on the phone, so an incognito tab's address is left out of it.
    val addressSaver = remember { Saver<String, String>(save = { if (tabs.selected.incognito) "" else it }, restore = { it }) }
    var address by rememberSaveable(stateSaver = addressSaver) { mutableStateOf("") }
    // Read in composition only; callbacks read tabs.selected, which may have changed since.
    val selectedTab = tabs.selected
    val pageUrl = selectedTab.url
    // Feedback goes to a public issue, so it doesn't name an incognito page.
    val feedbackPage = if (selectedTab.incognito) "" else pageUrl
    var showLibrary by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showTabs by remember { mutableStateOf(false) }
    // The EPUB a page wants to download, while the app asks whether to add it to Books.
    var epub by remember { mutableStateOf<String?>(null) }
    // The Download chapters screen is open for the chapter list at this address, with the novel's name.
    var download by remember { mutableStateOf<Pair<String, String?>?>(null) }
    // The Downloads screen is open. A chapter opened from it stays open over it, so Back returns to it.
    var showDownloads by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    // Showing Reader Mode where the chapter text is: the next tap on the page picks it.
    var picking by remember { mutableStateOf(false) }
    var linkMenu by remember { mutableStateOf<LinkMenu?>(null) }
    val incognitoSupported = remember { Incognito.supported }
    var onHome by rememberSaveable { mutableStateOf(true) }
    // Reader Mode is open while chapter is set; mode stays the web mode underneath it.
    var chapter by remember { mutableStateOf<Chapter?>(null) }
    var startParagraph by remember { mutableIntStateOf(0) }
    var loadingChapter by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recentSites = remember { RecentSites(context) }
    val offline = remember { OfflineChapters { (context.applicationContext as NovelReaderApp).folder.savedChapters } }
    LaunchedEffect(offline) { withContext(Dispatchers.IO) { offline.load() } }
    val savedChapters by offline.saved.collectAsState()
    val pageKey = normalizeUrl(pageUrl)
    val bookmarked by remember(pageKey) { database.bookmarks().isSaved(pageKey) }.collectAsState(false)

    /** Opens [url] from the app's own UI, which counts as a user navigation, in its site's web mode. */
    fun load(url: String) {
        // Only web addresses open here.
        if (!isWebUrl(url)) {
            loadingChapter = false
            return
        }
        val tab = tabs.selected
        onHome = false
        finding = false
        tab.mode = settings.modeFor(url)
        tab.client?.filtering = tab.mode == BrowseMode.Clean
        tab.webView?.let { applyCosmeticScript(it, tab) }
        tab.client?.userNavigated()
        tab.webView?.loadUrl(url)
    }

    fun leaveHome() {
        onHome = false
        address = tabs.selected.url
    }

    /** Shows the selected tab's page, or the home screen for a new tab. */
    fun showSelectedTab() {
        val url = tabs.selected.url
        onHome = url.isEmpty()
        address = url
        finding = false
        picking = false
        chapter = null
        loadingChapter = false
    }

    fun selectTab(tab: Tab) {
        tabs.select(tab)
        showSelectedTab()
    }

    /** Opens [url], or the home screen when it is empty, in a new tab, and in Reader Mode when [read]. */
    fun newTab(url: String = "", incognito: Boolean = false, inBackground: Boolean = false, read: Boolean = false) {
        val tab = Tab(url, incognito).apply {
            if (url.isNotEmpty()) mode = settings.modeFor(url)
            readAfterLoad = read
        }
        tabs.open(tab, select = !inBackground)
        if (!inBackground) showSelectedTab()
    }

    fun closeTab(tab: Tab) {
        val wasSelected = tab === tabs.selected
        // There is always a tab, so closing the last one leaves a new one.
        if (tabs.all.size == 1) tabs.open(Tab(), select = true)
        tabs.close(tab)
        tab.webView?.let(::destroyWebView)
        if (tab.incognito && tabs.all.none { it.incognito }) Incognito.clear()
        if (wasSelected) showSelectedTab()
    }

    /** Destroys [tab]'s page to free its memory, keeping its Back and Forward list to reload it. */
    fun unload(tab: Tab) {
        val view = tab.webView ?: return
        tab.savedState = Bundle().also { view.saveState(it) }
        tab.webView = null
        tab.client = null
        destroyWebView(view)
    }

    /**
     * Opens the chapter at [url] in Reader Mode: its downloaded copy when there is one, otherwise
     * its web page. With [downloadedOnly], a chapter that isn't downloaded is not opened at all.
     */
    fun read(url: String, downloadedOnly: Boolean = false) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { downloads.open(url) }
            if (saved == null && downloadedOnly) {
                loadingChapter = false
                Toast.makeText(context, "That chapter isn't downloaded", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (saved == null) {
                tabs.selected.readAfterLoad = true
                load(url)
                return@launch
            }
            tabs.selected.log("Reader: downloaded copy")
            startParagraph = progress.get(normalizeUrl(saved.url))?.paragraphIndex ?: 0
            loadingChapter = false
            chapter = saved
        }
    }

    /**
     * Extracts the chapter from the page as rendered, without fetching it again.
     * Right after a page load, [retries] gives pages that render the chapter text with
     * script after loading, such as wtr-lab, a few more tries half a second apart.
     */
    fun openReader(retries: Int = 0) {
        val tab = tabs.selected
        val view = tab.webView ?: return
        val start = System.currentTimeMillis()
        loadingChapter = true
        view.evaluateJavascript(TEXT_AT_TOP_SCRIPT) { topJson ->
            val textAtTop = JSONTokener(topJson).nextValue() as? String ?: ""
            view.evaluateJavascript("document.documentElement.outerHTML") { json ->
                val url = view.url.orEmpty()
                val html = JSONTokener(json).nextValue() as? String
                scope.launch {
                    val result = html?.let { withContext(Dispatchers.Default) { ChapterExtractor.extract(it, url, settings.readerSelectorFor(url)) } }
                        ?: ExtractionResult.Failed("This page has no content yet")
                    if (result !is ExtractionResult.Success && retries > 0) {
                        delay(RETRY_DELAY_MS)
                        openReader(retries - 1)
                        return@launch
                    }
                    val extracted = when (result) {
                        is ExtractionResult.Success -> result.chapter
                        is ExtractionResult.LowConfidence -> {
                            Toast.makeText(context, "${result.reason}. If text is missing, switch back to the web page.", Toast.LENGTH_LONG).show()
                            result.chapter
                        }
                        is ExtractionResult.Failed -> {
                            Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
                            null
                        }
                    }
                    val reason = (result as? ExtractionResult.LowConfidence)?.reason ?: (result as? ExtractionResult.Failed)?.reason
                    tab.log("Reader: ${result::class.simpleName}, ${extracted?.blocks?.size ?: 0} blocks, next ${extracted?.nextUrl != null}${reason?.let { ", $it" }.orEmpty()}, in ${System.currentTimeMillis() - start} ms")
                    // A page scrolled down opens Reader Mode at the same text, otherwise at the saved place.
                    startParagraph = extracted?.let { blockAt(it.blocks.map(::textOf), textAtTop) }
                        ?: extracted?.let { progress.get(normalizeUrl(it.url))?.paragraphIndex } ?: 0
                    loadingChapter = false
                    chapter = extracted
                }
            }
        }
    }

    /** Opens a GitHub issue about how Reader Mode reads this page, with the page's outline but none of its text. */
    fun reportExtraction() {
        val view = tabs.selected.webView ?: return
        val url = view.url.orEmpty()
        // An incognito page isn't named in a public issue.
        val reportUrl = if (tabs.selected.incognito) "" else url
        view.evaluateJavascript("document.documentElement.outerHTML") { json ->
            val html = JSONTokener(json).nextValue() as? String ?: return@evaluateJavascript
            scope.launch {
                val outline = withContext(Dispatchers.Default) { ChapterExtractor.outline(html, url, settings.readerSelectorFor(url)) }
                val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                val report = feedbackUrl(
                    version, Build.VERSION.RELEASE, "${Build.MANUFACTURER} ${Build.MODEL}", reportUrl, SessionLog.lines(),
                    title = "Reader: ${Uri.parse(reportUrl).host.orEmpty()}", details = outline,
                )
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(report)))
            }
        }
    }

    /** Checks the page as a novel's chapter list, unless it is in the offline library already, and shows what the check finds. */
    fun startDownload() {
        val tab = tabs.selected
        downloads.check(tab.url, tab.title, again = false)
        download = tab.url to tab.title
    }

    /** Closes Reader Mode so the next tap on the page shows where the chapter text is. */
    fun startPicking() {
        chapter = null
        finding = false
        picking = true
    }

    /**
     * Finds the chapter text at a tap, given as fractions of the page's size, and when
     * Reader Mode can read it there, keeps the place for the site and opens Reader Mode.
     */
    fun pickAt(x: Float, y: Float) {
        val view = tabs.selected.webView ?: return
        val url = view.url.orEmpty()
        view.evaluateJavascript(pickScript(x, y)) { selectorJson ->
            val selector = JSONTokener(selectorJson).nextValue() as? String
            view.evaluateJavascript("document.documentElement.outerHTML") { json ->
                val html = JSONTokener(json).nextValue() as? String
                scope.launch {
                    val result = if (selector.isNullOrEmpty() || html == null) null
                    else withContext(Dispatchers.Default) { ChapterExtractor.extract(html, url, selector) }
                    tabs.selected.log("Pick: ${result?.let { it::class.simpleName } ?: "nothing"}")
                    if (result == null || result is ExtractionResult.Failed) {
                        Toast.makeText(context, "No chapter text there. Tap a paragraph of the chapter.", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    settings.setReaderSelector(url, selector)
                    picking = false
                    openReader()
                }
            }
        }
    }

    /** Switches the selected tab to [selected], or opens Reader Mode over it. */
    fun selectMode(selected: BrowseMode) {
        val tab = tabs.selected
        tab.log("Mode: $selected")
        // An incognito tab leaves no trace, so its choice is not kept for the site.
        if (!tab.incognito) settings.rememberMode(tab.url, selected)
        if (selected == BrowseMode.Reader) {
            openReader()
        } else if (selected != tab.mode) {
            tab.mode = selected
            tab.client?.filtering = selected == BrowseMode.Clean
            tab.webView?.let {
                applyCosmeticScript(it, tab)
                it.reload()
            }
        }
    }

    /** Turns Desktop site on or off for the selected tab and reloads its page. */
    fun toggleDesktopSite() {
        val tab = tabs.selected
        tab.desktop = !tab.desktop
        tab.log("Desktop site: ${tab.desktop}")
        tab.webView?.let {
            applyDesktopSite(it, tab)
            it.reload()
        }
    }

    /** Makes [tab]'s WebView and loads its page, from its saved Back and Forward list if it was unloaded. */
    fun createWebView(tab: Tab, filterEngine: FilterEngine) {
        tab.webView = WebView(context).apply {
            if (tab.incognito) Incognito.use(this)
            this.settings.javaScriptEnabled = true
            this.settings.domStorageEnabled = true
            this.settings.setSupportMultipleWindows(true)
            // Some sites refuse in-app browsers, so the app looks like Chrome.
            tab.desktopScript = null // It belonged to the tab's last WebView, if it had one.
            applyDesktopSite(this, tab)
            val pageClient = CleanWebViewClient(filterEngine) { url, back ->
                if (tab === tabs.selected && !onHome) address = url
                tab.url = url
                if (!tab.incognito) recentSites.visited(url)
                tab.canGoBack = back
                tab.canGoForward = this.canGoForward()
            }
            pageClient.log = { message -> tab.log(message) }
            pageClient.filtering = tab.mode == BrowseMode.Clean
            pageClient.onPageFinished = {
                tab.title = title
                val reading = tab.readAfterLoad || (tab === tabs.selected && chapter != null)
                if (settings.historyEnabled && !tab.incognito && tab.url.startsWith("http")) {
                    val entry = HistoryEntry(
                        url = tab.url,
                        title = title,
                        visitedAt = System.currentTimeMillis(),
                        mode = (if (reading) BrowseMode.Reader else tab.mode).name,
                    )
                    scope.launch { database.history().record(entry) }
                }
                if (tab.readAfterLoad) {
                    tab.readAfterLoad = false
                    if (tab === tabs.selected) openReader(retries = LOAD_RETRIES)
                }
            }
            pageClient.onPageError = {
                if (it != null) tab.log("Page error: ${it.title} (${it.detail})")
                tab.pageError = it
                // A chapter saved for offline reading opens in Reader Mode when its page can't load.
                if (it != null && tab === tabs.selected && !tab.incognito && offline.isSaved(it.url)) {
                    tab.readAfterLoad = false
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { offline.get(it.url) } ?: return@launch
                        SessionLog.log("Reader: saved copy")
                        startParagraph = progress.get(normalizeUrl(saved.url))?.paragraphIndex ?: 0
                        loadingChapter = false
                        chapter = saved
                    }
                }
            }
            webViewClient = pageClient
            webChromeClient = PopupChromeClient { pageClient.filtering }.apply {
                if (!tab.incognito) onIcon = recentSites::saveIcon
            }
            installCosmeticFilter(this, filterEngine) { pageClient.filtering }
            tab.cosmeticScript = null // It belonged to the tab's last WebView, if it had one.
            applyCosmeticScript(this, tab)
            setOnLongClickListener {
                val hit = hitTestResult
                if (hit.type != WebView.HitTestResult.SRC_ANCHOR_TYPE || hit.extra == null) return@setOnLongClickListener false
                linkMenu = LinkMenu(hit.extra!!, fromPage = true)
                true
            }
            // Not in an incognito tab, as the book would stay in the library.
            if (!tab.incognito) {
                setDownloadListener { url, _, disposition, type, _ ->
                    if (!isEpubDownload(url, disposition, type)) return@setDownloadListener
                    if (isWebUrl(url)) epub = url else Toast.makeText(context, "This site's download can't be added to Books", Toast.LENGTH_LONG).show()
                }
            }
            tab.client = pageClient
            val saved = tab.savedState
            tab.savedState = null
            if (saved != null) {
                restoreState(saved)
            } else if (isWebUrl(tab.url)) {
                pageClient.userNavigated()
                loadUrl(tab.url)
            }
        }
    }

    LaunchedEffect(link) {
        newTab(link ?: return@LaunchedEffect)
        onLinkOpened()
    }

    // Only the selected tab's page runs, and only while the browser shows. The others pause, and all but the most recently
    // shown are unloaded, to keep memory low on the reference phones.
    LaunchedEffect(filterEngine, selectedTab, shown) {
        val engine = filterEngine ?: return@LaunchedEffect
        if (selectedTab.webView == null) createWebView(selectedTab, engine)
        tabs.recent.forEach { if (it === selectedTab && shown) it.webView?.onResume() else it.webView?.onPause() }
        tabs.recent.filter { it.webView != null }.drop(MAX_LIVE_TABS).forEach(::unload)
    }
    DisposableEffect(Unit) {
        onDispose { tabs.all.forEach { tab -> tab.webView?.let(::destroyWebView) } }
    }

    // Keeps incognito pages out of the recent apps preview, which also stops screenshots of them.
    // The tabs screen names them too.
    val window = LocalActivity.current?.window
    val hidden = shown && (selectedTab.incognito || (showTabs && tabs.all.any { it.incognito }))
    DisposableEffect(window, hidden) {
        if (hidden) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    BoxWithConstraints(modifier) {
        val topGap by animateDpAsState(if (onHome) maxHeight * 0.3f else 0.dp)
        Column {
            Spacer(Modifier.height(topGap))
            Row(Modifier.padding(horizontal = if (onHome) 0.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!onHome) {
                    IconButton(onClick = {
                        onHome = true
                        finding = false
                        address = ""
                    }) {
                        Icon(painterResource(R.drawable.ic_home), contentDescription = "Home")
                    }
                }
                TextField(
                    value = address,
                    onValueChange = { address = it },
                    placeholder = { Text(if (selectedTab.incognito) "Incognito: search or type a web address" else "Search or type a web address") },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = if (selectedTab.incognito) {
                        TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedContainerColor = INCOGNITO_BAR,
                            unfocusedContainerColor = INCOGNITO_BAR,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedPlaceholderColor = Color.LightGray,
                            unfocusedPlaceholderColor = Color.LightGray,
                        )
                    } else {
                        TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent)
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { load(toUrl(address, settings.searchEngine)) }),
                    modifier = Modifier.weight(1f).padding(horizontal = if (onHome) 12.dp else 0.dp, vertical = 8.dp),
                )
                if (!onHome) {
                    IconButton(onClick = { selectedTab.webView?.reload() }) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Refresh")
                    }
                    TabsButton(tabs.all.size, onClick = { showTabs = true })
                }
            }
            val findView = selectedTab.webView
            if (!onHome && finding && findView != null) {
                WebFindBar(findView, onClose = { finding = false })
            } else if (!onHome) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrowseModeButtons(selectedTab.mode, onSelect = ::selectMode, modifier = Modifier.weight(1f))
                    // Not in an incognito tab, which leaves nothing on the phone.
                    if (!selectedTab.incognito && pageUrl.startsWith("http")) {
                        IconButton(onClick = ::startDownload) {
                            Icon(painterResource(R.drawable.ic_download), contentDescription = "Download chapters")
                        }
                    }
                    MoreMenu(
                        feedbackPage, database, settings, onAbout = { showAbout = true }, onFind = { finding = true },
                        onReportReader = ::reportExtraction,
                        onPickText = if (selectedTab.incognito) null else ::startPicking,
                        desktopSite = selectedTab.desktop,
                        onDesktopSite = ::toggleDesktopSite,
                    )
                }
            }
            // Clip, because a WebView with no page yet fills its whole canvas, which in Compose
            // is not limited to its own bounds and hid the address bar above it.
            Box(Modifier.weight(1f).clipToBounds()) {
                if (filterEngine == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    // Holds the selected tab's WebView; the others wait outside the view tree.
                    AndroidView(
                        factory = ::FrameLayout,
                        update = { frame ->
                            val view = selectedTab.webView
                            if (frame.getChildAt(0) !== view) {
                                frame.removeAllViews()
                                if (view != null) {
                                    (view.parent as? ViewGroup)?.removeView(view)
                                    frame.addView(view)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (picking && !onHome) {
                    PickOverlay(onPick = ::pickAt, onCancel = { picking = false })
                }
                selectedTab.pageError?.let { error ->
                    ErrorPage(
                        error = error,
                        canGoBack = selectedTab.canGoBack,
                        onRetry = { load(error.url) },
                        onBack = { selectedTab.webView?.goBack() },
                        onOpen = ::load,
                        onSearch = { load(settings.searchEngine.searchUrl + URLEncoder.encode(it, "UTF-8")) },
                        onShowSitePage = { selectedTab.pageError = null },
                    )
                }
                if (onHome) {
                    // A Surface takes the touches, so none reach the page underneath.
                    Surface(Modifier.fillMaxSize()) {
                        RecentSiteIcons(recentSites, onOpen = ::load)
                    }
                }
            }
            // On the home screen, Back returns to the page and the page's own controls are off.
            BottomBar(
                canGoBack = if (onHome) pageUrl.isNotEmpty() else selectedTab.canGoBack,
                canGoForward = selectedTab.canGoForward && !onHome,
                canBookmark = !onHome,
                bookmarked = bookmarked && !onHome,
                onBack = { if (onHome) leaveHome() else selectedTab.webView?.goBack() },
                onForward = { selectedTab.webView?.goForward() },
                onBookmark = {
                    scope.launch {
                        if (bookmarked) {
                            database.bookmarks().delete(pageKey)
                        } else if (pageUrl.isNotEmpty()) {
                            database.bookmarks().save(Bookmark(pageKey, pageUrl, selectedTab.webView?.title, System.currentTimeMillis()))
                        }
                    }
                },
                onLibrary = { showLibrary = true },
                onDownloads = { showDownloads = true },
                onBooks = onBooks,
            )
        }
        if (onHome) {
            // The banner fills the space above the centred address bar, below the menu.
            val bannerHeight = (maxHeight * 0.3f - 60.dp).coerceAtMost(160.dp)
            if (bannerHeight >= 80.dp) {
                HomeBanner(Modifier.align(Alignment.TopCenter).padding(start = 16.dp, end = 16.dp, top = 52.dp).fillMaxWidth().height(bannerHeight))
            }
            Row(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                TabsButton(tabs.all.size, onClick = { showTabs = true })
                MoreMenu(feedbackPage, database, settings, onAbout = { showAbout = true })
            }
        }
        chapter?.let { current ->
            val highlights by remember(current.url) { database.highlights().forChapter(normalizeUrl(current.url)) }
                .collectAsState(emptyList())
            ReaderScreen(
                chapter = current,
                loading = loadingChapter,
                settings = settings,
                startParagraph = startParagraph,
                saveProgress = !selectedTab.incognito,
                onProgress = { paragraph, percent ->
                    if (!tabs.selected.incognito) {
                        scope.launch {
                            progress.save(
                                ChapterProgress(
                                    chapterUrl = normalizeUrl(current.url),
                                    siteDomain = Uri.parse(current.url).host.orEmpty(),
                                    novelTitle = current.novelTitle,
                                    chapterTitle = current.chapterTitle,
                                    paragraphIndex = paragraph,
                                    percent = percent,
                                    updatedAt = System.currentTimeMillis(),
                                ),
                            )
                        }
                    }
                },
                onBack = { chapter = null },
                onReport = ::reportExtraction,
                onPickText = if (selectedTab.incognito) null else ::startPicking,
                saved = savedChapters.any { normalizeUrl(it.url) == normalizeUrl(current.url) },
                onSaveOffline = { saved: Boolean ->
                    scope.launch(Dispatchers.IO) {
                        if (saved) offline.remove(listOf(current.url)) else offline.save(current)
                    }
                    Unit
                }.takeIf { !selectedTab.incognito },
                onForgetPick = {
                    settings.setReaderSelector(current.url, null)
                    openReader()
                }.takeIf { settings.readerSelectorFor(current.url) != null },
                onClose = { url, text ->
                    val view = tabs.selected.webView
                    if (view != null && normalizeUrl(view.url.orEmpty()) == normalizeUrl(url)) {
                        view.evaluateJavascript(scrollToTextScript(text), null)
                    }
                },
                onOpen = { url ->
                    loadingChapter = true
                    // Reading from the Downloads screen never leaves the downloaded chapters.
                    read(url, downloadedOnly = showDownloads)
                },
                highlights = highlights,
                // Not in an incognito tab, which leaves nothing on the phone.
                onHighlight = { highlight: Highlight ->
                    scope.launch { database.highlights().insert(highlight) }
                    Unit
                }.takeIf { !selectedTab.incognito },
                onRemoveHighlights = { scope.launch { database.highlights().delete(it) } },
            )
        }
        if (showLibrary) {
            LibraryScreen(
                database = database,
                settings = settings,
                onContinue = { url ->
                    showLibrary = false
                    read(url)
                },
                onOpen = { url ->
                    showLibrary = false
                    load(url)
                },
                onMore = { url, read -> linkMenu = LinkMenu(url, fromPage = false, read = read) },
                offline = savedChapters,
                onRemoveOffline = { urls -> scope.launch(Dispatchers.IO) { offline.remove(urls) } },
                onDownload = { download = it to null },
                onBack = { showLibrary = false },
            )
        }
        // A chapter opened from the Downloads screen covers it until Back.
        val readingDownloads = showDownloads && chapter != null
        if (showDownloads && !readingDownloads) {
            DownloadsScreen(downloads, onOpen = { download = it to null }, onBack = { showDownloads = false })
        }
        download?.takeIf { !readingDownloads }?.let { (indexUrl, title) ->
            DownloadScreen(
                downloads = downloads,
                settings = settings,
                indexUrl = indexUrl,
                title = title,
                onRead = { url ->
                    if (showDownloads) {
                        read(url, downloadedOnly = true)
                    } else {
                        download = null
                        showLibrary = false
                        read(url)
                    }
                },
                onBack = { download = null },
            )
        }
        if (showAbout) {
            AboutScreen(onBack = { showAbout = false })
        }
        if (showTabs) {
            TabsScreen(
                tabs = tabs.all,
                selected = selectedTab,
                incognitoSupported = incognitoSupported,
                onSelect = { tab ->
                    showTabs = false
                    selectTab(tab)
                },
                onClose = ::closeTab,
                onNewTab = { incognito ->
                    showTabs = false
                    newTab(incognito = incognito)
                },
                onBack = { showTabs = false },
            )
        }
    }
    epub?.let { url ->
        AlertDialog(
            onDismissRequest = { epub = null },
            title = { Text("Add to Books?") },
            text = { Text("This download is an EPUB book. The app can keep a copy and add it to your library.") },
            confirmButton = {
                TextButton(onClick = {
                    epub = null
                    onAddBook(url)
                }) { Text("Add to Books") }
            },
            dismissButton = { TextButton(onClick = { epub = null }) { Text("Cancel") } },
        )
    }

    linkMenu?.let { menu ->
        LinkSheet(
            menu.url,
            // A page in an incognito tab opens its links in incognito tabs, so they leave no trace either.
            privateOnly = menu.fromPage && selectedTab.incognito,
            canOpenInBackground = menu.fromPage,
            incognitoSupported = incognitoSupported,
            onOpen = { target ->
                linkMenu = null
                showLibrary = false
                val incognito = target == LinkTarget.Incognito || (menu.fromPage && tabs.selected.incognito)
                newTab(menu.url, incognito = incognito, inBackground = target == LinkTarget.Background, read = menu.read)
                if (target == LinkTarget.Background) Toast.makeText(context, "Opened in a background tab", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { linkMenu = null },
        )
    }
    BackHandler(enabled = selectedTab.canGoBack) { tabs.selected.webView?.goBack() }
    BackHandler(enabled = onHome && pageUrl.isNotEmpty()) { leaveHome() }
    // Back on a new tab's home screen closes it and returns to the tab shown before.
    BackHandler(enabled = onHome && pageUrl.isEmpty() && tabs.all.size > 1) { closeTab(tabs.selected) }
    BackHandler(enabled = chapter != null) { chapter = null }
    BackHandler(enabled = showLibrary) { showLibrary = false }
    BackHandler(enabled = showDownloads && chapter == null) { showDownloads = false }
    BackHandler(enabled = download != null && !(showDownloads && chapter != null)) { download = null }
    BackHandler(enabled = showAbout) { showAbout = false }
    BackHandler(enabled = showTabs) { showTabs = false }
    BackHandler(enabled = finding && !onHome) { finding = false }
    BackHandler(enabled = picking && !onHome) { picking = false }
}

/**
 * Find in page, Show Reader the chapter text and Report a Reader problem (on a page only), Back up, Restore, Search engine,
 * Send feedback and About, behind the three-dot button.
 */
@Composable
private fun MoreMenu(
    pageUrl: String,
    database: AppDatabase,
    settings: Settings,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
    onFind: (() -> Unit)? = null,
    onReportReader: (() -> Unit)? = null,
    onPickText: (() -> Unit)? = null,
    desktopSite: Boolean = false,
    onDesktopSite: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showMenu by remember { mutableStateOf(false) }
    var showSearchEngines by remember { mutableStateOf(false) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    // The Storage Access Framework picks the file, so no storage permission is needed.
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = exportBackup(database, settings)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(text) }
                }
                toast("Backup saved")
            } catch (e: Exception) {
                SessionLog.log("Backup failed: ${e.javaClass.simpleName}: ${e.message}", e)
                toast("Couldn't save the backup: ${e.message}")
            }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                }
                importBackup(database, settings, text)
                toast("Backup restored")
            } catch (e: IllegalArgumentException) {
                SessionLog.log("Restore refused: ${e.message}")
                toast(e.message.orEmpty())
            } catch (e: Exception) {
                SessionLog.log("Restore failed: ${e.javaClass.simpleName}: ${e.message}", e)
                toast("Couldn't read the backup: ${e.message}")
            }
        }
    }
    Box(modifier) {
        IconButton(onClick = { showMenu = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options")
        }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            if (onFind != null) {
                DropdownMenuItem(
                    text = { Text("Find in page") },
                    onClick = {
                        showMenu = false
                        onFind()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Back up") },
                onClick = {
                    showMenu = false
                    backup.launch("novelreader-backup-${java.time.LocalDate.now()}.json")
                },
            )
            DropdownMenuItem(
                text = { Text("Restore from backup") },
                onClick = {
                    showMenu = false
                    restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                },
            )
            DropdownMenuItem(
                text = { Text("Search engine: ${settings.searchEngine.label}") },
                onClick = {
                    showMenu = false
                    showSearchEngines = true
                },
            )
            DropdownMenuItem(
                text = { Text("Send feedback") },
                onClick = {
                    showMenu = false
                    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                    val url = feedbackUrl(version, Build.VERSION.RELEASE, "${Build.MANUFACTURER} ${Build.MODEL}", pageUrl, SessionLog.lines())
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                },
            )
            if (onPickText != null) {
                DropdownMenuItem(
                    text = { Text("Show Reader the chapter text") },
                    onClick = {
                        showMenu = false
                        onPickText()
                    },
                )
            }
            if (onReportReader != null) {
                DropdownMenuItem(
                    text = { Text("Report a Reader problem") },
                    onClick = {
                        showMenu = false
                        onReportReader()
                    },
                )
            }
            if (onDesktopSite != null) {
                DropdownMenuItem(
                    text = { Text("Desktop site") },
                    trailingIcon = { Checkbox(checked = desktopSite, onCheckedChange = null) },
                    onClick = {
                        showMenu = false
                        onDesktopSite()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(if (settings.fullScreen) "Exit full screen" else "Full screen") },
                onClick = {
                    showMenu = false
                    settings.fullScreen = !settings.fullScreen
                },
            )
            DropdownMenuItem(
                text = { Text("About and updates") },
                onClick = {
                    showMenu = false
                    onAbout()
                },
            )
        }
    }
    if (showSearchEngines) {
        SearchEngineDialog(settings, onDismiss = { showSearchEngines = false })
    }
}

/** Back, Forward, Bookmark and Library, as in the mockup's Clean Web screen, Downloads and Books. */
@Composable
private fun BottomBar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    canBookmark: Boolean,
    bookmarked: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onBookmark: () -> Unit,
    onLibrary: () -> Unit,
    onDownloads: () -> Unit,
    onBooks: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        IconButton(onClick = onBack, enabled = canGoBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
        }
        IconButton(onClick = onForward, enabled = canGoForward) {
            Icon(painterResource(R.drawable.ic_arrow_forward), contentDescription = "Forward")
        }
        IconButton(onClick = onBookmark, enabled = canBookmark) {
            Icon(
                painterResource(if (bookmarked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border),
                contentDescription = if (bookmarked) "Remove bookmark" else "Bookmark this page",
            )
        }
        IconButton(onClick = onLibrary) {
            Icon(painterResource(R.drawable.ic_library), contentDescription = "Library")
        }
        IconButton(onClick = onDownloads) {
            Icon(painterResource(R.drawable.ic_offline_pin), contentDescription = "Downloads")
        }
        IconButton(onClick = onBooks) {
            Icon(painterResource(R.drawable.ic_book), contentDescription = "Books")
        }
    }
}

/**
 * Adds https:// when the user types a bare host. Anything that doesn't look like an
 * address, such as words with spaces or no dot, is searched with [engine] instead.
 */
internal fun toUrl(address: String, engine: SearchEngine): String {
    val trimmed = address.trim()
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
    val host = trimmed.substringBefore('/')
    val looksLikeAddress = trimmed.none { it.isWhitespace() } && host.contains('.') && !host.startsWith('.') && !host.endsWith('.')
    return if (looksLikeAddress) "https://$trimmed" else engine.searchUrl + URLEncoder.encode(trimmed, "UTF-8")
}

/** Removes [view] from the screen and frees it. */
private fun destroyWebView(view: WebView) {
    (view.parent as? ViewGroup)?.removeView(view)
    view.destroy()
}

/**
 * Tabs whose pages stay loaded: the one shown and the two shown before it. The rest are
 * unloaded and reload when shown, so many tabs don't use up memory on the reference phones.
 */
private const val MAX_LIVE_TABS = 3

private val INCOGNITO_BAR = Color(0xFF3C4043)

/** Up to 4 seconds of retries after a page load, for chapter text rendered by script. */
private const val LOAD_RETRIES = 8
private const val RETRY_DELAY_MS = 500L

/** WebView's user agent without the "; wv" and "Version/4.0" marks that tell sites it is an in-app browser. */
internal fun chromeUserAgent(webViewAgent: String): String =
    webViewAgent.replace("; wv)", ")").replace(" Version/4.0", "")

/** Over the page while picking: a note on what to do, and the next tap goes to [onPick] as fractions of the page's size. */
@Composable
private fun PickOverlay(onPick: (x: Float, y: Float) -> Unit, onCancel: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { onPick(it.x / size.width, it.y / size.height) }
            },
    ) {
        Surface(tonalElevation = 3.dp, shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Tap a paragraph of the chapter text.", Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    }
}
