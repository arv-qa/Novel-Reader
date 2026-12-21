package com.arvqa.novelreader.offline

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.flow.flowOf

/**
 * Downloading the novel whose chapter list is at [indexUrl]: the feasibility report,
 * choosing chapters, the download's progress and the chapter list. [onRead] opens a
 * chapter in Reader Mode.
 */
@Composable
fun DownloadScreen(
    downloads: Downloads,
    settings: Settings,
    indexUrl: String,
    title: String?,
    onRead: (url: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val key = normalizeUrl(indexUrl)
    // Null until the database has answered.
    val novels by remember { downloads.dao.novels() }.collectAsState(null)
    val entry = novels?.find { it.novel.indexUrl == key }
    val id = entry?.novel?.id
    val chapters by remember(id) { if (id == null) flowOf(emptyList<OfflineChapter>()) else downloads.dao.listed(id) }.collectAsState(emptyList())

    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                }
                Text("Download chapters", style = MaterialTheme.typography.titleLarge)
            }
            LazyColumn {
                item {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            downloads.checking == key -> Checking()
                            novels == null -> {}
                            entry == null -> {
                                Text(
                                    if (downloads.checking != null) "Another chapter list is being checked. Try again when it has finished."
                                    else "This page couldn't be checked.",
                                )
                                Button(onClick = { downloads.check(indexUrl, title, again = true) }, enabled = downloads.checking == null) {
                                    Text("Try again")
                                }
                            }
                            else -> Novel(downloads, settings, entry, chapters, onCheck = { downloads.check(indexUrl, title, again = true) }, onDeleted = onBack)
                        }
                    }
                }
                itemsIndexed(chapters, key = { _, chapter -> chapter.id }) { index, chapter ->
                    ChapterRow(index + 1, chapter, onClick = { onRead(chapter.url) })
                }
            }
        }
    }
}

@Composable
private fun Checking() {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 24.dp)) {
        CircularProgressIndicator()
        Text(
            "Reading the chapter list and trying a few chapters. A long list can take a few minutes. You can leave this screen.",
            Modifier.padding(start = 16.dp),
        )
    }
}

/** The report, the choice of chapters and the download's controls for one novel. */
@Composable
private fun Novel(downloads: Downloads, settings: Settings, entry: NovelCounts, chapters: List<OfflineChapter>, onCheck: () -> Unit, onDeleted: () -> Unit) {
    val novel = entry.novel
    val report = remember(novel.report) { novel.report?.let(Report::decode) }
    val running = novel.intent == DownloadIntent.Running
    var confirmDelete by remember { mutableStateOf(false) }

    Text(novel.title ?: novel.siteDomain, style = MaterialTheme.typography.titleMedium)
    Text(novel.siteDomain, style = MaterialTheme.typography.bodySmall)

    if (report != null) {
        Text(outcomeText(report.outcome), style = MaterialTheme.typography.titleSmall)
        reportLines(report).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
    OutlinedButton(onClick = onCheck, enabled = downloads.checking == null) {
        Text(if (entry.verified > 0) "Check for new chapters" else "Check again")
    }

    val chosen = entry.verified + entry.failed + entry.waiting
    if (chosen > 0) {
        HorizontalDivider()
        LinearProgressIndicator(
            progress = { (entry.verified + entry.failed).toFloat() / chosen },
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "${entry.verified} of $chosen chapters saved" +
                (if (entry.failed > 0) ", ${entry.failed} failed" else "") +
                (if (entry.waiting > 0) ", ${entry.waiting} waiting" else "") + ".",
        )
        when {
            running -> Text("Downloading. It goes on with the app closed.")
            novel.intent == DownloadIntent.Paused && novel.pauseReason != null -> Text("Paused. ${pauseText(novel.pauseReason)}")
            novel.intent == DownloadIntent.Paused -> Text("Paused.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running) Button(onClick = { downloads.pause(novel.id) }) { Text("Pause") }
            if (!running && entry.waiting > 0) Button(onClick = { downloads.resume(novel.id) }) { Text("Resume") }
            if (entry.waiting > 0) OutlinedButton(onClick = { downloads.cancel(novel.id) }) { Text("Cancel") }
            if (entry.failed > 0) OutlinedButton(onClick = { downloads.retryFailed(novel.id) }) { Text("Retry failed") }
        }
    }

    if (report != null && chapters.isNotEmpty() && (report.outcome == Outcome.Supported || report.outcome == Outcome.Partial)) {
        HorizontalDivider()
        Choose(chapters, needsConsent = report.outcome == Outcome.Partial, estimate = report::estimate) { from, to ->
            downloads.download(novel.id, from, to)
        }
    }

    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Download on Wi-Fi only", Modifier.weight(1f))
        Switch(checked = settings.downloadOnWifiOnly, onCheckedChange = { settings.downloadOnWifiOnly = it })
    }
    TextButton(onClick = { confirmDelete = true }) { Text("Delete this novel's downloads") }
    if (chapters.isNotEmpty()) Text("Chapters", style = MaterialTheme.typography.titleSmall)

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    downloads.delete(novel.id)
                    onDeleted()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
            title = { Text("Delete the downloads?") },
            text = { Text("This removes the novel's saved chapters from the phone. Your reading progress, bookmarks and highlights stay.") },
        )
    }
}

