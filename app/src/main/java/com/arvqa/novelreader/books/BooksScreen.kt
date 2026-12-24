package com.arvqa.novelreader.books

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.library.ReadingStatus
import com.arvqa.novelreader.library.matches
import com.arvqa.novelreader.library.searchWords
import com.arvqa.novelreader.settings.Settings
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    // Where to open it, for a bookmark or a day in the history, instead of where the reader stopped.
    var openAt by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(library.toOpen) {
        val id = library.toOpen ?: return@LaunchedEffect
        openAt = null
        openId = id
        library.toOpen = null
    }

    BackHandler(onBack = onBrowser)
    LibraryScreen(
        library, settings,
        onOpen = { id, place ->
            openAt = place
            openId = id
        },
        onBrowser = onBrowser,
        onLink = onLink,
        modifier = modifier,
    )
    openId?.let { OpenBook(it, openAt, library, settings, onLink, onClose = { openId = null }, modifier = modifier) }
}

/** An opened book and where to start in it. */
private class Reading(val book: Publication, val start: Locator?)

/** Opens the book [id] over the library, at [place] or where the reader stopped, and shows its pages, or says why it can't. */
@Composable
private fun OpenBook(id: Long, place: String?, library: BookLibrary, settings: Settings, onLink: (String) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var reading by remember(id) { mutableStateOf<Reading?>(null) }
    var missing by remember(id) { mutableStateOf<Book?>(null) }
    var failure by remember(id) { mutableStateOf<String?>(null) }
    // The link of a book that couldn't be downloaded again, to try in the browser.
    var link by remember(id) { mutableStateOf<String?>(null) }
    val locate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        missing?.let { if (uri != null) library.locate(it, uri) }
        onClose()
    }

    LaunchedEffect(id) {
        var book = library.dao.get(id) ?: return@LaunchedEffect onClose()
        if (!withContext(Dispatchers.IO) { library.isReadable(book.uri) }) {
            if (book.link == null) {
                missing = book
                return@LaunchedEffect
            }
            library.fetchAgain(book)?.let { reason ->
                link = book.link
                failure = reason
                return@LaunchedEffect
            }
            book = library.dao.get(id) ?: return@LaunchedEffect onClose()
        }
        val start = System.currentTimeMillis()
        val opened = openBook(context, Uri.parse(book.uri))
        SessionLog.log("Book: ${(opened as? OpenResult.Failed)?.reason ?: "opened"} in ${System.currentTimeMillis() - start} ms")
        when (val result = opened) {
            is OpenResult.Opened -> reading = Reading(
                result.book,
                // The file may have changed since, and lost the chapter.
                (place ?: book.place)?.let(::placeFrom)?.takeIf { result.book.linkWithHref(it.href) != null },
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
            id, current.book, current.start, library, settings,
            onLink = onLink,
            onClose = onClose,
            modifier = modifier,
        )
        return
    }
    BackHandler(onBack = onClose)
    Surface(modifier.fillMaxSize()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CircularProgressIndicator()
            library.progress?.let { Text(it, modifier = Modifier.padding(16.dp)) }
        }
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
            dismissButton = {
                link?.let {
                    TextButton(onClick = {
                        onClose()
                        onLink(it)
                    }) { Text("Open in browser") }
                }
            },
        )
    }
}

