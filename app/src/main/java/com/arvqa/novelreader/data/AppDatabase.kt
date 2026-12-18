package com.arvqa.novelreader.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Database(entities = [ChapterProgress::class, Bookmark::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chapterProgress(): ChapterProgressDao
    abstract fun bookmarks(): BookmarkDao
}

/**
 * Where the reader stopped in a chapter. [chapterUrl] is normalized with [normalizeUrl].
 * A novel is the chapters that share [siteDomain] and [novelTitle].
 */
@Entity(tableName = "chapter_progress")
data class ChapterProgress(
    @PrimaryKey @ColumnInfo(name = "chapter_url") val chapterUrl: String,
    @ColumnInfo(name = "site_domain") val siteDomain: String,
    @ColumnInfo(name = "novel_title") val novelTitle: String?,
    @ColumnInfo(name = "chapter_title") val chapterTitle: String?,
    @ColumnInfo(name = "paragraph_index") val paragraphIndex: Int,
    val percent: Float,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Dao
interface ChapterProgressDao {
    @Query("SELECT * FROM chapter_progress WHERE chapter_url = :chapterUrl")
    suspend fun get(chapterUrl: String): ChapterProgress?

    @Upsert
    suspend fun save(progress: ChapterProgress)

    /** The latest chapter read in each novel, most recent first. */
    @Query(
        """SELECT * FROM chapter_progress WHERE updated_at IN
           (SELECT MAX(updated_at) FROM chapter_progress GROUP BY site_domain, novel_title)
           ORDER BY updated_at DESC""",
    )
    fun novels(): Flow<List<ChapterProgress>>

    @Query("DELETE FROM chapter_progress WHERE site_domain = :siteDomain AND novel_title IS :novelTitle")
    suspend fun deleteNovel(siteDomain: String, novelTitle: String?)
}

/** A page the user saved. [key] is the page's URL normalized with [normalizeUrl]. */
@Entity(tableName = "bookmark")
data class Bookmark(
    @PrimaryKey @ColumnInfo(name = "url_key") val key: String,
    val url: String,
    val title: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmark ORDER BY created_at DESC")
    fun all(): Flow<List<Bookmark>>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmark WHERE url_key = :key)")
    fun isSaved(key: String): Flow<Boolean>

    @Upsert
    suspend fun save(bookmark: Bookmark)

    @Query("DELETE FROM bookmark WHERE url_key = :key")
    suspend fun delete(key: String)
}