/**
 * Picks chapters by their numbers in the list, all of them to begin with. [onDownload]
 * gets the first and last chapter's place in the list. With [needsConsent], the reader
 * first agrees that some chapters may fail.
 */
@Composable
private fun Choose(
    chapters: List<OfflineChapter>,
    needsConsent: Boolean,
    estimate: (chapters: Int) -> LongRange?,
    onDownload: (from: Int, to: Int) -> Unit,
) {
    var fromText by rememberSaveable { mutableStateOf("1") }
    var toText by rememberSaveable(chapters.size) { mutableStateOf(chapters.size.toString()) }
    var agreed by rememberSaveable { mutableStateOf(false) }
    val from = fromText.toIntOrNull()
    val to = toText.toIntOrNull()
    val valid = from != null && to != null && from >= 1 && to <= chapters.size && from <= to
    val count = if (valid) chapters.subList(from!! - 1, to!!).count { it.state == ChapterState.Skipped || it.state == ChapterState.Failed } else 0

    Text("Choose chapters", style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = fromText,
            onValueChange = { fromText = it },
            label = { Text("From chapter") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = toText,
            onValueChange = { toText = it },
            label = { Text("To chapter") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
    }
    if (!valid) Text("Type chapter numbers from 1 to ${chapters.size}.", style = MaterialTheme.typography.bodySmall)
    estimate(count)?.takeIf { count > 0 }?.let {
        Text("About ${megabytes(it.first)} to ${megabytes(it.last)} of storage.", style = MaterialTheme.typography.bodySmall)
    }
    if (needsConsent) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { agreed = !agreed }) {
            Checkbox(checked = agreed, onCheckedChange = { agreed = it })
            Text("I understand that some chapters may not download.")
        }
    }
    Button(
        onClick = { onDownload(chapters[from!! - 1].listOrder, chapters[to!! - 1].listOrder) },
        enabled = count > 0 && (agreed || !needsConsent),
    ) {
        Text(if (valid && count == 0) "Nothing left to download here" else "Download $count chapters")
    }
}

@Composable
private fun ChapterRow(number: Int, chapter: OfflineChapter, onClick: () -> Unit) {
    val error = chapter.error?.let { name -> ChapterError.entries.find { it.name == name } }
    val state = when (chapter.state) {
        ChapterState.Verified -> "Saved"
        ChapterState.Pending -> "Waiting"
        ChapterState.Downloading, ChapterState.Validating -> "Downloading"
        ChapterState.Failed -> "Failed" + error?.let { ": ${errorText(it)}" }.orEmpty()
        ChapterState.Skipped -> ""
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("$number. ${chapter.title ?: chapter.url}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (state.isNotEmpty()) Text(state, style = MaterialTheme.typography.bodySmall)
    }
}
