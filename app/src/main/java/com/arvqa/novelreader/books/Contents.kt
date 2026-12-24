package com.arvqa.novelreader.books

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Url

/** A line of the contents menu. [depth] is how deep it is nested, and [file] its file's place in the book, or -1. */
class ContentsEntry(val title: String, val link: Link, val depth: Int, val file: Int)

/** The book's own table of contents as one list, or its files when it has none. */
fun contentsOf(book: Publication): List<ContentsEntry> {
    fun entries(links: List<Link>, depth: Int): List<ContentsEntry> = links.flatMap { link ->
        listOf(ContentsEntry(link.title?.trim().orEmpty().ifEmpty { "Untitled" }, link, depth, fileOf(book, link.url()))) + entries(link.children, depth + 1)
    }
    return entries(book.tableOfContents, 0).ifEmpty {
        book.readingOrder.mapIndexed { i, link -> ContentsEntry(link.title ?: "Section ${i + 1}", link, 0, i) }
    }
}

/** The place in the book of the file that [url] is in, or -1. */
fun fileOf(book: Publication, url: Url): Int {
    val file = url.removeFragment()
    return book.readingOrder.indexOfFirst { it.url().isEquivalent(file) }
}

/**
 * Which of the contents' entries is being read, as an index, or -1 for none. [files] are
 * the entries' files in order, and [file] the one being read. A file with several entries
 * counts as its first, and one with none belongs to the entry before it.
 */
internal fun currentEntry(files: List<Int>, file: Int): Int {
    val nearest = files.filter { it in 0..file }.maxOrNull() ?: return -1
    return files.indexOf(nearest)
}

/** The contents menu, scrolled to the entry at [current], which is marked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(entries: List<ContentsEntry>, current: Int, onPick: (Link) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text("Contents", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        LazyColumn(state = rememberLazyListState(current.coerceAtLeast(0))) {
            itemsIndexed(entries) { i, entry ->
                Text(
                    entry.title,
                    fontWeight = if (i == current) FontWeight.Bold else null,
                    color = if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(entry.link) }
                        .padding(start = (24 + 16 * entry.depth.coerceAtMost(5)).dp, top = 14.dp, end = 24.dp, bottom = 14.dp),
                )
                HorizontalDivider()
            }
        }
    }
}