@Composable
private fun LibraryScreen(library: BookLibrary, settings: Settings, onOpen: (id: Long, place: String?) -> Unit, onBrowser: () -> Unit, onLink: (String) -> Unit, modifier: Modifier) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Null until the library has loaded, so it doesn't look empty for a moment.
    val all by remember { library.dao.all() }.collectAsState(null)

    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBrowser, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to the browser")
                }
                Text("Books", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                AddButton(library)
            }
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("Library", "Bookmarks", "History").forEachIndexed { i, name ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(name) })
                }
            }
            library.progress?.let {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            when (tab) {
                0 -> BooksTab(all, library, settings, onOpen = { onOpen(it.id, null) })
                1 -> BookmarksTab(all.orEmpty(), library, onOpen)
                else -> HistoryTab(all.orEmpty(), library, settings, onOpen)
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
    library.pageLink?.let { link ->
        AlertDialog(
            onDismissRequest = { library.pageLink = null },
            title = { Text("This link opens a web page") },
            text = { Text("Open it in the browser, sign in if it asks, and tap the site's own Download button. The app then offers to add the book.") },
            confirmButton = {
                TextButton(onClick = {
                    library.pageLink = null
                    onLink(link)
                }) { Text("Open in browser") }
            },
            dismissButton = { TextButton(onClick = { library.pageLink = null }) { Text("Cancel") } },
        )
    }
}

/** The books, with [all] null until they have loaded, a search, and filters by status and category. */
@Composable
private fun BooksTab(all: List<Book>?, library: BookLibrary, settings: Settings, onOpen: (Book) -> Unit) {
    val categories by remember { library.shelf.categories() }.collectAsState(emptyList())
    val links by remember { library.shelf.categoryLinks() }.collectAsState(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf<ReadingStatus?>(null) }
    var category by rememberSaveable { mutableStateOf<Long?>(null) }
    // A deleted category filters nothing.
    val picked = category?.takeIf { id -> categories.any { it.id == id } }
    var editingCategories by remember { mutableStateOf(false) }
    var organising by remember { mutableStateOf<Long?>(null) }
    val words = searchWords(query)
    val books = sorted(chosen(all.orEmpty(), links, status, picked).filter { matches(words, it.title, it.author) }, settings.bookSort)
    val everything = query.isBlank() && status == null && picked == null
    val last = all.orEmpty().filter { it.lastReadAt != null }.maxByOrNull { it.lastReadAt!! }

    Column {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search by title or author") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = picked == null, onClick = { category = null }, label = { Text("All") })
            categories.forEach { FilterChip(selected = picked == it.id, onClick = { category = it.id }, label = { Text(it.name) }) }
            TextButton(onClick = { editingCategories = true }) { Text("Edit categories") }
        }
        Row(Modifier.padding(horizontal = 8.dp)) {
            Picker(settings.bookSort, BookSort.entries, { it.label }) { settings.bookSort = it }
            Picker(status, listOf(null) + ReadingStatus.entries, { it?.label ?: "Any status" }) { status = it }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { settings.booksAsList = !settings.booksAsList }) { Text(if (settings.booksAsList) "Show as grid" else "Show as list") }
        }
        if (all != null && books.isEmpty()) {
            Text(
                if (everything) "Tap Add to choose EPUB files on your phone, which stay where they are, or to paste a link to one." else "No books match.",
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
            if (last != null && everything) {
                item(key = "continue", span = { GridItemSpan(maxLineSpan) }) {
                    BookRow(last, library, onOpen, onOrganise = { organising = last.id }) { FilledTonalButton(onClick = { onOpen(last) }) { Text("Continue") } }
                }
            }
            items(books, key = { it.id }) { book ->
                if (settings.booksAsList) BookRow(book, library, onOpen, onOrganise = { organising = book.id }) {} else BookCell(book, library, onOpen, onOrganise = { organising = book.id })
            }
        }
    }
    if (editingCategories) CategoriesDialog(categories, library, onDismiss = { editingCategories = false })
    all?.firstOrNull { it.id == organising }?.let { OrganiseDialog(it, categories, links, library, onDismiss = { organising = null }) }
}

@Composable
private fun BookmarksTab(books: List<Book>, library: BookLibrary, onOpen: (id: Long, place: String?) -> Unit) {
    val marks by remember { library.shelf.bookmarks() }.collectAsState(emptyList())
    val titles = books.associate { it.id to it.title }
    MarkList(
        marks,
        "Pages you bookmark in your books show up here.",
        onPick = { onOpen(it.bookId, it.place) },
        onDelete = { library.edit { shelf.deleteMark(it.id) } },
        titleOf = { listOfNotNull(titles[it.bookId], it.chapter).joinToString(" · ") },
    )
}

