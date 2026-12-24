package com.arvqa.novelreader.books

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.scale
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookDao
import com.arvqa.novelreader.data.BookShelfDao
import com.arvqa.novelreader.data.BookVisit
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.settings.Settings
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/**
 * The books in the Books section: adds, finds and removes them, and keeps the reader's
 * place. Books stay in the files the reader chose; only their covers are kept here. One
 * for the whole app, so adding many books goes on while the browser shows.
 */
class BookLibrary(private val app: Context, val dao: BookDao, val shelf: BookShelfDao, private val settings: Settings) {
    private val scope: CoroutineScope = MainScope()
    private val adding = Mutex()
    private val resolver = app.contentResolver

    /** How far adding books has come, or null when none are being added. */
    var progress by mutableStateOf<String?>(null)
        private set

    /** What came of adding or finding books, until the reader closes it. */
    var message by mutableStateOf<String?>(null)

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
    fun add(uris: List<Uri>, open: Boolean = false) = adding {
        val results = addAll(uris.map { it to takeAccess(it) })
        toOpen = when (val only = results.singleOrNull()) {
            is AddResult.AlreadyHere -> only.id
            is AddResult.Added -> if (open) only.id else null
            else -> null
        }
        if (toOpen != null) message = null
    }

    /** Adds every EPUB in the folder [tree] and the folders inside it. */
    fun addFolder(tree: Uri) = adding {
        takeAccess(tree)
        progress = "Looking for EPUB files"
        val files = withContext(Dispatchers.IO) { epubsIn(tree) }
        addAll(files.map { it to true })
    }

    /** Points [book] at [uri], where the reader found its file. */
    fun locate(book: Book, uri: Uri) = adding {
        val lasting = takeAccess(uri)
        val file = withContext(Dispatchers.IO) { runCatching { read(uri, lasting) }.getOrNull() }
        if (file?.fingerprint == book.fingerprint) {
            dao.setUri(book.id, file.uri)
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

    /** Runs [work] after any books already being added, showing [progress] meanwhile. */
    private fun adding(work: suspend () -> Unit) {
        scope.launch {
            adding.withLock {
                message = null
                progress = "Adding"
                try {
                    work()
                } finally {
                    progress = null
                }
            }
        }
    }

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
        if (lasting) dao.at(uri.toString())?.let { return AddResult.AlreadyHere(it.id) }
        val file = try {
            read(uri, lasting)
        } catch (e: Exception) {
            // Another app reads the file for us, and may fail in any way.
            return AddResult.Refused("the file can't be read")
        } ?: return AddResult.Refused("the file is too large")
        val result = addBook(dao, file, ::isReadable, System.currentTimeMillis()) { inspect(file, name) }
        val kept = when (result) {
            is AddResult.Added -> true
            is AddResult.AlreadyHere -> dao.get(result.id)?.uri == file.uri
            is AddResult.Refused -> false
        }
        if (!kept) letGo(file.uri)
        return result
    }

    /** Reads the file at [uri] once for its fingerprint, and copies it to the cache unless [lasting]. Null when it is too large. */
    private fun read(uri: Uri, lasting: Boolean): NewFile? {
        if (lasting) return open(uri).use { fingerprint(it) }?.let { NewFile(it, uri.toString(), lasting = true) }
        val folder = File(app.cacheDir, "books").apply { mkdirs() }
        val copy = File(folder, "new.part")
        try {
            val fingerprint = open(uri).use { from -> copy.outputStream().use { fingerprint(from, it) } } ?: return null
            val kept = File(folder, "$fingerprint.epub")
            if (!copy.renameTo(kept)) throw IOException("The copy can't be kept")
            return NewFile(fingerprint, Uri.fromFile(kept).toString(), lasting = false)
        } finally {
            copy.delete()
        }
    }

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
        SessionLog.log("Book: ${e.javaClass.simpleName} while checking a file")
        Inspected.Refused("this book is damaged")
    }

    private fun coverFile(fingerprint: String) = File(app.filesDir, "covers/$fingerprint.jpg")

    /** The book's cover, no larger than the library shows it, or null when it has none that can be drawn. */
    private suspend fun coverIn(book: Publication): Bitmap? {
        val cover = book.linkWithRel("cover")?.let(book::get) ?: return null
        val size = cover.length().getOrNull() ?: return null
        if (size > MAX_COVER_BYTES) return null
        val bytes = cover.read().getOrNull() ?: return null
        // Measured first, as a small file can hold a picture too big for memory.
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = Integer.highestOneBit(maxOf(options.outWidth / COVER_WIDTH, options.outHeight / (COVER_WIDTH * 2), 1))
        val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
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
private const val MAX_COVER_BYTES = 30L * 1024 * 1024
