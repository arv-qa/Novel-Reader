package com.arvqa.novelreader.backup

import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategory
import com.arvqa.novelreader.data.BookCategoryLink
import com.arvqa.novelreader.data.BookDao
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.data.BookShelfDao
import com.arvqa.novelreader.data.BookVisit
import com.arvqa.novelreader.data.isWebUrl
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** A book in a backup with all the reader keeps about it. The book ids in it mean nothing on another phone. */
internal class SavedBook(val book: Book, val categories: List<String>, val marks: List<BookMark>, val visits: List<BookVisit>)

/** Every book and category, without the EPUB files. */
internal suspend fun savedBooks(books: BookDao, shelf: BookShelfDao): List<SavedBook> {
    val categories = shelf.categories().first().associate { it.id to it.name }
    val links = shelf.categoryLinks().first().groupBy { it.bookId }
    val visits = shelf.history().first().groupBy { it.bookId }
    return books.all().first().map { book ->
        SavedBook(book, links[book.id].orEmpty().mapNotNull { categories[it.categoryId] }, shelf.marks(book.id).first(), visits[book.id].orEmpty())
    }
}

/**
 * Merges [saved] into the library. A book already here goes to the place read last, and
 * keeps its own file, status and highlights. Another book asks for its file when it is
 * opened, or takes it when the same file is added again.
 */
internal suspend fun mergeBook(books: BookDao, shelf: BookShelfDao, saved: SavedBook) {
    val book = saved.book
    val here = books.withFingerprint(book.fingerprint)
    val id = here?.id ?: books.insert(book.copy(id = 0))
    if (here != null) {
        val place = book.place
        val readAt = book.lastReadAt
        if (place != null && readAt != null && isNewer(here.lastReadAt, readAt)) books.savePlace(id, place, book.percent, readAt)
        val status = book.status
        if (here.status == null && status != null) books.setStatus(id, status)
    }
    if (saved.categories.isNotEmpty()) {
        saved.categories.forEach { shelf.addCategory(BookCategory(name = it)) }
        val ids = shelf.categories().first()
        saved.categories.forEach { name ->
            ids.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { shelf.link(BookCategoryLink(id, it.id)) }
        }
    }
    // Two marks at one place differ in when they were made; a note or colour may have changed since.
    val marksNow = shelf.marks(id).first().map { it.place to it.createdAt }.toSet()
    saved.marks.filter { (it.place to it.createdAt) !in marksNow }.forEach { shelf.addMark(it.copy(id = 0, bookId = id)) }
    val visitsNow = shelf.history().first().filter { it.bookId == id }.associate { it.day to it.readAt }
    saved.visits.filter { isNewer(visitsNow[it.day], it.readAt) }.forEach { shelf.recordVisit(it.copy(bookId = id)) }
}

internal fun SavedBook.toJson(): JSONObject = JSONObject()
    .put("fingerprint", book.fingerprint)
    .put("uri", book.uri)
    .put("title", book.title)
    .put("author", book.author)
    .put("added_at", book.addedAt)
    .put("place", book.place)
    .put("percent", book.percent.toDouble())
    .put("last_read_at", book.lastReadAt)
    .put("status", book.status)
    .put("link", book.link)
    .put("keep", book.keep)
    .put("categories", JSONArray(categories))
    .put(
        "marks",
        JSONArray(
            marks.map {
                JSONObject()
                    .put("place", it.place)
                    .put("chapter", it.chapter)
                    .put("text", it.text)
                    .put("color", it.color)
                    .put("note", it.note)
                    .put("created_at", it.createdAt)
            },
        ),
    )
    .put(
        "history",
        JSONArray(
            visits.map {
                JSONObject()
                    .put("day", it.day)
                    .put("place", it.place)
                    .put("chapter", it.chapter)
                    .put("percent", it.percent.toDouble())
                    .put("read_at", it.readAt)
            },
        ),
    )

/** Null for a book without a real fingerprint, which names files in the app. */
internal fun savedBookFrom(json: JSONObject): SavedBook? {
    val fingerprint = json.getString("fingerprint")
    if (!isFingerprint(fingerprint)) return null
    val categories = json.optJSONArray("categories")
    return SavedBook(
        Book(
            fingerprint = fingerprint,
            uri = restoredUri(json.getString("uri")),
            title = json.getString("title"),
            author = json.optStringOrNull("author"),
            addedAt = json.getLong("added_at"),
            place = json.optStringOrNull("place"),
            percent = json.getDouble("percent").toFloat(),
            lastReadAt = if (json.isNull("last_read_at")) null else json.getLong("last_read_at"),
            status = json.optStringOrNull("status"),
            link = json.optStringOrNull("link")?.takeIf(::isWebUrl),
            keep = json.optBoolean("keep"),
        ),
        categories = if (categories == null) emptyList() else (0 until categories.length()).map { categories.getString(it) },
        marks = json.optJSONArray("marks").objects().map {
            BookMark(
                bookId = 0,
                place = it.getString("place"),
                chapter = it.optStringOrNull("chapter"),
                text = it.getString("text"),
                color = if (it.isNull("color")) null else it.getInt("color"),
                note = it.optStringOrNull("note"),
                createdAt = it.getLong("created_at"),
            )
        },
        visits = json.optJSONArray("history").objects().map {
            BookVisit(
                bookId = 0,
                day = it.getLong("day"),
                place = it.getString("place"),
                chapter = it.optStringOrNull("chapter"),
                percent = it.getDouble("percent").toFloat(),
                readAt = it.getLong("read_at"),
            )
        },
    )
}

internal fun isFingerprint(text: String) = Regex("[0-9a-f]{64}").matches(text)

/** The file at [uri] when another app holds it. The app's own copies aren't in the backup, and a backup can't name files in the app. */
internal fun restoredUri(uri: String) = if (uri.startsWith("content://")) uri else ""
