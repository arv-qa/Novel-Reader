package com.arvqa.novelreader.backup

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.storage.BackupFile
import com.arvqa.novelreader.storage.BackupFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EVERY_MILLIS = 15 * 60 * 1000L
private const val LOOKED = "looked_for_backup"

/**
 * Saves a backup by itself when the reader leaves the app, and restores the newest one
 * into a new installation. An installation with anything in its library is never restored
 * into, so an update keeps what is there.
 */
class AutoBackup(private val context: Context, private val database: AppDatabase, private val settings: Settings) {
    private val folder = BackupFolder(context)
    private val prefs = context.getSharedPreferences("auto_backup", Context.MODE_PRIVATE)
    private val scope = MainScope()
    private var savedAt = 0L

    /** Where the folder picker starts. */
    val start: Uri get() = folder.start

    /** Saves a backup, unless there is nothing to save or the last one is only minutes old. */
    fun save() {
        val now = System.currentTimeMillis()
        if (now - savedAt < EVERY_MILLIS || !prefs.getBoolean(LOOKED, false)) return
        savedAt = now
        scope.launch {
            try {
                if (isLibraryEmpty()) return@launch
                val text = exportBackup(database, settings)
                withContext(Dispatchers.IO) { folder.save(text) }
                SessionLog.log("Automatic backup saved, ${text.length / 1024} KB")
            } catch (e: Exception) {
                savedAt = 0
                SessionLog.log("Automatic backup failed: ${e.javaClass.simpleName}", e)
            }
        }
    }

    /**
     * The first time the app opens, restores the newest backup it can read by itself. True
     * when the reader has to be asked for the folder, as Android hides a backup that an
     * earlier installation made. Restored is told to [onRestored].
     */
    suspend fun restoreOnFirstRun(onRestored: () -> Unit): Boolean {
        if (prefs.getBoolean(LOOKED, false)) return false
        if (isLibraryEmpty()) {
            if (restore { folder.own() }) {
                onRestored()
            } else {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                if (info.firstInstallTime == info.lastUpdateTime) return true
            }
        }
        stopLooking()
        return false
    }

    /** Restores the newest backup in the folder [tree] that the reader picked. False when there is none. */
    suspend fun restoreFrom(tree: Uri): Boolean = restore { folder.inside(tree) }.also { if (it) stopLooking() }

    /** Doesn't look for a backup again; from now on the app saves its own. */
    fun stopLooking() = prefs.edit().putBoolean(LOOKED, true).apply()

    /** Restores the first of the backups [find] gives that can be read. */
    private suspend fun restore(find: () -> List<BackupFile>): Boolean {
        val files = try {
            withContext(Dispatchers.IO) { find() }
        } catch (e: Exception) {
            SessionLog.log("Backups not listed: ${e.javaClass.simpleName}", e)
            return false
        }
        SessionLog.log("Backups found: ${files.size}")
        return files.any { file ->
            try {
                importBackup(database, settings, withContext(Dispatchers.IO) { folder.read(file) })
                SessionLog.log("Backup restored")
                true
            } catch (e: Exception) {
                SessionLog.log("Backup not restored: ${e.javaClass.simpleName}", e)
                false
            }
        }
    }

    private suspend fun isLibraryEmpty() = database.chapterProgress().all().isEmpty() &&
        database.bookmarks().all().first().isEmpty() &&
        database.history().all().first().isEmpty() &&
        database.books().all().first().isEmpty()
}

/** Restores a backup the first time the app opens, asking for its folder only after a new installation. */
@Composable
fun RestoreBackup(backups: AutoBackup) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    LaunchedEffect(backups) { asking = backups.restoreOnFirstRun { toast("Backup restored") } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        tree ?: return@rememberLauncherForActivityResult
        scope.launch {
            if (backups.restoreFrom(tree)) {
                asking = false
                toast("Backup restored")
            } else {
                toast("No backup that can be read in that folder")
            }
        }
    }
    if (!asking) return
    fun skip() {
        asking = false
        backups.stopLooking()
    }
    AlertDialog(
        onDismissRequest = ::skip,
        title = { Text("Restore your library?") },
        text = {
            Text(
                "If you had NovelReader on this phone before, its backups are in Download > NovelReader. " +
                    "Tap Choose folder, then Use this folder, to bring back your reading progress, bookmarks, history and books.",
            )
        },
        confirmButton = { TextButton(onClick = { picker.launch(backups.start) }) { Text("Choose folder") } },
        dismissButton = { TextButton(onClick = ::skip) { Text("Skip") } },
    )
}
