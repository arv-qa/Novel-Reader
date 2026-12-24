package com.arvqa.novelreader.library

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.data.NovelStatus
import com.arvqa.novelreader.offline.SavedChapter
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.launch

/**
 * The novels being read (the latest chapter of each, from reading progress), the saved
 * pages and the pages visited, with a search box that filters all three by title or URL.
 * Novels have a [ReadingStatus], which the reader sets on each and can filter them by.
 * [onContinue] reopens a chapter in Reader Mode; [onOpen] opens a page. Pressing and holding
 * an entry calls [onMore], to open it in a new tab, with [read] for a novel. [offline] are
 * the chapters saved to read offline, by novel; they open like a novel's chapter, and
 * [onRemoveOffline] deletes saved chapters. The Offline tab lists the novels downloaded
 * with the download button first; [onDownload] opens one, by its chapter list's address.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    database: AppDatabase,
    settings: Settings,
    onContinue: (url: String) -> Unit,
    onOpen: (url: String) -> Unit,
    onMore: (url: String, read: Boolean) -> Unit,
    onBack: () -> Unit,
    offline: List<SavedChapter>,
    onRemoveOffline: (urls: List<String>) -> Unit,
    onDownload: (indexUrl: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val allNovels by remember { database.chapterProgress().novels() }.collectAsState(emptyList())
    val allBookmarks by remember { database.bookmarks().all() }.collectAsState(emptyList())
    val allHistory by remember { database.history().all() }.collectAsState(emptyList())
    val allDownloads by remember { database.offline().novels() }.collectAsState(emptyList())
    val statuses by remember { database.novelStatuses().all() }.collectAsState(emptyList())
    val statusOf = statuses.associate { (it.siteDomain to it.novelTitle) to ReadingStatus.from(it.status) }
    var statusFilter by rememberSaveable { mutableStateOf<ReadingStatus?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    fun status(novel: ChapterProgress) = statusOf[novel.siteDomain to novel.novelTitle.orEmpty()] ?: ReadingStatus.Reading
    val words = searchWords(query)
    val novels = allNovels.filter {
        matches(words, it.novelTitle, it.chapterTitle, it.chapterUrl) && (statusFilter == null || status(it) == statusFilter)
    }
    val bookmarks = allBookmarks.filter { matches(words, it.title, it.url) }
    val history = allHistory.filter { matches(words, it.title, it.url) }
    val downloads = allDownloads.filter { matches(words, it.novel.title, it.novel.indexUrl) }
    val offlineNovels = offline.filter { matches(words, it.novelTitle, it.chapterTitle, it.url) }
        .groupBy { it.novelTitle ?: Uri.parse(it.url).host.orEmpty() }
    val scope = rememberCoroutineScope()

    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to the browser")
                }
                Text("Library", style = MaterialTheme.typography.titleLarge)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search by title or address") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Novels") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Bookmarks") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("History") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Offline") })
            }
            if (tab == 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                ) {
                    (listOf(null) + ReadingStatus.entries).forEach { option ->
                        FilterChip(
                            selected = statusFilter == option,
                            onClick = { statusFilter = option },
                            label = { Text(option?.label ?: "All") },
                        )
                    }
                }
                if (novels.isEmpty()) {
                    Empty(if (query.isBlank() && statusFilter == null) "Novels you read in Reader Mode show up here." else "No novels match.")
                }
                LazyColumn {
                    items(novels, key = { it.chapterUrl }) { novel ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .combinedClickable(onLongClick = { onMore(novel.chapterUrl, true) }, onClick = { onContinue(novel.chapterUrl) })
                                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(novel.novelTitle ?: novel.siteDomain, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${novel.chapterTitle ?: "Last chapter"} · ${(novel.percent * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                StatusButton(status(novel)) { picked ->
                                    scope.launch {
                                        database.novelStatuses().save(
                                            NovelStatus(novel.siteDomain, novel.novelTitle.orEmpty(), picked.name, System.currentTimeMillis()),
                                        )
                                    }
                                }
                            }
                            FilledTonalButton(onClick = { onContinue(novel.chapterUrl) }) { Text("Continue") }
                            IconButton(onClick = {
                                scope.launch {
                                    database.chapterProgress().deleteNovel(novel.siteDomain, novel.novelTitle)
                                    database.novelStatuses().delete(novel.siteDomain, novel.novelTitle.orEmpty())
                                }
                            }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove from Library")
                            }
                        }
                        HorizontalDivider()
                    }
                }
            } else if (tab == 1) {
                if (bookmarks.isEmpty()) Empty(if (query.isBlank()) "Pages you bookmark show up here." else "No bookmarks match.")
                LazyColumn {
                    items(bookmarks, key = { it.key }) { bookmark ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(onLongClick = { onMore(bookmark.url, false) }, onClick = { onOpen(bookmark.url) })
                                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(bookmark.title ?: bookmark.url, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                                Text(bookmark.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { scope.launch { database.bookmarks().delete(bookmark.key) } }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove bookmark")
                            }
                        }
                        HorizontalDivider()
                    }
                }
            } else if (tab == 3) {
                if (offlineNovels.isEmpty() && downloads.isEmpty()) {
                    Empty(
                        if (query.isBlank()) "Novels you download with the download arrow under the address bar, and chapters you save in Reader Mode, show up here."
                        else "No saved chapters match.",
                    )
                }
                LazyColumn {
                    items(downloads, key = { "download:${it.novel.id}" }) { download ->
                        Column(Modifier.fillMaxWidth().clickable { onDownload(download.novel.indexUrl) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(download.novel.title ?: download.novel.siteDomain, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${download.verified} of ${download.total} chapters saved" + when (download.novel.intent) {
                                    DownloadIntent.Running -> " · Downloading"
                                    DownloadIntent.Paused -> " · Paused"
                                    else -> ""
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        HorizontalDivider()
                    }
                    offlineNovels.forEach { (novel, chapters) ->
                        item(key = "novel:$novel") {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, top = 8.dp)) {
                                Text(novel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                TextButton(onClick = { onRemoveOffline(chapters.map { it.url }) }) { Text("Delete all") }
                            }
                        }
                        items(chapters, key = { it.url }) { saved ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(onLongClick = { onMore(saved.url, true) }, onClick = { onContinue(saved.url) })
                                    .padding(start = 32.dp),
                            ) {
                                Text(
                                    saved.chapterTitle ?: saved.url,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onRemoveOffline(listOf(saved.url)) }) {
                                    Icon(painterResource(R.drawable.ic_close), contentDescription = "Delete the offline copy")
                                }
                            }
                        }
                        item(key = "divider:$novel") { HorizontalDivider() }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text("Record history", modifier = Modifier.padding(end = 12.dp))
                    Switch(checked = settings.historyEnabled, onCheckedChange = { settings.historyEnabled = it })
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { scope.launch { database.history().clear() } }, enabled = allHistory.isNotEmpty()) {
                        Text("Clear history")
                    }
                }
                HorizontalDivider()
                if (history.isEmpty()) {
                    Empty(if (query.isBlank()) "Pages you visit in the last $HISTORY_DAYS days show up here." else "No history matches.")
                }
                LazyColumn {
                    items(history, key = { it.id }) { entry ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(onLongClick = { onMore(entry.url, false) }, onClick = { onOpen(entry.url) })
                                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.title ?: entry.url, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                                Text(entry.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { scope.launch { database.history().delete(entry.id) } }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove from history")
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** The words of a search. Split once per search, not once per entry, as History can hold thousands. */
internal fun searchWords(query: String): List<String> = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Whether each of [words] is in any of [fields], ignoring case. No words match all. */
internal fun matches(words: List<String>, vararg fields: String?): Boolean =
    words.all { word -> fields.any { it?.contains(word, ignoreCase = true) == true } }

/** A novel's [status], which opens a menu to change it. */
@Composable
private fun StatusButton(status: ReadingStatus, onPick: (ReadingStatus) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text("${status.label} ▾", style = MaterialTheme.typography.labelMedium)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ReadingStatus.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun Empty(message: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}