@Composable
private fun HistoryTab(books: List<Book>, library: BookLibrary, settings: Settings, onOpen: (id: Long, place: String?) -> Unit) {
    val visits by remember { library.shelf.history() }.collectAsState(emptyList())
    val titles = books.associate { it.id to it.title }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text("Record history", modifier = Modifier.padding(end = 12.dp))
            Switch(checked = settings.bookHistoryEnabled, onCheckedChange = { settings.bookHistoryEnabled = it })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { library.edit { shelf.clearHistory() } }, enabled = visits.isNotEmpty()) { Text("Clear history") }
        }
        HorizontalDivider()
        if (visits.isEmpty()) {
            Text(
                "Books you read in the last $HISTORY_DAYS days show up here.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(32.dp),
            )
        }
        LazyColumn {
            visits.groupBy { it.day }.forEach { (day, read) ->
                item(key = day) {
                    Text(
                        LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(read, key = { "${it.day}:${it.bookId}" }) { visit ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onOpen(visit.bookId, visit.place) }.padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(titles[visit.bookId].orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(visit.chapter, "${(visit.percent * 100).toInt()}%").joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { library.edit { shelf.deleteVisit(visit.bookId, visit.day) } }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Remove from history")
                        }
                    }
                }
            }
        }
    }
}

/** Some file apps don't know the EPUB type and list the files as plain data. */
private val EPUB_TYPES = arrayOf(EPUB_TYPE, "application/octet-stream")

@Composable
private fun AddButton(library: BookLibrary) {
    var open by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf(false) }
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
            DropdownMenuItem(
                text = { Text("Link") },
                onClick = {
                    open = false
                    linking = true
                },
            )
        }
    }
    if (linking) LinkDialog(onAdd = library::addLink, onDismiss = { linking = false })
}

@Composable
private fun LinkDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val link = linkIn(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a book by link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it }, placeholder = { Text("Paste the link") }, singleLine = true)
                Text(
                    "The address of an EPUB file, or its share link from Google Drive, Dropbox or OneDrive. Share it with “Anyone with the link” first.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    link?.let(onAdd)
                },
                enabled = link != null,
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A button that shows the [picked] one of [options] and opens a menu to change it. */
@Composable
private fun <T> Picker(picked: T, options: List<T>, label: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("${label(picked)} ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

/** A book in the grid. Pressing and holding it shows its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCell(book: Book, library: BookLibrary, onOpen: (Book) -> Unit, onOrganise: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.combinedClickable(onLongClick = { menu = true }, onClick = { onOpen(book) })) {
        Cover(book, library, Modifier.fillMaxWidth())
        Text(book.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(percentRead(book), style = MaterialTheme.typography.bodySmall)
        BookMenu(book, library, menu, onOrganise, onClose = { menu = false })
    }
}

/** A book in the list, with [button] at its end. Pressing and holding it shows its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(book: Book, library: BookLibrary, onOpen: (Book) -> Unit, onOrganise: () -> Unit, button: @Composable () -> Unit) {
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
            BookMenu(book, library, menu, onOrganise, onClose = { menu = false })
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
private fun BookMenu(book: Book, library: BookLibrary, open: Boolean, onOrganise: () -> Unit, onClose: () -> Unit) {
    var removing by remember { mutableStateOf(false) }
    val locate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { library.locate(book, it) } }
    DropdownMenu(expanded = open, onDismissRequest = onClose) {
        DropdownMenuItem(
            text = { Text("Status and categories") },
            onClick = {
                onClose()
                onOrganise()
            },
        )
        if (book.link != null) {
            DropdownMenuItem(
                text = { Text("Keep on phone") },
                trailingIcon = { Switch(checked = book.keep, onCheckedChange = null) },
                onClick = {
                    onClose()
                    library.setKeep(book, !book.keep)
                },
            )
        }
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
            text = { Text("Your place, bookmarks and highlights in it are lost. " + (if (book.link == null) "The EPUB file itself is not deleted." else "The downloaded copy is deleted.")) },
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
