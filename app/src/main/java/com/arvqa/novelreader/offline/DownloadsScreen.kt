package com.arvqa.novelreader.offline

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.DownloadIntent

/** The downloaded novels, to read apart from the browser. [onOpen] opens one, by its chapter list's address. */
@Composable
fun DownloadsScreen(downloads: Downloads, onOpen: (indexUrl: String) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    // Null until the database has answered.
    val novels by remember { downloads.dao.novels() }.collectAsState(null)

    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                }
                Text("Downloads", style = MaterialTheme.typography.titleLarge)
            }
            if (novels?.isEmpty() == true) {
                Text(
                    "Novels you download show up here. Open a novel's chapter list in the browser and tap the download arrow under the address bar.",
                    modifier = Modifier.padding(16.dp),
                )
            }
            LazyColumn {
                items(novels.orEmpty(), key = { it.novel.id }) { entry ->
                    Column(Modifier.fillMaxWidth().clickable { onOpen(entry.novel.indexUrl) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(entry.novel.title ?: entry.novel.siteDomain, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${entry.verified} of ${entry.total} chapters saved" + when (entry.novel.intent) {
                                DownloadIntent.Running -> " · Downloading"
                                DownloadIntent.Paused -> " · Paused"
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
