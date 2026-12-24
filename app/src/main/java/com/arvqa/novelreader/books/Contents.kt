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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.data.BookMark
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

/**
 * The contents menu, scrolled to the entry at [current], which is marked, with the book's
 * bookmarks and highlights, its [marks], on tabs beside it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(
    entries: List<ContentsEntry>,
    current: Int,
    marks: List<BookMark>,
    onPick: (Link) -> Unit,
    onPickMark: (BookMark) -> Unit,
    onDeleteMark: (BookMark) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf("Contents", "Bookmarks", "Highlights").forEachIndexed { i, name ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(name) })
            }
        }
        if (tab == 1) {
            MarkList(marks.filter { it.color == null }, "Pages you bookmark in this book show up here.", onPickMark, onDeleteMark) { it.chapter }
            return@ModalBottomSheet
        }
        if (tab == 2) {
            MarkList(marks.filter { it.color != null }, "Press and hold text in the book to highlight it.", onPickMark, onDeleteMark) { it.chapter }
            return@ModalBottomSheet
        }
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
