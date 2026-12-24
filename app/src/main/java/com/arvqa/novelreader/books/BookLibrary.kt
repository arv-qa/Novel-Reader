package com.arvqa.novelreader.books

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.scale
import com.arvqa.novelreader.browser.chromeUserAgent
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookDao
import com.arvqa.novelreader.data.BookShelfDao
import com.arvqa.novelreader.data.BookVisit
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.storage.AppFolder
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/**
 * The books in the Books section: adds, finds and removes them, and keeps the reader's
 * place. Books stay in the files the reader chose; only their covers are kept here, and
 * copies of the books added by a link. One for the whole app, so adding many books goes on
 * while the browser shows.
 */
class BookLibrary(private val app: Context, val dao: BookDao, val shelf: BookShelfDao, private val settings: Settings, private val folder: AppFolder) {
    private val scope: CoroutineScope = MainScope()
    private val adding = Mutex()
    private val resolver = app.contentResolver

    /** How far adding books has come, or null when none are being added. */
    var progress by mutableStateOf<String?>(null)
        private set

    /** What came of adding or finding books, until the reader closes it. */
    var message by mutableStateOf<String?>(null)

    /** The link last added, when it gave a web page and not a book, until the reader closes the message about it. */
    var pageLink by mutableStateOf<String?>(null)

    /** The id of a book to open now, because it was opened from another app or chosen again. */
    var toOpen by mutableStateOf<Long?>(null)

    init {
        edit { shelf.deleteVisitsBefore(LocalDate.now().toEpochDay() - HISTORY_DAYS) }
    }

    /** Makes a [change] that goes on when the screen that asked for it closes. */
    fun edit(change: suspend BookLibrary.() -> Unit) {
        scope.launch { change() }
    }

    /** Adds the files at [uris]. With [open], opens the one added. A single file already in the library opens too. */
    fun add(uris: List<Uri>, open: Boolean = false) = adding("Adding") {
        show(addAll(uris.map { it to takeAccess(it) }), open)
    }

    /** Downloads the book behind [link] and adds it. With [keep], its copy stays on the phone. */
    fun addLink(link: String, keep: Boolean = false) = adding("Downloading") {
        when (val got = download(link, keep)) {
            is Download.Done -> {
                val result = withContext(Dispatchers.IO) { addFile(got.file, "Book") }
                val refused = if (result is AddResult.Refused) listOf("The link" to result.reason) else emptyList()
                message = addedMessage(if (result is AddResult.Added) 1 else 0, if (result is AddResult.AlreadyHere) 1 else 0, refused)
                show(listOf(result), open = false)
            }
            is Download.WebPage -> pageLink = link
            is Download.Failed -> message = got.reason
        }
        SessionLog.log("Books: added a link")
    }

    /** Downloads the cleared copy of [book] again. Null once it is there, or why it can't be. */
    suspend fun fetchAgain(book: Book): String? = busy("Downloading") { fetch(book) }

    /** Protects the copy of the linked [book] from being cleared, or no longer. */
    fun setKeep(book: Book, keep: Boolean) = adding("Saving") {
        val (file, moved) = withContext(Dispatchers.IO) {
            val from = File(Uri.parse(book.uri).path!!)
            val to = copyFile(book.fingerprint, keep)
            // Copied, as versions before 6.1.0 kept it in private storage, which a file can't be renamed out of.
            Pair(to, from == to || runCatching { from.copyTo(to, overwrite = true) }.onSuccess { from.delete() }.isSuccess)
        }
        dao.setFile(book.id, Uri.fromFile(file).toString(), book.link, keep)
        if (keep && !moved) message = dao.get(book.id)?.let { fetch(it) }
    }

    /** Opens the one book added, if any, when the reader asked to [open] it or already had it. */
    private fun show(results: List<AddResult>, open: Boolean) {
        toOpen = when (val only = results.singleOrNull()) {
            is AddResult.AlreadyHere -> only.id
            is AddResult.Added -> if (open) only.id else null
            else -> null
        }
        if (toOpen != null) message = null
    }

    /** Adds every EPUB in the folder [tree] and the folders inside it. */
    fun addFolder(tree: Uri) = adding("Adding") {
        takeAccess(tree)
        progress = "Looking for EPUB files"
        val files = withContext(Dispatchers.IO) { epubsIn(tree) }
        addAll(files.map { it to true })
    }

