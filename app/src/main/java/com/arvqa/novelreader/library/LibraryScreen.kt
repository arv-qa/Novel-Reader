package com.arvqa.novelreader.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import kotlinx.coroutines.launch

/**
 * The novels being read (the latest chapter of each, from reading progress) and the
 * saved pages. [onContinue] reopens a chapter in Reader Mode; [onOpen] opens a page.
 */
@Composable
fun LibraryScreen(
    database: AppDatabase,
    onContinue: (url: String) -> Unit,
    onOpen: (url: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val novels by remember { database.chapterProgress().novels() }.collectAsState(emptyList())
    val bookmarks by remember { database.bookmarks().all() }.collectAsState(emptyList())
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to the browser")
                }
                Text("Library", style = MaterialTheme.typography.titleLarge)
            }
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Novels") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Bookmarks") })
            }
            if (tab == 0) {
                if (novels.isEmpty()) Empty("Novels you read in Reader Mode show up here.")
                LazyColumn {
                    items(novels, key = { it.chapterUrl }) { novel ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(novel.novelTitle ?: novel.siteDomain, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${novel.chapterTitle ?: "Last chapter"} · ${(novel.percent * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            FilledTonalButton(onClick = { onContinue(novel.chapterUrl) }) { Text("Continue") }
                            IconButton(onClick = { scope.launch { database.chapterProgress().deleteNovel(novel.siteDomain, novel.novelTitle) } }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove from Library")
                            }
                        }
                        HorizontalDivider()
                    }
                }
            } else {
                if (bookmarks.isEmpty()) Empty("Pages you bookmark show up here.")
                LazyColumn {
                    items(bookmarks, key = { it.key }) { bookmark ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { onOpen(bookmark.url) }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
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
