package com.arvqa.novelreader.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A category the reader made for books. Names that differ only in case are the same. */
@Entity(tableName = "book_category", indices = [Index("name", unique = true)])
data class BookCategory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
)

/** A [Book] in a [BookCategory]. A book can be in several. */
@Entity(
    tableName = "book_category_link",
    primaryKeys = ["book_id", "category_id"],
    foreignKeys = [
        ForeignKey(entity = Book::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = BookCategory::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("category_id")],
)
data class BookCategoryLink(
    @ColumnInfo(name = "book_id") val bookId: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long,
)

/**
 * A bookmark in a book, or a highlight when it has a [color], which indexes the Reader's
 * colours. [place] is a Readium Locator as JSON. [text] is the highlighted text, or for a
 * bookmark the first line of its page.
 */
@Entity(
    tableName = "book_mark",
    foreignKeys = [ForeignKey(entity = Book::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("book_id")],
)
data class BookMark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "book_id") val bookId: Long,
    val place: String,
    val chapter: String?,
    val text: String,
    val color: Int?,
    val note: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Where the reader got to in a book on one day. [day] counts from 1970 in the phone's time zone. */
@Entity(
    tableName = "book_history",
    primaryKeys = ["book_id", "day"],
    foreignKeys = [ForeignKey(entity = Book::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE)],
)
data class BookVisit(
    @ColumnInfo(name = "book_id") val bookId: Long,
    val day: Long,
    val place: String,
    val chapter: String?,
    val percent: Float,
    @ColumnInfo(name = "read_at") val readAt: Long,
)

/** What the reader keeps about the books: categories, bookmarks, highlights and history. Deleting a book deletes its own. */
@Dao
interface BookShelfDao {
    @Query("SELECT * FROM book_category ORDER BY name")
    fun categories(): Flow<List<BookCategory>>

    @Query("SELECT * FROM book_category_link")
    fun categoryLinks(): Flow<List<BookCategoryLink>>

    /** Does nothing when there is one with that name. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addCategory(category: BookCategory)

    /** Does nothing when another has that name. */
    @Query("UPDATE OR IGNORE book_category SET name = :name WHERE id = :id")
    suspend fun renameCategory(id: Long, name: String)

    @Query("DELETE FROM book_category WHERE id = :id")
    suspend fun deleteCategory(id: Long)

    @Upsert
    suspend fun link(link: BookCategoryLink)

    @Query("DELETE FROM book_category_link WHERE book_id = :bookId AND category_id = :categoryId")
    suspend fun unlink(bookId: Long, categoryId: Long)

    @Query("SELECT * FROM book_mark WHERE book_id = :bookId ORDER BY created_at")
    fun marks(bookId: Long): Flow<List<BookMark>>

    /** The bookmarks of every book, newest first. */
    @Query("SELECT * FROM book_mark WHERE color IS NULL ORDER BY created_at DESC")
    fun bookmarks(): Flow<List<BookMark>>

    @Insert
    suspend fun addMark(mark: BookMark)

    @Update
    suspend fun updateMark(mark: BookMark)

    @Query("DELETE FROM book_mark WHERE id = :id")
    suspend fun deleteMark(id: Long)

    @Query("SELECT * FROM book_history ORDER BY read_at DESC")
    fun history(): Flow<List<BookVisit>>

    @Upsert
    suspend fun recordVisit(visit: BookVisit)

    @Query("DELETE FROM book_history WHERE book_id = :bookId AND day = :day")
    suspend fun deleteVisit(bookId: Long, day: Long)

    @Query("DELETE FROM book_history WHERE day < :day")
    suspend fun deleteVisitsBefore(day: Long)

    @Query("DELETE FROM book_history")
    suspend fun clearHistory()
}
