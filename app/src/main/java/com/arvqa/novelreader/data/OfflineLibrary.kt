package com.arvqa.novelreader.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** What the reader last asked of a novel's download. A crash or restart never changes it. */
enum class DownloadIntent { None, Running, Paused, Cancelled }

/** Where a chapter's download stands. Only [Verified] chapters can be read offline. */
enum class ChapterState { Pending, Downloading, Validating, Verified, Failed, Skipped }

/** What the chapter list said about a link, whatever came of loading it. Excluded links are on another site. */
enum class Discovery { Discovered, Excluded }

/** Whether the feasibility check tried a chapter. Passing it is not a download. */
enum class SampleResult { NotTested, Passed, Failed }

/**
 * A novel in the offline library: the chapter list found at [indexUrl], normalized with
 * [normalizeUrl]. [report] is its last feasibility report as JSON, made at [checkedAt].
 * [pauseReason] says why a download stopped by itself, such as a sign-in page.
 */
@Entity(tableName = "offline_novel", indices = [Index("index_url", unique = true)])
data class OfflineNovel(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String?,
    @ColumnInfo(name = "site_domain") val siteDomain: String,
    @ColumnInfo(name = "index_url") val indexUrl: String,
    val intent: DownloadIntent = DownloadIntent.None,
    @ColumnInfo(name = "pause_reason") val pauseReason: String? = null,
    val report: String? = null,
    @ColumnInfo(name = "checked_at") val checkedAt: Long? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/**
 * One chapter of an [OfflineNovel], in the list's order. [url] is normalized with
 * [normalizeUrl] and names the chapter everywhere: its saved file, reading progress,
 * bookmarks and highlights. [discovery], [sample] and [state] are separate facts.
 * [sha256], [bytes] and [verifiedAt] describe the saved file and are set only with
 * [ChapterState.Verified]. [error] names why it failed (a ChapterError), [attempts] how often it was tried,
 * and [parts] the addresses of a chapter split over pages, one per line.
 */
@Entity(
    tableName = "offline_chapter",
    foreignKeys = [
        ForeignKey(entity = OfflineNovel::class, parentColumns = ["id"], childColumns = ["novel_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("novel_id"), Index("url", unique = true)],
)
data class OfflineChapter(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "novel_id") val novelId: Long,
    val url: String,
    @ColumnInfo(name = "list_order") val listOrder: Int,
    val title: String?,
    val discovery: Discovery = Discovery.Discovered,
    val sample: SampleResult = SampleResult.NotTested,
    val state: ChapterState = ChapterState.Skipped,
    val sha256: String? = null,
    val bytes: Long? = null,
    @ColumnInfo(name = "verified_at") val verifiedAt: Long? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val parts: String? = null,
)

/** A novel with how many chapters its list has ([total]) and how many of them are saved, failed and still to download. */
data class NovelCounts(@Embedded val novel: OfflineNovel, val total: Int, val verified: Int, val failed: Int, val waiting: Int)

/** Apart from the flows, these read and write the database on the calling thread, so call them off the main thread. */
@Dao
interface OfflineDao {
    @Query("SELECT * FROM offline_chapter")
    fun chapters(): List<OfflineChapter>

    @Query("SELECT * FROM offline_chapter WHERE url = :url")
    fun chapter(url: String): OfflineChapter?

    @Update
    fun updateChapter(chapter: OfflineChapter)

    @Query("SELECT url FROM offline_chapter WHERE novel_id = :novelId")
    fun chapterUrls(novelId: Long): List<String>

    /** The next chapter of the novel to download, in the list's order. */
    @Query("SELECT * FROM offline_chapter WHERE novel_id = :novelId AND state = 'Pending' ORDER BY list_order LIMIT 1")
    fun nextPending(novelId: Long): OfflineChapter?

    @Query("SELECT * FROM offline_novel WHERE id = :id")
    fun novel(id: Long): OfflineNovel?

    /** Changes only what the reader asked of the novel, so it can't undo another change to the row. */
    @Query("UPDATE offline_novel SET intent = :intent, pause_reason = :pauseReason, updated_at = :now WHERE id = :id")
    fun setIntent(id: Long, intent: DownloadIntent, pauseReason: String?, now: Long)

    /** Every novel in the offline library, newest first, for the screens. */
    @Query(
        "SELECT n.*, COUNT(c.id) AS total, " +
            "COALESCE(SUM(c.state = 'Verified'), 0) AS verified, " +
            "COALESCE(SUM(c.state = 'Failed'), 0) AS failed, " +
            "COALESCE(SUM(c.state IN ('Pending', 'Downloading', 'Validating')), 0) AS waiting " +
            "FROM offline_novel n LEFT JOIN offline_chapter c ON c.novel_id = n.id AND c.discovery = 'Discovered' " +
            "GROUP BY n.id ORDER BY n.id DESC",
    )
    fun novels(): Flow<List<NovelCounts>>

    /** The novel's chapters on its own site, in the list's order, for the screens. */
    @Query("SELECT * FROM offline_chapter WHERE novel_id = :novelId AND discovery = 'Discovered' ORDER BY list_order")
    fun listed(novelId: Long): Flow<List<OfflineChapter>>

    @Query("SELECT * FROM offline_novel WHERE index_url = :indexUrl")
    fun novelAt(indexUrl: String): OfflineNovel?

    @Insert
    fun insertNovel(novel: OfflineNovel): Long

    @Query("UPDATE offline_novel SET report = :report, checked_at = :now WHERE id = :id")
    fun setReport(id: Long, report: String, now: Long)

    @Query("DELETE FROM offline_novel WHERE id = :id")
    fun deleteNovel(id: Long)

    /** The novel that has waited longest among those the reader asked to download. */
    @Query("SELECT * FROM offline_novel WHERE intent = 'Running' ORDER BY updated_at LIMIT 1")
    fun runningNovel(): OfflineNovel?

    /** Stops every running download, as the notification's Pause does, or the system for [pauseReason]. */
    @Query("UPDATE offline_novel SET intent = 'Paused', pause_reason = :pauseReason, updated_at = :now WHERE intent = 'Running'")
    fun pauseRunning(pauseReason: String?, now: Long)

    @Query("SELECT * FROM offline_chapter WHERE novel_id = :novelId")
    fun chaptersOf(novelId: Long): List<OfflineChapter>

    /** A chapter another novel already lists stays with that novel. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertChapters(chapters: List<OfflineChapter>)

    @Update
    fun updateChapters(chapters: List<OfflineChapter>)

    /** Queues the novel's chapters from [from] to [to] in the list's order that aren't saved yet. */
    @Query(
        "UPDATE offline_chapter SET state = 'Pending', attempts = 0, error = NULL WHERE novel_id = :novelId " +
            "AND discovery = 'Discovered' AND state IN ('Skipped', 'Failed') AND list_order BETWEEN :from AND :to",
    )
    fun choose(novelId: Long, from: Int, to: Int)

    /** Takes the chapters still waiting out of the queue. Saved chapters stay. */
    @Query("UPDATE offline_chapter SET state = 'Skipped' WHERE novel_id = :novelId AND state = 'Pending'")
    fun unchoose(novelId: Long)

    @Query("UPDATE offline_chapter SET state = 'Pending', attempts = 0, error = NULL WHERE novel_id = :novelId AND state = 'Failed'")
    fun retryFailed(novelId: Long)

    /** The address of the chapter before [listOrder] in the novel's list. */
    @Query(
        "SELECT url FROM offline_chapter WHERE novel_id = :novelId AND discovery = 'Discovered' AND list_order < :listOrder " +
            "ORDER BY list_order DESC LIMIT 1",
    )
    fun previous(novelId: Long, listOrder: Int): String?

    /** The address of the chapter after [listOrder] in the novel's list. */
    @Query(
        "SELECT url FROM offline_chapter WHERE novel_id = :novelId AND discovery = 'Discovered' AND list_order > :listOrder " +
            "ORDER BY list_order LIMIT 1",
    )
    fun next(novelId: Long, listOrder: Int): String?
}
