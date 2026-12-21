package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import java.io.IOException

/** The offline tables in memory. [failNextUpdate] stands in for the app dying before a row is saved. */
class FakeOfflineDao : OfflineDao {
    val rows = LinkedHashMap<Long, OfflineChapter>()
    var failNextUpdate = false

    fun add(chapter: OfflineChapter): OfflineChapter =
        chapter.copy(id = rows.size + 1L).also { rows[it.id] = it }

    override fun chapters(): List<OfflineChapter> = rows.values.toList()

    override fun chapter(url: String): OfflineChapter? = rows.values.find { it.url == url }

    override fun updateChapter(chapter: OfflineChapter) {
        if (failNextUpdate) {
            failNextUpdate = false
            throw IOException("stopped before the row was saved")
        }
        rows[chapter.id] = chapter
    }
}
