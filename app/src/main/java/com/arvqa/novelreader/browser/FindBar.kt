package com.arvqa.novelreader.browser

import android.webkit.WebView
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R

/**
 * Find in page on a web page: highlights every match of the typed text in [webView], shows
 * which match is selected and how many there are, and steps through them. The highlights
 * go when the bar closes.
 */
@Composable
fun WebFindBar(webView: WebView, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var query by remember { mutableStateOf("") }
    var current by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }

    DisposableEffect(webView) {
        webView.setFindListener { active, matches, done ->
            if (done) {
                current = if (matches == 0) 0 else active + 1
                total = matches
            }
        }
        onDispose {
            webView.setFindListener(null)
            webView.clearMatches()
        }
    }

    FindBar(
        query = query,
        onQueryChange = {
            query = it
            if (it.isEmpty()) {
                webView.clearMatches()
                current = 0
                total = 0
            } else {
                webView.findAllAsync(it)
            }
        },
        current = current,
        total = total,
        onPrevious = { webView.findNext(false) },
        onNext = { webView.findNext(true) },
        onClose = onClose,
        modifier = modifier,
    )
}

/** The find box, with the match count, previous and next match buttons and a close button. */
@Composable
fun FindBar(
    query: String,
    onQueryChange: (String) -> Unit,
    current: Int,
    total: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Row(modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("Find in page") },
            suffix = { if (query.isNotEmpty()) Text("$current/$total") },
            singleLine = true,
            shape = RoundedCornerShape(50),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (total > 0) onNext() }),
            modifier = Modifier.weight(1f).padding(vertical = 8.dp).focusRequester(focus),
        )
        // The chevrons point left and right, so turn them to point up and down.
        IconButton(onClick = onPrevious, enabled = total > 0) {
            Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = "Previous match", Modifier.rotate(90f))
        }
        IconButton(onClick = onNext, enabled = total > 0) {
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = "Next match", Modifier.rotate(90f))
        }
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Close find in page")
        }
    }
}
