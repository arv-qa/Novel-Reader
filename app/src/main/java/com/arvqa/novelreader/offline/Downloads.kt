package com.arvqa.novelreader.offline

import android.content.Intent
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.feedback.SessionLog
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * The offline library as the app uses it: checks a novel's chapter list, queues its
 * chapters, and opens the ones that are saved. One for the whole app, so every page the
 * check and the downloads load goes through the same paced loader, one at a time.
 */
class Downloads(private val app: NovelReaderApp) {
    val dao = app.database.offline()
    private val files by lazy { ChapterFiles(app.folder.novels, dao) }
    private val load = PacedLoader(PageLoader(app)::load)
    private val fetcher = ChapterFetcher(load, app.settings::readerSelectorFor)
    private val network = app.getSystemService(ConnectivityManager::class.java)
    private val downloader by lazy {
        Downloader(
            dao, files, fetcher,
            freeBytes = { app.filesDir.usableSpace },
            wifiNeeded = { app.settings.downloadOnWifiOnly && network.isActiveNetworkMetered },
            sleep = ::sleepWhileRunning,
        )
    }

    /** Repairs and downloads run here one after another, so a repair never meets a download half done. */
    private val queue = Executors.newSingleThreadExecutor()

    /** The chapter list being checked, as its normalized address, or null. */
    var checking by mutableStateOf<String?>(null)
        private set

    /**
     * Reads the chapter list at [indexUrl] and tries a few of its chapters, then keeps the
     * report and the list. A novel already in the library is checked only when asked [again],
     * which also finds its new chapters. [title] names a novel new to the library.
     */
    fun check(indexUrl: String, title: String?, again: Boolean) {
        val key = normalizeUrl(indexUrl)
        if (checking != null) return
        checking = key
        thread(name = "feasibility") {
            try {
                if (again || dao.novelAt(key) == null) {
                    val check = checkFeasibility(indexUrl, load, fetcher)
                    val now = System.currentTimeMillis()
                    app.database.runInTransaction {
                        val id = dao.novelAt(key)?.id
                            ?: dao.insertNovel(OfflineNovel(title = title, siteDomain = hostOf(key).orEmpty(), indexUrl = key, updatedAt = now))
                        dao.setReport(id, check.report.encode(), now)
                        val (new, known) = mergeChapters(id, dao.chaptersOf(id), check).partition { it.id == 0L }
                        dao.insertChapters(new)
                        dao.updateChapters(known)
                    }
                    val report = check.report
                    SessionLog.log(
                        "Download check: ${report.outcome}, ${report.discovered} chapters on ${report.pages} pages, ${report.inferred} worked out, " +
                            "${report.passed} of ${report.samples.size} samples read, problem ${report.problem}, stopped by ${report.stop}",
                    )
                }
            } catch (e: Exception) {
                SessionLog.log("Download check failed: ${e.javaClass.simpleName}", e)
            } finally {
                checking = null
            }
        }
    }

    /** Queues the chapters of novel [id] from [from] to [to] in the list's order and starts downloading. */
    fun download(id: Long, from: Int, to: Int) = background {
        dao.choose(id, from, to)
        start(id)
    }

    fun resume(id: Long) = background { start(id) }

    fun retryFailed(id: Long) = background {
        dao.retryFailed(id)
        start(id)
    }

    /** The chapter being loaded is still saved; the next one is not started. */
    fun pause(id: Long) = background { dao.setIntent(id, DownloadIntent.Paused, null, System.currentTimeMillis()) }

    /** Stops the download and forgets the chapters still waiting. Saved chapters stay. */
    fun cancel(id: Long) = background {
        dao.setIntent(id, DownloadIntent.Cancelled, null, System.currentTimeMillis())
        dao.unchoose(id)
    }

    /** Removes novel [id] and its saved chapters from the phone. */
    fun delete(id: Long) = background {
        val urls = dao.chapterUrls(id)
        dao.deleteNovel(id)
        files.delete(urls)
    }

    /** The database is never used on the main thread. */
    private fun background(work: () -> Unit) {
        thread(block = work)
    }

    private fun start(id: Long) {
        dao.setIntent(id, DownloadIntent.Running, null, System.currentTimeMillis())
        app.startForegroundService(Intent(app, DownloadService::class.java))
    }

    /**
     * Call when the app opens: puts right what a crash or restart left half done, then
     * carries on with a download that was running. A paused or cancelled one stays so.
     */
    fun resumeOnOpen() = queue.execute {
        try {
            files.reconcile(System.currentTimeMillis())
            if (dao.runningNovel() != null) app.startForegroundService(Intent(app, DownloadService::class.java))
        } catch (e: Exception) {
            // Android refuses to start the service once the app has left the screen; Resume starts it then.
            SessionLog.log("Download not resumed: ${e.javaClass.simpleName}", e)
        }
    }

    /**
     * Downloads what the reader asked for, one novel after another, then calls [done]
     * with the last novel worked on. For [DownloadService], which keeps the app alive meanwhile.
     */
    fun drain(done: (OfflineNovel?) -> Unit) = queue.execute {
        var last: Long? = null
        try {
            files.reconcile(System.currentTimeMillis())
            while (true) {
                val novel = dao.runningNovel() ?: break
                last = novel.id
                downloader.run(novel.id)
            }
        } catch (e: Exception) {
            SessionLog.log("Download stopped: ${e.javaClass.simpleName}", e)
            runCatching { dao.pauseRunning(PauseReason.Failures.name, System.currentTimeMillis()) }
        }
        done(runCatching { last?.let(dao::novel) }.getOrNull())
    }

    /**
     * The saved text of the chapter at [url], or null when it isn't downloaded. Its
     * Previous and Next lead through the novel's chapter list, saved or not.
     */
    fun open(url: String): Chapter? {
        val chapter = files.open(url) ?: return null
        val row = dao.chapter(normalizeUrl(url)) ?: return chapter
        return chapter.copy(
            prevUrl = dao.previous(row.novelId, row.listOrder) ?: chapter.prevUrl,
            nextUrl = dao.next(row.novelId, row.listOrder) ?: chapter.nextUrl,
        )
    }

    /** A wait between tries, cut short when the reader pauses or cancels. */
    private fun sleepWhileRunning(millis: Long) {
        val end = System.currentTimeMillis() + millis
        while (dao.runningNovel() != null) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) return
            Thread.sleep(left.coerceAtMost(1000))
        }
    }
}
