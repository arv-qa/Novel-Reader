package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

private const val TEMP = ".tmp"
private const val QUARANTINE_DAYS = 7

/**
 * The text of downloaded chapters: one file each in [dir], named by a hash of the
 * chapter's address, with its row in [dao]. A chapter can be read offline only when its
 * row is Verified, its file exists and the file matches the row's checksum.
 *
 * Renaming a file and saving its row can't happen as one step, so [reconcile] puts right
 * whatever a crash between them left behind. Files that match no Verified row are moved
 * to a quarantine folder, not deleted, and kept there for [QUARANTINE_DAYS] days.
 *
 * The methods read and write files and the database, so call them off the main thread.
 */
class ChapterFiles(private val dir: File, private val dao: OfflineDao) {
    private val quarantine = File(dir, "quarantine")

    /**
     * Saves [chapter] as the text of [row] and marks the row Verified: a temporary file,
     * flushed to storage, then renamed into place, then the row. Throws [IOException] when
     * the file can't be written, as when storage is full, leaving no file and the row as it was.
     */
    fun save(row: OfflineChapter, chapter: Chapter, now: Long): OfflineChapter {
        dir.mkdirs()
        val bytes = encodeChapter(chapter.copy(url = row.url), now).toByteArray()
        val temp = File(dir, fileName(row.url) + TEMP)
        try {
            FileOutputStream(temp).use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(temp.toPath(), file(row.url).toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
        return verified(row, bytes, now)
    }

    /** The saved text of the chapter at [url], or null when it can't be read offline. */
    fun open(url: String, now: Long = System.currentTimeMillis()): Chapter? {
        val row = dao.chapter(normalizeUrl(url))?.takeIf { it.state == ChapterState.Verified } ?: return null
        val file = file(row.url)
        if (!file.exists()) {
            fail(row, ChapterError.MissingFile)
            return null
        }
        val bytes = file.readBytes()
        val chapter = decodeChapter(String(bytes))?.first
        if (sha256(bytes) != row.sha256 || chapter == null) {
            quarantine(file, now)
            fail(row, ChapterError.Corrupted)
            return null
        }
        return chapter
    }

    /**
     * Makes the files and the rows agree after the app was stopped at any point. Run it at
     * startup, before any download resumes. Running it again changes nothing more.
     */
    fun reconcile(now: Long) {
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        files.filter { it.name.endsWith(TEMP) }.forEach { it.delete() }

        val known = HashSet<String>()
        for (row in dao.chapters()) {
            val file = file(row.url)
            known += file.name
            when (row.state) {
                // Stopped mid-download. A finished file means only the row was not saved yet.
                ChapterState.Downloading, ChapterState.Validating ->
                    if (!adopt(row, file, now)) {
                        if (file.exists()) quarantine(file, now)
                        dao.updateChapter(row.copy(state = ChapterState.Pending))
                    }
                ChapterState.Verified -> if (!file.exists()) fail(row, ChapterError.MissingFile)
                else -> if (file.exists()) quarantine(file, now)
            }
        }
        files.filter { !it.name.endsWith(TEMP) && it.name !in known }.forEach { quarantine(it, now) }

        val expired = now - QUARANTINE_DAYS * 24 * 60 * 60 * 1000L
        quarantine.listFiles().orEmpty().filter { it.lastModified() < expired }.forEach { it.delete() }
    }

    /** Deletes the saved text of the chapters at [urls], whose rows are gone. */
    fun delete(urls: List<String>) = urls.forEach { file(it).delete() }

    /** Marks [row] Verified from [file] when the file is this chapter's whole saved text. */
    private fun adopt(row: OfflineChapter, file: File, now: Long): Boolean {
        if (!file.exists()) return false
        val bytes = file.readBytes()
        val chapter = decodeChapter(String(bytes))?.first ?: return false
        if (normalizeUrl(chapter.url) != row.url) return false
        verified(row, bytes, now)
        return true
    }

    private fun verified(row: OfflineChapter, bytes: ByteArray, now: Long): OfflineChapter {
        val verified = row.copy(
            state = ChapterState.Verified, sha256 = sha256(bytes), bytes = bytes.size.toLong(), verifiedAt = now, error = null,
        )
        dao.updateChapter(verified)
        return verified
    }

    private fun fail(row: OfflineChapter, error: ChapterError) =
        dao.updateChapter(row.copy(state = ChapterState.Failed, error = error.name, sha256 = null, bytes = null, verifiedAt = null))

    private fun quarantine(file: File, now: Long) {
        quarantine.mkdirs()
        val moved = File(quarantine, file.name)
        Files.move(file.toPath(), moved.toPath(), StandardCopyOption.REPLACE_EXISTING)
        moved.setLastModified(now)
    }

    private fun file(url: String) = File(dir, fileName(url))
}

private fun fileName(url: String) = sha256(url.toByteArray()) + ".txt"

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
