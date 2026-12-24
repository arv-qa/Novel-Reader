package com.arvqa.novelreader.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val PREFIX = "NovelReader-backup-"
private const val DAYS_KEPT = 3
private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

/** A backup file, with the [name] that says when it was made. */
class BackupFile(val name: String, val uri: Uri)

/**
 * The automatic backups, in Download/NovelReader, which stays on the phone when the app is
 * uninstalled. Writing there needs no permission. Android lets an app read only the files
 * that this installation of it made, so after a reinstall the reader picks the folder once.
 *
 * The methods use the phone's storage, so call them off the main thread.
 */
class BackupFolder(private val context: Context) {
    private val resolver = context.contentResolver
    private val path = "${Environment.DIRECTORY_DOWNLOADS}/NovelReader"

    /** Where the folder picker starts. */
    val start: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")

    /** Saves [text] as a new backup, then deletes the older ones that [outdated] names. */
    fun save(text: String, now: LocalDateTime = LocalDateTime.now()) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, backupName(now))
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            put(MediaStore.MediaColumns.IS_PENDING, 1) // Hidden until it is whole.
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No storage for the backup")
        try {
            val out = resolver.openOutputStream(uri, "wt") ?: throw IOException("The backup can't be written")
            out.bufferedWriter().use { it.write(text) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        val files = own()
        val outdated = outdated(files.map { it.name })
        files.filter { it.name in outdated }.forEach { resolver.delete(it.uri, null, null) }
    }

    /** The backups this installation of the app made, newest first. */
    fun own(): List<BackupFile> {
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
        val where = "${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        return resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, columns, where, arrayOf("$path/"), null).use { row ->
            buildList {
                while (row?.moveToNext() == true) {
                    add(BackupFile(row.getString(1), MediaStore.Downloads.EXTERNAL_CONTENT_URI.buildUpon().appendPath(row.getString(0)).build()))
                }
            }
        }.newestFirst()
    }

    /** The backups in the folder [tree] that the reader picked, newest first. */
    fun inside(tree: Uri): List<BackupFile> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return resolver.query(children, columns, null, null, null).use { row ->
            buildList {
                while (row?.moveToNext() == true) {
                    add(BackupFile(row.getString(1), DocumentsContract.buildDocumentUriUsingTree(tree, row.getString(0))))
                }
            }
        }.newestFirst()
    }

    fun read(file: BackupFile): String =
        resolver.openInputStream(file.uri)?.bufferedReader()?.use { it.readText() } ?: throw IOException("The backup can't be read")

    private fun List<BackupFile>.newestFirst() = filter { isBackupName(it.name) }.sortedByDescending { it.name }
}

internal fun backupName(at: LocalDateTime) = "$PREFIX${STAMP.format(at)}.json"

internal fun isBackupName(name: String) = name.startsWith(PREFIX) && name.endsWith(".json")

/** Of the backups [names], those not needed: all but the last one of each of the last [DAYS_KEPT] days with one. */
internal fun outdated(names: List<String>): Set<String> {
    val lastOfDay = names.filter(::isBackupName).sortedDescending().distinctBy { it.removePrefix(PREFIX).take("yyyy-MM-dd".length) }
    return names.filter(::isBackupName).toSet() - lastOfDay.take(DAYS_KEPT).toSet()
}
