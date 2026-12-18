package com.arvqa.novelreader.browser

import android.annotation.SuppressLint
import android.webkit.WebView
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.arvqa.novelreader.adblock.FilterEngine

/** Address bar over a filtered WebView. The page area waits until [filterEngine] has loaded. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(filterEngine: FilterEngine?, modifier: Modifier = Modifier) {
    var address by rememberSaveable { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var client by remember { mutableStateOf<CleanWebViewClient?>(null) }
    var mode by rememberSaveable { mutableStateOf(BrowseMode.Clean) }
    var showModes by remember { mutableStateOf(false) }

    Column(modifier) {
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
    if (showModes) {
        BrowseModeSheet(
            current = mode,
            onSelect = { selected ->
                showModes = false
                if (selected != mode) {
                    mode = selected
                    client?.filtering = selected == BrowseMode.Clean
                    webView?.reload()
                }
            },
            onDismiss = { showModes = false },
        )
    }
    BackHandler(enabled = canGoBack) { webView?.goBack() }
}

/** Adds https:// when the user types a bare host. */
internal fun toUrl(address: String): String {
    val trimmed = address.trim()
    return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
}
