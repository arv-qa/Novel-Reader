package com.arvqa.novelreader.browser

import android.annotation.SuppressLint
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.ChapterProgressDao
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ChapterExtractor
import com.arvqa.novelreader.extract.ExtractionResult
import com.arvqa.novelreader.reader.ReaderScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONTokener

/**
 * Address bar over a filtered WebView, with Reader Mode drawn over the page. The page
 * area waits until [filterEngine] has loaded.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(filterEngine: FilterEngine?, progress: ChapterProgressDao, modifier: Modifier = Modifier) {
    var address by rememberSaveable { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var client by remember { mutableStateOf<CleanWebViewClient?>(null) }
    var mode by rememberSaveable { mutableStateOf(BrowseMode.Clean) }
    var showModes by remember { mutableStateOf(false) }
    // Reader Mode is open while chapter is set; mode stays the web mode underneath it.
    var chapter by remember { mutableStateOf<Chapter?>(null) }
    var startParagraph by remember { mutableIntStateOf(0) }
    var loadingChapter by remember { mutableStateOf(false) }
    var readAfterLoad by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    /** Extracts the chapter from the page as rendered, without fetching it again. */
    fun openReader() {
        val view = webView ?: return
        loadingChapter = true
        view.evaluateJavascript("document.documentElement.outerHTML") { json ->
            val url = view.url.orEmpty()
            val html = JSONTokener(json).nextValue() as? String
            scope.launch {
                val result = html?.let { withContext(Dispatchers.Default) { ChapterExtractor.extract(it, url) } }
                    ?: ExtractionResult.Failed("This page has no content yet")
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

    Box(modifier) {
        Column {
            TextField(
                value = address,
                onValueChange = { address = it },
                placeholder = { Text("Enter a novel's web address") },
                singleLine = true,
                shape = RoundedCornerShape(50),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    client?.userNavigated()
                    webView?.loadUrl(toUrl(address))
                }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
            BrowseModeChip(mode, onClick = { showModes = true }, Modifier.padding(horizontal = 12.dp))
            if (filterEngine == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.setSupportMultipleWindows(true)
                            val pageClient = CleanWebViewClient(filterEngine) { url, back ->
                                address = url
                                canGoBack = back
                            }
                            pageClient.filtering = mode == BrowseMode.Clean
                            pageClient.onPageFinished = {
                                if (readAfterLoad) {
                                    readAfterLoad = false
                                    openReader()
                                }
                            }
                            webViewClient = pageClient
                            webChromeClient = PopupChromeClient { pageClient.filtering }
                            installCosmeticFilter(this, filterEngine) { pageClient.filtering }
                            client = pageClient
                            webView = this
                        }
                    },
                    onRelease = { it.destroy() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        chapter?.let { current ->
            ReaderScreen(
                chapter = current,
                loading = loadingChapter,
                startParagraph = startParagraph,
                onProgress = { paragraph, percent ->
                    scope.launch {
                        progress.save(ChapterProgress(normalizeUrl(current.url), paragraph, percent, System.currentTimeMillis()))
                    }
                },
                onBack = { chapter = null },
                onOpen = { url ->
                    readAfterLoad = true
                    loadingChapter = true
                    client?.userNavigated()
                    webView?.loadUrl(url)
                },
            )
        }
    }
    if (showModes) {
        BrowseModeSheet(
            current = mode,
            onSelect = { selected ->
                showModes = false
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
    BackHandler(enabled = chapter != null) { chapter = null }
}

/** Adds https:// when the user types a bare host. */
internal fun toUrl(address: String): String {
    val trimmed = address.trim()
    return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
}
