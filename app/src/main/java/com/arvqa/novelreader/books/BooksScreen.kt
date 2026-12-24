package com.arvqa.novelreader.books

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.library.matches
import com.arvqa.novelreader.library.searchWords
import com.arvqa.novelreader.settings.Settings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/**
 * The Books section: the EPUBs in the [library], and the book being read over it.
 * [onBrowser] goes back to the browser, and [onLink] opens a link from a book there.
 */
@Composable
fun BooksScreen(library: BookLibrary, settings: Settings, onBrowser: () -> Unit, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
    // Kept when Android closes the app, so the book is open again on return.
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(library.toOpen) {
        openId = library.toOpen ?: return@LaunchedEffect
        library.toOpen = null
    }

    BackHandler(onBack = onBrowser)
    LibraryScreen(library, settings, onOpen = { openId = it.id }, onBrowser = onBrowser, modifier = modifier)
    openId?.let { OpenBook(it, library, settings, onLink, onClose = { openId = null }, modifier = modifier) }
}

/** An opened book and where to start in it. */
private class Reading(val book: Publication, val start: Locator?)

/** Opens the book [id] over the library and shows its pages, or says why it can't. */
@Composable
private fun OpenBook(id: Long, library: BookLibrary, settings: Settings, onLink: (String) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var reading by remember(id) { mutableStateOf<Reading?>(null) }
    var missing by remember(id) { mutableStateOf<Book?>(null) }
    var failure by remember(id) { mutableStateOf<String?>(null) }
    val locate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        missing?.let { if (uri != null) library.locate(it, uri) }
        onClose()
    }

    LaunchedEffect(id) {
        val book = library.dao.get(id) ?: return@LaunchedEffect onClose()
        if (!withContext(Dispatchers.IO) { library.isReadable(book.uri) }) {
            missing = book
            return@LaunchedEffect
        }
        when (val result = openBook(context, Uri.parse(book.uri))) {
            is OpenResult.Opened -> reading = Reading(
                result.book,
                // The file may have changed since, and lost the chapter.
                book.place?.let { Locator.fromJSON(JSONObject(it)) }?.takeIf { result.book.linkWithHref(it.href) != null },
            )
            is OpenResult.Failed -> failure = result.reason
        }
    }

    val current = reading
    if (current != null) {
        DisposableEffect(current) {
            onDispose { current.book.close() }
        }
        BookReaderScreen(
            current.book, current.start, settings,
            onPlace = { library.savePlace(id, it) },
            onLink = onLink,
            onClose = onClose,
            modifier = modifier,
        )
        return
    }
    BackHandler(onBack = onClose)
    Surface(modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
    missing?.let { book ->
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("File not found") },
            text = { Text("The file for “${book.title}” was moved or deleted. Choose it again to go on reading. Your place is kept.") },
            confirmButton = { TextButton(onClick = { locate.launch(EPUB_TYPES) }) { Text("Locate") } },
            dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
        )
    }
    failure?.let { reason ->
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Can't open the book") },
            text = { Text(reason) },
            confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        )
    }
}

@Composable
private fun LibraryScreen(library: BookLibrary, settings: Settings, onOpen: (Book) -> Unit, onBrowser: () -> Unit, modifier: Modifier) {
    // Null until the library has loaded, so it doesn't look empty for a moment.
    val all by remember { library.dao.all() }.collectAsState(null)
    var query by rememberSaveable { mutableStateOf("") }
    val words = searchWords(query)
    val books = sorted(all.orEmpty().filter { matches(words, it.title, it.author) }, settings.bookSort)
    val last = all.orEmpty().filter { it.lastReadAt != null }.maxByOrNull { it.lastReadAt!! }

    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBrowser, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to the browser")
                }
                Text("Books", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                AddButton(library)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search by title or author") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Row(Modifier.padding(horizontal = 8.dp)) {
                SortButton(settings)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { settings.booksAsList = !settings.booksAsList }) { Text(if (settings.booksAsList) "Show as grid" else "Show as list") }
            }
            library.progress?.let {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            if (all != null && books.isEmpty()) {
                Text(
                    if (query.isBlank()) "Tap Add to choose EPUB files on your phone. They stay where they are." else "No books match.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(32.dp),
                )
            }
            LazyVerticalGrid(
                columns = if (settings.booksAsList) GridCells.Fixed(1) else GridCells.Adaptive(104.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (last != null && query.isBlank()) {
                    item(key = "continue", span = { GridItemSpan(maxLineSpan) }) {
                        BookRow(last, library, onOpen) { FilledTonalButton(onClick = { onOpen(last) }) { Text("Continue") } }
                    }
                }
                items(books, key = { it.id }) { book ->
                    if (settings.booksAsList) BookRow(book, library, onOpen) {} else BookCell(book, library, onOpen)
                }
            }
        }
    }
    library.message?.let { message ->
        AlertDialog(
            onDismissRequest = { library.message = null },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { library.message = null }) { Text("OK") } },
        )
    }
}

