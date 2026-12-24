package com.arvqa.novelreader.books

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.search.search

private const val MAX_RESULTS = 500

/** Finds text in [book]. The results stay while the book is open, so the reader can go through them. */
class BookSearch(private val book: Publication, private val scope: CoroutineScope) {
    var query by mutableStateOf("")
    val results = mutableStateListOf<Locator>()

    /** What came of the search, or null before one and while it runs. */
    var summary by mutableStateOf<String?>(null)
        private set
    var running by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start() {
        val text = query.trim()
        job?.cancel()
        results.clear()
        summary = null
        running = text.isNotEmpty()
        if (!running) return
        job = scope.launch {
            val chapters = withContext(Dispatchers.Default) { book.search(text) }
            while (chapters != null && results.size < MAX_RESULTS) {
                val found = withContext(Dispatchers.Default) { chapters.next() }.getOrNull() ?: break
                results += found.locators
            }
            chapters?.close()
            running = false
            summary = when {
                results.isEmpty() -> "Not found in this book."
                results.size >= MAX_RESULTS -> "The first ${results.size} results"
                results.size == 1 -> "1 result"
                else -> "${results.size} results"
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookSearchSheet(search: BookSearch, chapterOf: (Locator) -> String?, onPick: (Locator) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        OutlinedTextField(
            value = search.query,
            onValueChange = { search.query = it },
            placeholder = { Text("Search in this book") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search.start() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        )
        if (search.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        search.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) }
        // Grouped by file, which the results come in the order of.
        val chapters = search.results.groupBy { it.href.removeFragment().toString() }
        LazyColumn {
            chapters.forEach { (file, results) ->
                item(key = file) {
                    Text(
                        chapterOf(results.first()) ?: "Untitled",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 4.dp),
                    )
                }
                items(results) { result ->
                    Text(
                        buildAnnotatedString {
                            append(result.text.before.orEmpty().takeLast(60).trimStart())
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(result.text.highlight.orEmpty()) }
                            append(result.text.after.orEmpty().take(60).trimEnd())
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(result) }.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}