    /** Points [book] at [uri], where the reader found its file. */
    fun locate(book: Book, uri: Uri) = adding("Checking the file") {
        val lasting = takeAccess(uri)
        val file = withContext(Dispatchers.IO) { runCatching { read(uri, lasting) }.getOrNull() }
        if (file?.fingerprint == book.fingerprint) {
            dao.setFile(book.id, file.uri, book.link.takeIf { !lasting }, keep = false)
            withContext(Dispatchers.IO) { addCover(file) }
            toOpen = book.id
        } else {
            message = "That file isn't the same as the one you added for “${book.title}”. You can add it as a new book."
        }
    }

    /** Takes [book] out of the library. Its file stays where it is. */
    fun remove(book: Book) {
        scope.launch {
            dao.delete(book.id)
            withContext(Dispatchers.IO) {
                coverOf(book).delete()
                letGo(book.uri)
            }
        }
    }

    /** Saves the reader's [place], also in the history. Here, not on the screen, so the last page turn is saved when the book closes. */
    fun savePlace(id: Long, place: Locator, chapter: String?) {
        val percent = place.locations.totalProgression?.toFloat() ?: 0f
        val json = place.toJSON().toString()
        val now = System.currentTimeMillis()
        scope.launch {
            dao.savePlace(id, json, percent, now)
            if (settings.bookHistoryEnabled) shelf.recordVisit(BookVisit(id, LocalDate.now().toEpochDay(), json, chapter, percent, now))
        }
    }

    fun coverOf(book: Book): File = coverFile(book.fingerprint)

    /** Whether the file at [uri] is still there and can be read. */
    fun isReadable(uri: String): Boolean = runCatching { open(Uri.parse(uri)).close() }.isSuccess

    private fun adding(doing: String, work: suspend () -> Unit) {
        scope.launch { busy(doing, work) }
    }

    /** Runs [work] after any books already being added, showing what it is [doing] as [progress]. */
    private suspend fun <T> busy(doing: String, work: suspend () -> T): T = adding.withLock {
        message = null
        progress = doing
        try {
            work().also { tidy() }
        } finally {
            progress = null
        }
    }

    /** Deletes the copies no book uses any more, and those of linked books over the limit. */
    private suspend fun tidy() {
        val books = dao.all().first()
        withContext(Dispatchers.IO) {
            val used = books.map { it.uri }.toSet()
            // Versions before 6.1.0 kept the copies in private storage.
            listOf(folder.cachedBooks, folder.keptBooks, File(app.cacheDir, "books"), File(app.noBackupFilesDir, "books"))
                .flatMap { it.listFiles().orEmpty().toList() }
                .filter { Uri.fromFile(it).toString() !in used }
                .forEach { it.delete() }
            val clearable = books.filter { it.link != null && !it.keep && isCopy(it.uri) }.associate { it.id to File(Uri.parse(it.uri).path!!) }
            // A copy just downloaded counts as used, even when its book was last read long ago.
            val copies = books.mapNotNull { book ->
                clearable[book.id]?.takeIf { it.exists() }?.let { Cached(book.id, it.length(), maxOf(it.lastModified(), book.lastReadAt ?: 0L)) }
            }
            toClear(copies).forEach { clearable.getValue(it.id).delete() }
        }
    }

    private suspend fun fetch(book: Book): String? = when (val got = download(book.link!!, book.keep)) {
        is Download.Done -> if (got.file.fingerprint == book.fingerprint) {
            dao.setFile(book.id, got.file.uri, book.link, book.keep)
            withContext(Dispatchers.IO) { addCover(got.file) }
            null
        } else {
            "The file behind the link has changed. Add the link again to read the new one."
        }
        is Download.WebPage -> "The link opens a web page now, not the book. You may have to sign in there first."
        is Download.Failed -> got.reason
    }

    private sealed interface Download {
        class Done(val file: NewFile) : Download

        data object WebPage : Download

        class Failed(val reason: String) : Download
    }

