package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.feedback.SessionLog
import java.io.IOException

/** Why a download stopped by itself. The reader puts it right, then resumes. */
enum class PauseReason { SignIn, Captcha, Forbidden, RateLimited, Network, Storage, Failures, TimeLimit, Wifi }

const val MAX_ATTEMPTS = 3
const val MIN_FREE_BYTES = 200L * 1024 * 1024
private const val MAX_FAILURES_IN_A_ROW = 5
private const val BACKOFF_MILLIS = 5_000L
private const val MAX_WAIT_MILLIS = 10 * 60 * 1000L
private const val PACE_MILLIS = 2_000L

/** [load], one page at a time, with at least two seconds between the end of one load and the start of the next. */
class PacedLoader(
    private val load: (String) -> Page,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val now: () -> Long = System::currentTimeMillis,
) : (String) -> Page {
    private var last: Long? = null

    @Synchronized
    override fun invoke(url: String): Page {
        last?.let { sleep((it + PACE_MILLIS - now()).coerceIn(0, PACE_MILLIS)) }
        return load(url).also { last = now() }
    }
}

/**
 * Downloads a novel's Pending chapters one at a time, in the list's order. Every change
 * of a chapter's state is saved as it happens, so the app can stop at any point and
 * [ChapterFiles.reconcile] then [run] carry on with nothing lost, skipped or done twice.
 * [freeBytes] is the phone's free storage, and [wifiNeeded] is true while the reader wants
 * Wi-Fi only and the phone is on another connection.
 */
class Downloader(
    private val dao: OfflineDao,
    private val files: ChapterFiles,
    private val fetcher: ChapterFetcher,
    private val freeBytes: () -> Long,
    private val sleep: (Long) -> Unit = Thread::sleep,
    private val now: () -> Long = System::currentTimeMillis,
    private val wifiNeeded: () -> Boolean = { false },
) {
    /**
     * Runs until novel [id] has no Pending chapter, the reader pauses or cancels it, or
     * something only the reader can put right stops it. A failure that may pass is tried
     * [MAX_ATTEMPTS] times, waiting longer each time and as long as the site asks.
     */
    fun run(id: Long) {
        val listed = dao.chapterUrls(id).toHashSet()
        var failures = 0
        while (dao.novel(id)?.intent == DownloadIntent.Running) {
            val chapter = dao.nextPending(id) ?: return dao.setIntent(id, DownloadIntent.None, null, now())
            if (freeBytes() < MIN_FREE_BYTES) return pause(id, PauseReason.Storage)
            if (wifiNeeded()) return pause(id, PauseReason.Wifi)
            if (chapter.attempts >= MAX_ATTEMPTS) {
                // Tried this often already, counting tries the app was stopped in.
                dao.updateChapter(chapter.copy(state = ChapterState.Failed, error = chapter.error ?: ChapterError.Network.name))
                continue
            }
            val trying = chapter.copy(state = ChapterState.Downloading, attempts = chapter.attempts + 1)
            dao.updateChapter(trying)
            when (val fetched = fetcher.fetch(chapter.url, chapter.title) { it in listed }) {
                is Fetched.Ok -> {
                    val validating = trying.copy(state = ChapterState.Validating, parts = fetched.parts.joinToString("\n").ifEmpty { null })
                    dao.updateChapter(validating)
                    try {
                        files.save(validating, fetched.chapter, now())
                    } catch (e: IOException) {
                        dao.updateChapter(chapter)
                        return pause(id, PauseReason.Storage)
                    }
                    SessionLog.log("Download: chapter ${chapter.listOrder} saved, try ${trying.attempts}")
                    failures = 0
                }
                is Fetched.Failed -> {
                    val error = fetched.error
                    SessionLog.log("Download: chapter ${chapter.listOrder} failed, $error, try ${trying.attempts}")
                    when {
                        // Needs the reader: leave the chapter as it was and stop.
                        error.pause -> {
                            dao.updateChapter(chapter)
                            return pause(id, PauseReason.valueOf(error.name))
                        }
                        error.retry && trying.attempts < MAX_ATTEMPTS -> {
                            dao.updateChapter(trying.copy(state = ChapterState.Pending, error = error.name))
                            val asked = (fetched.retryAfter ?: 0) * 1000L
                            sleep(maxOf(BACKOFF_MILLIS shl (trying.attempts - 1), asked).coerceAtMost(MAX_WAIT_MILLIS))
                        }
                        // No connection, or the site says slow down: the next chapters would fail the same way.
                        error == ChapterError.Network || error == ChapterError.RateLimited -> {
                            dao.updateChapter(chapter.copy(attempts = 0))
                            return pause(id, PauseReason.valueOf(error.name))
                        }
                        else -> {
                            dao.updateChapter(trying.copy(state = ChapterState.Failed, error = error.name))
                            if (++failures == MAX_FAILURES_IN_A_ROW) return pause(id, PauseReason.Failures)
                        }
                    }
                }
            }
        }
    }

    private fun pause(id: Long, reason: PauseReason) {
        SessionLog.log("Download: paused, $reason")
        dao.setIntent(id, DownloadIntent.Paused, reason.name, now())
    }
}
