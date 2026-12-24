package com.arvqa.novelreader.books

import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookDao
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Larger files are refused, and so are books that unpack to more than [MAX_UNPACKED_BYTES]. */
const val MAX_FILE_BYTES = 500L * 1024 * 1024
const val MAX_UNPACKED_BYTES = 1024L * 1024 * 1024

/**
 * A file to add. [lasting] files can be read again after the phone restarts. The others
 * come from apps that share a file only once, so [uri] is a copy in the app's cache,
 * as it is for a file downloaded from [link]. Such a copy stays on the phone with [keep].
 */
class NewFile(val fingerprint: String, val uri: String, val lasting: Boolean, val link: String? = null, val keep: Boolean = false)

/** What opening a file to add it found out. */
sealed interface Inspected {
    class Readable(val title: String, val author: String?) : Inspected

    class Refused(val reason: String) : Inspected
}

sealed interface AddResult {
    class Added(val id: Long) : AddResult

    class AlreadyHere(val id: Long) : AddResult

    class Refused(val reason: String) : AddResult
}

/**
 * Adds [file] to the library once [inspect] has opened it. A book already there keeps its
 * place, and moves to [file] when its own file is no longer [readable] or was only a copy,
 * which a link makes better too, as the book can then be downloaded again.
 */
internal suspend fun addBook(
    dao: BookDao,
    file: NewFile,
    readable: (uri: String) -> Boolean,
    now: Long,
    inspect: suspend () -> Inspected,
): AddResult {
    dao.withFingerprint(file.fingerprint)?.let { here ->
        val better = isCopy(here.uri) && (file.lasting || (file.link != null && here.link == null))
        if (better || !readable(here.uri)) {
            dao.setFile(here.id, file.uri, link = file.link ?: here.link.takeIf { !file.lasting }, keep = file.keep)
        }
        return AddResult.AlreadyHere(here.id)
    }
    return when (val found = inspect()) {
        is Inspected.Refused -> AddResult.Refused(found.reason)
        is Inspected.Readable -> AddResult.Added(
            dao.insert(
                Book(
                    fingerprint = file.fingerprint, uri = file.uri, title = found.title, author = found.author, addedAt = now,
                    link = file.link, keep = file.keep,
                ),
            ),
        )
    }
}

/** Whether [uri] is the app's own copy, not a file the reader chose. */
internal fun isCopy(uri: String): Boolean = uri.startsWith("file:")

/** The SHA-256 of [file], also written to [copy] when given, or null when it has more than [maxBytes]. */
internal fun fingerprint(file: InputStream, copy: OutputStream? = null, maxBytes: Long = MAX_FILE_BYTES): String? {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = file.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) return null
        digest.update(buffer, 0, read)
        copy?.write(buffer, 0, read)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** What came of adding several files, in one sentence for each kind. [refused] are file names with the reason. */
internal fun addedMessage(added: Int, alreadyHere: Int, refused: List<Pair<String, String>>): String {
    fun books(count: Int) = if (count == 1) "1 book" else "$count books"
    val parts = buildList {
        if (added > 0) add("Added ${books(added)}.")
        if (alreadyHere > 0) add("${books(alreadyHere)} already in the library.")
        refused.take(5).forEach { (name, reason) -> add("$name: $reason.") }
        if (refused.size > 5) add("${refused.size - 5} more files couldn't be added.")
    }
    return parts.joinToString("\n").ifEmpty { "No EPUB files found." }
}
