package com.arvqa.novelreader.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert

@Database(entities = [ChapterProgress::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chapterProgress(): ChapterProgressDao
}

/** Where the reader stopped in a chapter. [chapterUrl] is normalized with [normalizeUrl]. */
@Entity(tableName = "chapter_progress")
data class ChapterProgress(
    @PrimaryKey @ColumnInfo(name = "chapter_url") val chapterUrl: String,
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
}
