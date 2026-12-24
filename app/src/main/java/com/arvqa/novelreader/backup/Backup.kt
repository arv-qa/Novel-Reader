package com.arvqa.novelreader.backup

import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.Bookmark
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.Highlight
import com.arvqa.novelreader.data.HistoryEntry
import com.arvqa.novelreader.data.NovelStatus
import com.arvqa.novelreader.data.isWebUrl
import com.arvqa.novelreader.settings.Settings
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** Bumped when the file's layout changes, so an older app can refuse a newer file. */
const val BACKUP_FORMAT = 3

/**
 * Reading progress, bookmarks, history, highlights, novel statuses, books (without their files)
 * and settings as one JSON document. Settings are read on the main thread, so call this from there; the database calls suspend.
 */
suspend fun exportBackup(database: AppDatabase, settings: Settings): String {
    val json = JSONObject()
        .put("format", BACKUP_FORMAT)
        .put("exported_at", System.currentTimeMillis())
        .put("settings", settings.toJson())
        .put("chapter_progress", JSONArray(database.chapterProgress().all().map { it.toJson() }))
        .put("bookmarks", JSONArray(database.bookmarks().all().first().map { it.toJson() }))
        .put("history", JSONArray(database.history().all().first().map { it.toJson() }))
        .put("highlights", JSONArray(database.highlights().all().map { it.toJson() }))
        .put("novel_statuses", JSONArray(database.novelStatuses().all().first().map { it.toJson() }))
        .put("books", JSONArray(savedBooks(database.books(), database.bookShelf()).map { it.toJson() }))
    return json.toString(2)
}

/**
 * Merges a backup into the app: a chapter, bookmark, history page or novel status already here keeps
 * whichever copy is newer, a highlight is added unless the same one is here,
 * and books merge as [mergeBook] says. Throws [IllegalArgumentException] for a file this app can't read.
 */
suspend fun importBackup(database: AppDatabase, settings: Settings, text: String) {
    val json = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.has("format") }
        ?: throw IllegalArgumentException("This isn't a NovelReader backup")
    require(json.getInt("format") <= BACKUP_FORMAT) { "This backup is from a newer NovelReader. Update the app first." }

    val progressDao = database.chapterProgress()
    val progressNow = progressDao.all().associate { it.chapterUrl to it.updatedAt }
    json.optJSONArray("chapter_progress").objects().map(::progressFrom)
        .filter { isWebUrl(it.chapterUrl) && isNewer(progressNow[it.chapterUrl], it.updatedAt) }
        .forEach { progressDao.save(it) }

    val bookmarkDao = database.bookmarks()
    val bookmarksNow = bookmarkDao.all().first().associate { it.key to it.createdAt }
    json.optJSONArray("bookmarks").objects().map(::bookmarkFrom)
        .filter { isWebUrl(it.url) && isNewer(bookmarksNow[it.key], it.createdAt) }
        .forEach { bookmarkDao.save(it) }

    val historyDao = database.history()
    val historyNow = historyDao.all().first().associate { it.url to it.visitedAt }
    json.optJSONArray("history").objects().map(::historyFrom)
        .filter { isWebUrl(it.url) && isNewer(historyNow[it.url], it.visitedAt) }
        .sortedBy { it.visitedAt } // oldest first, so pruning keeps the newest
        .forEach { historyDao.record(it) }

    val highlightDao = database.highlights()
    val highlightsNow = highlightDao.all().map { it.copy(id = 0, color = 0, createdAt = 0) }.toSet()
    json.optJSONArray("highlights").objects().map(::highlightFrom)
        .filter { it.copy(color = 0, createdAt = 0) !in highlightsNow }
        .forEach { highlightDao.insert(it) }

    val statusDao = database.novelStatuses()
    val statusesNow = statusDao.all().first().associate { (it.siteDomain to it.novelTitle) to it.updatedAt }
    json.optJSONArray("novel_statuses").objects().map(::statusFrom)
        .filter { isNewer(statusesNow[it.siteDomain to it.novelTitle], it.updatedAt) }
        .forEach { statusDao.save(it) }

    json.optJSONArray("books").objects().mapNotNull(::savedBookFrom)
        .forEach { mergeBook(database.books(), database.bookShelf(), it) }

    json.optJSONObject("settings")?.let(settings::restore)
}

/** Whether a backup's row should replace the one here, last changed at [here] (null when there is none). */
internal fun isNewer(here: Long?, backup: Long): Boolean = here == null || backup > here

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

internal fun JSONObject.optStringOrNull(name: String): String? = if (isNull(name)) null else getString(name)

private fun ChapterProgress.toJson() = JSONObject()
    .put("chapter_url", chapterUrl)
    .put("site_domain", siteDomain)
    .put("novel_title", novelTitle)
    .put("chapter_title", chapterTitle)
    .put("paragraph_index", paragraphIndex)
    .put("percent", percent.toDouble())
    .put("updated_at", updatedAt)

private fun progressFrom(json: JSONObject) = ChapterProgress(
    chapterUrl = json.getString("chapter_url"),
    siteDomain = json.getString("site_domain"),
    novelTitle = json.optStringOrNull("novel_title"),
    chapterTitle = json.optStringOrNull("chapter_title"),
    paragraphIndex = json.getInt("paragraph_index"),
    percent = json.getDouble("percent").toFloat(),
    updatedAt = json.getLong("updated_at"),
)

private fun Bookmark.toJson() = JSONObject()
    .put("url_key", key)
    .put("url", url)
    .put("title", title)
    .put("created_at", createdAt)

private fun bookmarkFrom(json: JSONObject) = Bookmark(
    key = json.getString("url_key"),
    url = json.getString("url"),
    title = json.optStringOrNull("title"),
    createdAt = json.getLong("created_at"),
)

private fun HistoryEntry.toJson() = JSONObject()
    .put("url", url)
    .put("title", title)
    .put("visited_at", visitedAt)
    .put("mode", mode)

private fun historyFrom(json: JSONObject) = HistoryEntry(
    url = json.getString("url"),
    title = json.optStringOrNull("title"),
    visitedAt = json.getLong("visited_at"),
    mode = json.getString("mode"),
)

private fun Highlight.toJson() = JSONObject()
    .put("chapter_url", chapterUrl)
    .put("block", block)
    .put("start", start)
    .put("end", end)
    .put("text", text)
    .put("color", color)
    .put("created_at", createdAt)

private fun highlightFrom(json: JSONObject) = Highlight(
    chapterUrl = json.getString("chapter_url"),
    block = json.getInt("block"),
    start = json.getInt("start"),
    end = json.getInt("end"),
    text = json.getString("text"),
    color = json.getInt("color"),
    createdAt = json.getLong("created_at"),
)

private fun NovelStatus.toJson() = JSONObject()
    .put("site_domain", siteDomain)
    .put("novel_title", novelTitle)
    .put("status", status)
    .put("updated_at", updatedAt)

private fun statusFrom(json: JSONObject) = NovelStatus(
    siteDomain = json.getString("site_domain"),
    novelTitle = json.getString("novel_title"),
    status = json.getString("status"),
    updatedAt = json.getLong("updated_at"),
)
