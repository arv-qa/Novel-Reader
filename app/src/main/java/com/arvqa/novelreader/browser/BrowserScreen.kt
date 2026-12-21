package com.arvqa.novelreader.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.arvqa.novelreader.R
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.Bookmark
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.HistoryEntry
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ChapterExtractor
import com.arvqa.novelreader.extract.ExtractionResult
import com.arvqa.novelreader.feedback.feedbackUrl
import com.arvqa.novelreader.about.AboutScreen
import com.arvqa.novelreader.backup.exportBackup
import com.arvqa.novelreader.backup.importBackup
import com.arvqa.novelreader.home.HomeBanner
import com.arvqa.novelreader.home.RecentSiteIcons
import com.arvqa.novelreader.home.RecentSites
import com.arvqa.novelreader.library.LibraryScreen
import com.arvqa.novelreader.reader.ReaderScreen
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
 * A site opens in the mode last chosen for it in the Browse Mode sheet.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(filterEngine: FilterEngine?, database: AppDatabase, settings: Settings, modifier: Modifier = Modifier) {
    val progress = database.chapterProgress()
    var address by rememberSaveable { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var pageUrl by rememberSaveable { mutableStateOf("") }
    var showLibrary by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var onHome by rememberSaveable { mutableStateOf(true) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var client by remember { mutableStateOf<CleanWebViewClient?>(null) }
    var mode by rememberSaveable { mutableStateOf(BrowseMode.Clean) }
    var showModes by remember { mutableStateOf(false) }
    // Reader Mode is open while chapter is set; mode stays the web mode underneath it.
    var chapter by remember { mutableStateOf<Chapter?>(null) }
    var startParagraph by remember { mutableIntStateOf(0) }
    var loadingChapter by remember { mutableStateOf(false) }
    var readAfterLoad by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<PageError?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recentSites = remember { RecentSites(context) }
    val pageKey = normalizeUrl(pageUrl)
    val bookmarked by remember(pageKey) { database.bookmarks().isSaved(pageKey) }.collectAsState(false)

    /** Opens [url] from the app's own UI, which counts as a user navigation, in its site's web mode. */
    fun load(url: String) {
        onHome = false
        mode = if (settings.modeFor(url) == BrowseMode.Normal) BrowseMode.Normal else BrowseMode.Clean
        client?.filtering = mode == BrowseMode.Clean
        client?.userNavigated()
        webView?.loadUrl(url)
    }

    fun leaveHome() {
        onHome = false
        address = pageUrl
    }

    /**
     * Extracts the chapter from the page as rendered, without fetching it again.
     * Right after a page load, [retries] gives pages that render the chapter text with
     * script after loading, such as wtr-lab, a few more tries half a second apart.
     */
    fun openReader(retries: Int = 0) {
        val view = webView ?: return
        loadingChapter = true
        view.evaluateJavascript("document.documentElement.outerHTML") { json ->
            val url = view.url.orEmpty()
            val html = JSONTokener(json).nextValue() as? String
            scope.launch {
                val result = html?.let { withContext(Dispatchers.Default) { ChapterExtractor.extract(it, url) } }
                    ?: ExtractionResult.Failed("This page has no content yet")
                if (result !is ExtractionResult.Success && retries > 0) {
                    delay(RETRY_DELAY_MS)
                    openReader(retries - 1)
                    return@launch
                }
                val extracted = when (result) {
                    is ExtractionResult.Success -> result.chapter
                    is ExtractionResult.LowConfidence -> result.chapter
                    is ExtractionResult.Failed -> {
                        Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
                        null
                    }
                }
                startParagraph = extracted?.let { progress.get(normalizeUrl(it.url))?.paragraphIndex } ?: 0
                loadingChapter = false
                chapter = extracted
            }
        }
    }

    BoxWithConstraints(modifier) {
        val topGap by animateDpAsState(if (onHome) maxHeight * 0.3f else 0.dp)
        Column {
            Spacer(Modifier.height(topGap))
            Row(Modifier.padding(horizontal = if (onHome) 0.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!onHome) {
                    IconButton(onClick = {
                        onHome = true
                        address = ""
                    }) {
                        Icon(painterResource(R.drawable.ic_home), contentDescription = "Home")
                    }
                }
                TextField(
                    value = address,
                    onValueChange = { address = it },
                    placeholder = { Text("Search or type a web address") },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { load(toUrl(address, settings.searchEngine)) }),
                    modifier = Modifier.weight(1f).padding(horizontal = if (onHome) 12.dp else 0.dp, vertical = 8.dp),
                )
                if (!onHome) {
                    IconButton(onClick = { webView?.reload() }) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Refresh")
                    }
                }
            }
            if (!onHome) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrowseModeChip(mode, onClick = { showModes = true })
                    MoreMenu(pageUrl, database, settings, onAbout = { showAbout = true })
                }
            }
            // Clip, because a WebView with no page yet fills its whole canvas, which in Compose
            // is not limited to its own bounds and hid the address bar above it.
            Box(Modifier.weight(1f).clipToBounds()) {
                if (filterEngine == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    AndroidView(
                        factory = { context ->
                            WebView(context).apply {
                                this.settings.javaScriptEnabled = true
                                this.settings.domStorageEnabled = true
                                this.settings.setSupportMultipleWindows(true)
                                // Some sites refuse in-app browsers, so the app looks like Chrome.
                                this.settings.userAgentString = chromeUserAgent(this.settings.userAgentString)
                                if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                                    WebSettingsCompat.setRequestedWithHeaderOriginAllowList(this.settings, emptySet())
                                }
                                val pageClient = CleanWebViewClient(filterEngine) { url, back ->
                                    if (!onHome) address = url
                                    pageUrl = url
                                    recentSites.visited(url)
                                    canGoBack = back
                                    canGoForward = this.canGoForward()
                                }
                                pageClient.filtering = mode == BrowseMode.Clean
                                pageClient.onPageFinished = {
                                    val reading = readAfterLoad || chapter != null
                                    if (settings.historyEnabled && pageUrl.startsWith("http")) {
                                        val entry = HistoryEntry(
                                            url = pageUrl,
                                            title = title,
                                            visitedAt = System.currentTimeMillis(),
                                            mode = (if (reading) BrowseMode.Reader else mode).name,
                                        )
                                        scope.launch { database.history().record(entry) }
                                    }
                                    if (readAfterLoad) {
                                        readAfterLoad = false
                                        openReader(retries = LOAD_RETRIES)
                                    }
                                }
                                pageClient.onPageError = { pageError = it }
                                webViewClient = pageClient
                                webChromeClient = PopupChromeClient { pageClient.filtering }.apply {
                                    onIcon = recentSites::saveIcon
                                }
                                installCosmeticFilter(this, filterEngine) { pageClient.filtering }
                                client = pageClient
                                webView = this
                            }
                        },
                        onRelease = { it.destroy() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                pageError?.let { error ->
                    ErrorPage(
                        error = error,
                        canGoBack = canGoBack,
                        onRetry = { load(error.url) },
                        onBack = { webView?.goBack() },
                        onOpen = ::load,
                        onSearch = { load(settings.searchEngine.searchUrl + URLEncoder.encode(it, "UTF-8")) },
                        onShowSitePage = { pageError = null },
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
                canGoBack = if (onHome) pageUrl.isNotEmpty() else canGoBack,
                canGoForward = canGoForward && !onHome,
                canBookmark = !onHome,
                bookmarked = bookmarked && !onHome,
                onBack = { if (onHome) leaveHome() else webView?.goBack() },
                onForward = { webView?.goForward() },
                onBookmark = {
                    scope.launch {
                        if (bookmarked) {
                            database.bookmarks().delete(pageKey)
                        } else if (pageUrl.isNotEmpty()) {
                            database.bookmarks().save(Bookmark(pageKey, pageUrl, webView?.title, System.currentTimeMillis()))
                        }
                    }
                },
                onLibrary = { showLibrary = true },
            )
        }
        if (onHome) {
            // The banner fills the space above the centred address bar, below the menu.
            val bannerHeight = (maxHeight * 0.3f - 60.dp).coerceAtMost(160.dp)
            if (bannerHeight >= 80.dp) {
                HomeBanner(Modifier.align(Alignment.TopCenter).padding(start = 16.dp, end = 16.dp, top = 52.dp).fillMaxWidth().height(bannerHeight))
            }
            MoreMenu(pageUrl, database, settings, onAbout = { showAbout = true }, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
        chapter?.let { current ->
            ReaderScreen(
                chapter = current,
                loading = loadingChapter,
                settings = settings,
                startParagraph = startParagraph,
                onProgress = { paragraph, percent ->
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
                },
                onBack = { chapter = null },
                onOpen = { url ->
                    readAfterLoad = true
                    loadingChapter = true
                    load(url)
                },
            )
        }
        if (showLibrary) {
            LibraryScreen(
                database = database,
                settings = settings,
                onContinue = { url ->
                    showLibrary = false
                    readAfterLoad = true
                    load(url)
                },
                onOpen = { url ->
                    showLibrary = false
                    load(url)
                },
                onBack = { showLibrary = false },
            )
        }
        if (showAbout) {
            AboutScreen(onBack = { showAbout = false })
        }
    }
    if (showModes) {
        BrowseModeSheet(
            current = mode,
            onSelect = { selected ->
                showModes = false
                settings.rememberMode(pageUrl, selected)
                if (selected == BrowseMode.Reader) {
                    openReader()
                } else if (selected != mode) {
                    mode = selected
                    client?.filtering = selected == BrowseMode.Clean
                    webView?.reload()
                }
            },
            onDismiss = { showModes = false },
        )
    }
    BackHandler(enabled = canGoBack) { webView?.goBack() }
    BackHandler(enabled = onHome && pageUrl.isNotEmpty()) { leaveHome() }
    BackHandler(enabled = chapter != null) { chapter = null }
    BackHandler(enabled = showLibrary) { showLibrary = false }
    BackHandler(enabled = showAbout) { showAbout = false }
}

/** Back up, Restore, Search engine, Send feedback and About, behind the three-dot button. */
@Composable
private fun MoreMenu(pageUrl: String, database: AppDatabase, settings: Settings, onAbout: () -> Unit, modifier: Modifier = Modifier) {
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
                toast(e.message.orEmpty())
            } catch (e: Exception) {
                toast("Couldn't read the backup: ${e.message}")
            }
        }
    }
    Box(modifier) {
        IconButton(onClick = { showMenu = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options")
        }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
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
                    val url = feedbackUrl(version, Build.VERSION.RELEASE, "${Build.MANUFACTURER} ${Build.MODEL}", pageUrl)
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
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

/** Back, Forward, Bookmark and Library, as in the mockup's Clean Web screen. */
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

/** Up to 4 seconds of retries after a page load, for chapter text rendered by script. */
private const val LOAD_RETRIES = 8
private const val RETRY_DELAY_MS = 500L

/** WebView's user agent without the "; wv" and "Version/4.0" marks that tell sites it is an in-app browser. */
internal fun chromeUserAgent(webViewAgent: String): String =
    webViewAgent.replace("; wv)", ")").replace(" Version/4.0", "")
