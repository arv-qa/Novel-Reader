package com.arvqa.novelreader.storage

import android.content.Context
import com.arvqa.novelreader.feedback.SessionLog
import java.io.File
import java.io.IOException

/**
 * The app's own files that the reader may want to see, in one folder that a file manager
 * shows: Android/media/com.arvqa.novelreader/NovelReader. It needs no permission, and
 * Android deletes it with the app, so backups are kept apart, by [BackupFolder].
 * The database, settings, website data and compiled filters stay in private storage.
 *
 * The first use of each folder makes it, and moves the files of versions before 6.1.0
 * into it, so call these off the main thread.
 */
class AppFolder(private val context: Context) {
    private val root: File by lazy {
        @Suppress("DEPRECATION") // Its replacement, MediaStore, is for pictures, music and video.
        val shared = context.externalMediaDirs.firstOrNull()?.let { File(it, "NovelReader") }
        // Private storage when the phone doesn't offer the shared folder.
        val root = shared?.takeIf { it.isDirectory || it.mkdirs() } ?: File(context.filesDir, "NovelReader")
        FOLDERS.forEach { File(root, it).mkdirs() }
        // Keeps book covers and pictures out of the phone's gallery.
        runCatching { File(root, ".nomedia").createNewFile() }
        root
    }

    val logs: File by lazy { File(root, LOGS) }

    /** Copies of books added by a link, which are cleared when they take too much room. */
    val cachedBooks: File by lazy { File(root, CACHE) }

    /** Copies of books added by a link that the reader chose to keep on the phone. */
    val keptBooks: File by lazy { File(root, BOOKS) }

    /** The chapters of downloaded novels. */
    val novels: File by lazy { moved("downloads", NOVELS) }

    /** The chapters saved one at a time from Reader Mode. */
    val savedChapters: File by lazy { moved("offline", SAVED) }

    private fun moved(old: String, new: String): File = moveFolder(File(context.filesDir, old), File(root, new))

    private companion object {
        const val LOGS = "Logs"
        const val CACHE = "Cache"
        const val BOOKS = "Books"
        const val NOVELS = "Chapters/Novels"
        const val SAVED = "Chapters/Saved"
        val FOLDERS = listOf(LOGS, CACHE, BOOKS, NOVELS, SAVED)
    }
}

/**
 * Moves the files in [from] to [to], and returns the folder to use: [to], or still [from]
 * when they can't all be moved, as when storage is full. [from] counts until every file
 * is copied, so stopping the app at any point loses nothing.
 */
internal fun moveFolder(from: File, to: File): File {
    // Renamed before it is deleted, so half a folder is never moved again over newer files.
    val done = File(from.path + ".moved")
    done.deleteRecursively()
    if (!from.exists()) return to
    return try {
        from.copyRecursively(to, overwrite = true)
        if (!from.renameTo(done)) throw IOException("The old folder can't be renamed")
        done.deleteRecursively()
        SessionLog.log("Storage: moved ${to.name} to the app's folder")
        to
    } catch (e: IOException) {
        SessionLog.log("Storage: ${to.name} not moved", e)
        to.deleteRecursively()
        from
    }
}