    /** Downloads the file behind [link] to the cache, or to where it stays with [keep]. */
    private suspend fun download(link: String, keep: Boolean): Download {
        val agent = chromeUserAgent(WebSettings.getDefaultUserAgent(app))
        return withContext(Dispatchers.IO) {
            try {
                // With the browser's cookies, so a site the reader signed in to there gives the file.
                val connection = connect(downloadAddress(link), agent) { CookieManager.getInstance().getCookie(it) }
                try {
                    val status = connection.responseCode
                    val body = BufferedInputStream(if (status < 400) connection.inputStream else "".byteInputStream())
                    body.mark(START)
                    val start = ByteArray(START)
                    var size = 0
                    while (size < START) size += body.read(start, size, START - size).takeIf { it > 0 } ?: break
                    body.reset()
                    when (answer(status, connection.contentType, start.copyOf(size))) {
                        Answer.File -> {
                            val total = connection.contentLengthLong
                            if (total > MAX_FILE_BYTES) return@withContext Download.Failed("The file is too large.")
                            keepCopy(Counted(body) { progress = downloaded(it, total) }, link, keep)
                                ?.let { Download.Done(it) } ?: Download.Failed("The file is too large.")
                        }
                        Answer.WebPage -> Download.WebPage
                        Answer.Error -> Download.Failed(if (status == 404) "There is no file at this link." else "The site answered with error $status.")
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                // A mistyped address fails in other ways than a lost connection.
                SessionLog.log("Books: ${e.javaClass.simpleName} while downloading", e)
                Download.Failed("The book couldn't be downloaded. Check the link and your internet connection.")
            }
        }
    }

    /** Tells [onMegabyte] how many bytes have been read, once for each megabyte. */
    private class Counted(from: InputStream, private val onMegabyte: (Long) -> Unit) : FilterInputStream(from) {
        private var count = 0L

        override fun read(to: ByteArray, offset: Int, length: Int): Int = super.read(to, offset, length).also {
            val before = count
            if (it > 0) count += it
            if (count / MB != before / MB) onMegabyte(count)
        }
    }

    private fun downloaded(done: Long, total: Long) = "Downloaded ${done / MB}" + (if (total > 0) " of ${total / MB}" else "") + " MB"

    /** Adds [files], each with whether it can be read again later, and sums up in [message]. */
    private suspend fun addAll(files: List<Pair<Uri, Boolean>>): List<AddResult> {
        val refused = mutableListOf<Pair<String, String>>()
        val results = files.mapIndexed { i, (uri, lasting) ->
            if (files.size > 1) progress = "Adding ${i + 1} of ${files.size}"
            withContext(Dispatchers.IO) {
                val name = nameOf(uri)
                add(uri, lasting, name).also { if (it is AddResult.Refused) refused += name to it.reason }
            }
        }
        val added = results.count { it is AddResult.Added }
        SessionLog.log("Books: $added added, ${results.size - added - refused.size} already here, ${refused.size} refused")
        message = addedMessage(added, results.size - added - refused.size, refused)
        return results
    }

    private suspend fun add(uri: Uri, lasting: Boolean, name: String): AddResult {
        // Adding a folder again would otherwise read every book in it.
        if (lasting) dao.at(uri.toString())?.takeIf { coverOf(it).exists() }?.let { return AddResult.AlreadyHere(it.id) }
        val file = try {
            read(uri, lasting)
        } catch (e: Exception) {
            // Another app reads the file for us, and may fail in any way.
            SessionLog.log("Books: ${e.javaClass.simpleName} while reading a file", e)
            return AddResult.Refused("the file can't be read")
        } ?: return AddResult.Refused("the file is too large")
        return addFile(file, name)
    }

    private suspend fun addFile(file: NewFile, name: String): AddResult {
        val result = addBook(dao, file, ::isReadable, System.currentTimeMillis()) { inspect(file, name) }
        val kept = when (result) {
            is AddResult.Added -> true
            is AddResult.AlreadyHere -> dao.get(result.id)?.uri == file.uri
            is AddResult.Refused -> false
        }
        if (result is AddResult.AlreadyHere) addCover(file)
        if (!kept) letGo(file.uri)
        return result
    }

    /** Reads the file at [uri] once for its fingerprint, and copies it to the cache unless [lasting]. Null when it is too large. */
    private fun read(uri: Uri, lasting: Boolean): NewFile? {
        if (lasting) return open(uri).use { fingerprint(it) }?.let { NewFile(it, uri.toString(), lasting = true) }
        return open(uri).use { keepCopy(it) }
    }

    /** Copies the file [from] another app or a [link]. Null when it is too large. */
    private fun keepCopy(from: InputStream, link: String? = null, keep: Boolean = false): NewFile? {
        val copy = copyFile("new", keep).apply { parentFile?.mkdirs() }
        try {
            val fingerprint = copy.outputStream().use { fingerprint(from, it) } ?: return null
            val kept = copyFile(fingerprint, keep)
            if (!copy.renameTo(kept)) throw IOException("The copy can't be kept")
            return NewFile(fingerprint, Uri.fromFile(kept).toString(), lasting = false, link = link, keep = keep)
        } finally {
            copy.delete()
        }
    }

    /** Where the app keeps its copy of a book. [tidy] clears the cache, but not the folder for books to [keep]. */
    private fun copyFile(fingerprint: String, keep: Boolean) = File(if (keep) folder.keptBooks else folder.cachedBooks, "$fingerprint.epub")

    private fun open(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw IOException("No file")

    /** Opens [file] to check it, and keeps its cover. */
    private suspend fun inspect(file: NewFile, name: String): Inspected = try {
        when (val opened = openBook(app, Uri.parse(file.uri))) {
            is OpenResult.Failed -> Inspected.Refused(opened.reason.replaceFirstChar { it.lowercase() })
            is OpenResult.Opened -> {
                val book = opened.book
                try {
                    coverIn(book)?.let { cover ->
                        val to = coverFile(file.fingerprint).apply { parentFile?.mkdirs() }
                        to.outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    }
                    Inspected.Readable(
                        title = book.metadata.title?.trim().orEmpty().ifEmpty { name.removeSuffix(".epub") },
                        author = book.metadata.authors.joinToString(", ") { it.name }.ifBlank { null },
                    )
                } finally {
                    book.close()
                }
            }
        }
    } catch (e: RuntimeException) {
        // A badly made book can trip the EPUB engine.
        SessionLog.log("Book: ${e.javaClass.simpleName} while checking a file", e)
        Inspected.Refused("this book is damaged")
    }

    /** Keeps the cover of a book that came from a backup, now that its [file] is here. */
    private suspend fun addCover(file: NewFile) {
        if (!coverFile(file.fingerprint).exists()) inspect(file, "")
    }

    private fun coverFile(fingerprint: String) = File(app.filesDir, "covers/$fingerprint.jpg")

    /** The book's cover, no larger than the library shows it, or null when it has none that can be drawn. */
    private suspend fun coverIn(book: Publication): Bitmap? {
        val cover = book.linkWithRel("cover")?.let(book::get) ?: return null
        val picture = picture(cover, COVER_WIDTH) ?: return null
        if (picture.width <= COVER_WIDTH) return picture
        return picture.scale(COVER_WIDTH, (picture.height * COVER_WIDTH / picture.width).coerceAtLeast(1))
    }

    /** Keeps access to [uri] after the phone restarts. False when the app that has it doesn't offer that. */
    private fun takeAccess(uri: Uri): Boolean = try {
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (e: SecurityException) {
        false
    }

    /** Deletes the app's own copy, or gives back the access to the reader's file, as Android limits how many an app holds. */
    private fun letGo(uri: String) {
        if (isCopy(uri)) {
            File(Uri.parse(uri).path!!).delete()
            return
        }
        try {
            resolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // A book from a folder has no access of its own; the folder keeps it.
        }
    }

    private fun nameOf(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "Book"

    private fun epubsIn(tree: Uri): List<Uri> {
        val found = mutableListOf<Uri>()
        val folders = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        while (folders.isNotEmpty()) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folders.removeFirst())
            // A folder that can't be listed is left out.
            runCatching { resolver.query(children, columns, null, null, null) }.getOrNull()?.use { row ->
                while (row.moveToNext()) {
                    val id = row.getString(0)
                    val type = row.getString(1)
                    if (type == DocumentsContract.Document.MIME_TYPE_DIR) {
                        folders += id
                    } else if (type == EPUB_TYPE || row.getString(2).orEmpty().endsWith(".epub", ignoreCase = true)) {
                        found += DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    }
                }
            }
        }
        return found
    }
}

const val EPUB_TYPE = "application/epub+zip"
private const val COVER_WIDTH = 480
private const val MB = 1024L * 1024

/** How much of a download is looked at to tell what it is. */
private const val START = 1024