/** Some file apps don't know the EPUB type and list the files as plain data. */
private val EPUB_TYPES = arrayOf(EPUB_TYPE, "application/octet-stream")

@Composable
private fun AddButton(library: BookLibrary) {
    var open by remember { mutableStateOf(false) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) library.add(it) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(library::addFolder) }
    Box(Modifier.padding(end = 8.dp)) {
        TextButton(onClick = { open = true }) { Text("Add") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Files") },
                onClick = {
                    open = false
                    files.launch(EPUB_TYPES)
                },
            )
            DropdownMenuItem(
                // Android limits how many files an app can keep access to. A folder counts as one.
                text = { Text("Folder (best for many books)") },
                onClick = {
                    open = false
                    folder.launch(null)
                },
            )
        }
    }
}

@Composable
private fun SortButton(settings: Settings) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("${settings.bookSort.label} ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            BookSort.entries.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(sort.label) },
                    onClick = {
                        open = false
                        settings.bookSort = sort
                    },
                )
            }
        }
    }
}

/** A book in the grid. Pressing and holding it shows its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCell(book: Book, library: BookLibrary, onOpen: (Book) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.combinedClickable(onLongClick = { menu = true }, onClick = { onOpen(book) })) {
        Cover(book, library, Modifier.fillMaxWidth())
        Text(book.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(percentRead(book), style = MaterialTheme.typography.bodySmall)
        BookMenu(book, library, menu, onClose = { menu = false })
    }
}

/** A book in the list, with [button] at its end. Pressing and holding it shows its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(book: Book, library: BookLibrary, onOpen: (Book) -> Unit, button: @Composable () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().combinedClickable(onLongClick = { menu = true }, onClick = { onOpen(book) }),
    ) {
        Cover(book, library, Modifier.width(56.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            book.author?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(percentRead(book), style = MaterialTheme.typography.bodySmall)
            BookMenu(book, library, menu, onClose = { menu = false })
        }
        button()
    }
}

private fun percentRead(book: Book) = if (book.lastReadAt == null) "Not started" else "${(book.percent * 100).toInt()}%"

/** The book's cover, or its title on a plain one while there is none. */
@Composable
private fun Cover(book: Book, library: BookLibrary, modifier: Modifier) {
    val cover by produceState<ImageBitmap?>(null, book.fingerprint) {
        value = withContext(Dispatchers.IO) { decode(library.coverOf(book)) }
    }
    val picture = cover
    if (picture != null) {
        Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.aspectRatio(COVER_SHAPE))
    } else {
        Box(modifier.aspectRatio(COVER_SHAPE).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Text(
                book.title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}

private const val COVER_SHAPE = 2f / 3f

private fun decode(cover: File): ImageBitmap? = BitmapFactory.decodeFile(cover.path)?.asImageBitmap()

@Composable
private fun BookMenu(book: Book, library: BookLibrary, open: Boolean, onClose: () -> Unit) {
    var removing by remember { mutableStateOf(false) }
    val locate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { library.locate(book, it) } }
    DropdownMenu(expanded = open, onDismissRequest = onClose) {
        DropdownMenuItem(
            text = { Text("Locate the file") },
            onClick = {
                onClose()
                locate.launch(EPUB_TYPES)
            },
        )
        DropdownMenuItem(
            text = { Text("Remove from Books") },
            onClick = {
                onClose()
                removing = true
            },
        )
    }
    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Remove “${book.title}”?") },
            text = { Text("Your place in it is lost. The EPUB file itself is not deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    library.remove(book)
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
        )
    }
}
