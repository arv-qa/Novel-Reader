package com.arvqa.novelreader.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * An EPUB in the Books section, read from its file at [uri]. [fingerprint] is the file's
 * SHA-256, which tells the same book when it is added again or has moved. [place] is where
 * the reader stopped, a Readium Locator as JSON, and [percent] how far that is, from 0 to 1.
 * [lastReadAt] is null until the book is opened. [status] is a
 * [com.arvqa.novelreader.library.ReadingStatus] name, or null until the reader sets one.
 * A book added by [link] is read from a downloaded copy, which may be cleared and downloaded
 * again unless the reader chose to [keep] it.
 */
@Entity(tableName = "book", indices = [Index("fingerprint", unique = true)])
data class Book(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val uri: String,
    val title: String,
    val author: String?,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    val place: String? = null,
    val percent: Float = 0f,
    @ColumnInfo(name = "last_read_at") val lastReadAt: Long? = null,
    val status: String? = null,
    val link: String? = null,
    val keep: Boolean = false,
)

@Dao
interface BookDao {
    @Query("SELECT * FROM book")
    fun all(): Flow<List<Book>>

    @Query("SELECT * FROM book WHERE id = :id")
    suspend fun get(id: Long): Book?

    @Query("SELECT * FROM book WHERE fingerprint = :fingerprint")
    suspend fun withFingerprint(fingerprint: String): Book?

    @Query("SELECT * FROM book WHERE uri = :uri LIMIT 1")
    suspend fun at(uri: String): Book?

    @Insert
    suspend fun insert(book: Book): Long

    @Query("UPDATE book SET uri = :uri, link = :link, keep = :keep WHERE id = :id")
    suspend fun setFile(id: Long, uri: String, link: String?, keep: Boolean)

    @Query("UPDATE book SET place = :place, percent = :percent, last_read_at = :now WHERE id = :id")
    suspend fun savePlace(id: Long, place: String, percent: Float, now: Long)

    @Query("UPDATE book SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: String)

    @Query("DELETE FROM book WHERE id = :id")
    suspend fun delete(id: Long)
}
