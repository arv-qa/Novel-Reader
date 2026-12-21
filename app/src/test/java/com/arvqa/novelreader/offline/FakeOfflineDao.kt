package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.OfflineNovel

/** Stands in for the app being stopped at that point. */
class Killed : RuntimeException("stopped")

/** The offline tables in memory. [failNextUpdate] stops the app just before a chapter row is saved. */
class FakeOfflineDao : OfflineDao {
    val novels = LinkedHashMap<Long, OfflineNovel>()
    val rows = LinkedHashMap<Long, OfflineChapter>()
    var failNextUpdate = false

    fun add(novel: OfflineNovel): OfflineNovel = novel.copy(id = novels.size + 1L).also { novels[it.id] = it }

    fun add(chapter: OfflineChapter): OfflineChapter = chapter.copy(id = rows.size + 1L).also { rows[it.id] = it }

    override fun chapters(): List<OfflineChapter> = rows.values.toList()

    override fun chapter(url: String): OfflineChapter? = rows.values.find { it.url == url }

    override fun updateChapter(chapter: OfflineChapter) {
        if (failNextUpdate) {
            failNextUpdate = false
            throw Killed()
        }
        rows[chapter.id] = chapter
    }

    override fun chapterUrls(novelId: Long): List<String> = rows.values.filter { it.novelId == novelId }.map { it.url }

    override fun nextPending(novelId: Long): OfflineChapter? =
        rows.values.filter { it.novelId == novelId && it.state == ChapterState.Pending }.minByOrNull { it.listOrder }

    override fun novel(id: Long): OfflineNovel? = novels[id]

    override fun setIntent(id: Long, intent: DownloadIntent, pauseReason: String?, now: Long) {
        novels[id] = novels.getValue(id).copy(intent = intent, pauseReason = pauseReason, updatedAt = now)
    }
}
