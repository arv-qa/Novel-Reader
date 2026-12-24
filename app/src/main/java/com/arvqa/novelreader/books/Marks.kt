package com.arvqa.novelreader.books

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.reader.HIGHLIGHT_COLORS
import com.arvqa.novelreader.reader.HIGHLIGHT_NAMES
import org.json.JSONObject
import org.readium.r2.navigator.Decoration
import org.readium.r2.shared.publication.Locator

/** The place saved as [json], or null when it can't be read. */
fun placeFrom(json: String): Locator? = runCatching { Locator.fromJSON(JSONObject(json)) }.getOrNull()

/**
 * Whether a bookmark at [mark] is on the page at [now], both from 0 to 1 through the same
 * chapter, which has [pages] pages at the current text size.
 */
internal fun isOnPage(mark: Double, now: Double, pages: Int): Boolean {
    // Half a page either way, as the start of a page moves with the text size.
    return kotlin.math.abs(mark - now) < 0.5 / pages.coerceAtLeast(1)
}

/** Highlights among [marks], as Readium draws them. */
fun decorations(marks: List<BookMark>): List<Decoration> = marks.mapNotNull { mark ->
    val color = HIGHLIGHT_COLORS.getOrNull(mark.color ?: return@mapNotNull null) ?: return@mapNotNull null
    // Readium makes the colour see-through itself.
    placeFrom(mark.place)?.let { Decoration("${mark.id}", it, Decoration.Style.Highlight(color.copy(alpha = 1f).toArgb())) }
}

/** The menu over selected text: a highlight in each colour, or Copy. */
class SelectionMenu(private val context: Context, private val onHighlight: (color: Int) -> Unit, private val onCopy: () -> Unit) : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        HIGHLIGHT_NAMES.forEachIndexed { i, name -> menu.add(Menu.NONE, i, i, name.replaceFirstChar { it.uppercase() }) }
        menu.add(Menu.NONE, COPY, COPY, context.getString(android.R.string.copy))
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        if (item.itemId == COPY) onCopy() else onHighlight(item.itemId)
        mode.finish()
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) = Unit

    private companion object {
        val COPY = HIGHLIGHT_NAMES.size
    }
}

fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Book text", text))
}

/** The bookmarks or highlights in [marks]. Tapping one calls [onPick]. */
@Composable
fun MarkList(marks: List<BookMark>, empty: String, onPick: (BookMark) -> Unit, onDelete: (BookMark) -> Unit, titleOf: (BookMark) -> String?) {
    if (marks.isEmpty()) Text(empty, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(32.dp))
    LazyColumn {
        items(marks, key = { it.id }) { mark ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().clickable { onPick(mark) }.padding(start = 24.dp, top = 8.dp, bottom = 8.dp),
            ) {
                mark.color?.let { HIGHLIGHT_COLORS.getOrNull(it) }?.let { Box(Modifier.size(16.dp).clip(CircleShape).background(it)) }
                Column(Modifier.weight(1f)) {
                    titleOf(mark)?.let { Text(it, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Text(mark.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    mark.note?.let { Text("Note: $it", style = MaterialTheme.typography.bodySmall) }
                }
                IconButton(onClick = { onDelete(mark) }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = if (mark.color == null) "Remove bookmark" else "Remove highlight")
                }
            }
            HorizontalDivider()
        }
    }
}

/** Changes the colour or the note of a highlight, or removes it. */
@Composable
fun HighlightDialog(mark: BookMark, onSave: (BookMark) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var color by remember(mark.id) { mutableStateOf(mark.color) }
    var note by remember(mark.id) { mutableStateOf(mark.note.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Highlight") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(mark.text, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HIGHLIGHT_NAMES.forEachIndexed { i, name ->
                        FilterChip(selected = color == i, onClick = { color = i }, label = { Text(name.replaceFirstChar { it.uppercase() }) })
                    }
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onSave(mark.copy(color = color, note = note.trim().ifEmpty { null })) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDelete) { Text("Remove") } },
    )
}
