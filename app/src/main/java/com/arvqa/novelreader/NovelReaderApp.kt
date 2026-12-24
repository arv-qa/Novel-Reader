package com.arvqa.novelreader

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.Room
import com.arvqa.novelreader.adblock.AdblockRustEngine
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.books.BookLibrary
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.offline.Downloads
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.update.UpdateWorker
import java.io.File
import kotlin.concurrent.thread

class NovelReaderApp : Application() {
    /** Null until the filter engine has loaded on a background thread. */
    var filterEngine by mutableStateOf<FilterEngine?>(null)
        private set

    val database by lazy { Room.databaseBuilder(this, AppDatabase::class.java, "novelreader.db").build() }

    val settings by lazy { Settings(this) }

    val downloads by lazy { Downloads(this) }

    val books by lazy { BookLibrary(this, database.books(), database.bookShelf(), settings) }

    override fun onCreate() {
        super.onCreate()
        SessionLog.log("App started")
        thread(name = "filter-engine") { filterEngine = loadFilterEngine() }
        UpdateWorker.schedule(this)
    }

    /** Loads the compiled engine from disk, compiling the bundled lists first after an install or update. */
    private fun loadFilterEngine(): FilterEngine {
        val cache = File(noBackupFilesDir, "filters.dat")
        val installed = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
        if (cache.lastModified() < installed) {
            val lists = assets.list("filterlists")!!.map { name ->
                assets.open("filterlists/$name").bufferedReader().use { it.readText() }
            }
            val tmp = File(noBackupFilesDir, "filters.tmp")
            tmp.writeBytes(AdblockRustEngine.compile(lists))
            tmp.renameTo(cache)
        }
        return checkNotNull(AdblockRustEngine.load(cache.readBytes())) { "Unreadable filter cache" }
    }
}
