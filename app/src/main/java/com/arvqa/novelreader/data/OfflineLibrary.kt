package com.arvqa.novelreader.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update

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

/** These read and write the database on the calling thread, so call them off the main thread. */
@Dao
interface OfflineDao {
    @Query("SELECT * FROM offline_chapter")
    fun chapters(): List<OfflineChapter>

    @Query("SELECT * FROM offline_chapter WHERE url = :url")
    fun chapter(url: String): OfflineChapter?

    @Update
    fun updateChapter(chapter: OfflineChapter)
}
