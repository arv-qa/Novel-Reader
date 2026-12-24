package com.arvqa.novelreader.backup

import com.arvqa.novelreader.books.FakeBookDao
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategory
import com.arvqa.novelreader.data.BookCategoryLink
import com.arvqa.novelreader.data.BookMark
import com.arvqa.novelreader.data.BookShelfDao
import com.arvqa.novelreader.data.BookVisit
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookBackupTest {
    private val books = FakeBookDao()
    private val shelf = FakeShelfDao()
    private val print = "a".repeat(64)
    private val saved = SavedBook(
        Book(id = 9, fingerprint = print, uri = "content://old", title = "Title", author = null, addedAt = 1, place = "far", percent = 0.9f, lastReadAt = 50, status = "Completed"),
        categories = listOf("Fantasy"),
        marks = listOf(BookMark(id = 4, bookId = 9, place = "p", chapter = null, text = "t", color = 1, createdAt = 3)),
        visits = listOf(BookVisit(bookId = 9, day = 7, place = "far", chapter = null, percent = 0.9f, readAt = 50)),
    )

    private fun merge() = runBlocking { mergeBook(books, shelf, saved) }

    @Test
    fun restoresABookOnceHoweverOftenItIsMerged() {
        merge()
        merge()
        assertEquals(saved.book.copy(id = 1), books.books.single())
        assertEquals(listOf(BookCategoryLink(1, 1)), shelf.links)
        assertEquals(1L, shelf.marks.single().bookId)
        assertEquals(1L, shelf.visits.single().bookId)
        val again = runBlocking { savedBooks(books, shelf) }.single()
        assertEquals(listOf("Fantasy"), again.categories)
        assertEquals(1, again.marks.size)
        assertEquals(1, again.visits.size)
    }

    @Test
    fun aBookHereKeepsItsFileAndTheNewestPlace() = runBlocking {
        books.insert(Book(fingerprint = print, uri = "content://new", title = "Mine", author = null, addedAt = 2, place = "near", percent = 0.1f, lastReadAt = 60, status = "Reading"))
        shelf.addCategory(BookCategory(name = "FANTASY"))
        merge()
        val book = books.books.single()
        assertEquals("content://new", book.uri)
        assertEquals("near", book.place)
        assertEquals("Reading", book.status)
        assertEquals(1, shelf.names.size)

        books.savePlace(1, "near", 0.1f, 40)
        merge()
        assertEquals("far", books.books.single().place)
    }

    @Test
    fun aBackupCannotNameFilesInTheApp() {
        assertEquals("content://a/b", restoredUri("content://a/b"))
        assertEquals("", restoredUri("file:///data/a.epub"))
        assertTrue(isFingerprint(print))
        assertFalse(isFingerprint("../../$print"))
    }
}

private class FakeShelfDao : BookShelfDao {
    val names = mutableListOf<BookCategory>()
    val links = mutableListOf<BookCategoryLink>()
    val marks = mutableListOf<BookMark>()
    val visits = mutableListOf<BookVisit>()

    override fun categories() = flowOf(names.toList())
    override fun categoryLinks() = flowOf(links.toList())
    override suspend fun addCategory(category: BookCategory) {
        if (names.none { it.name.equals(category.name, ignoreCase = true) }) names += category.copy(id = names.size + 1L)
    }
    override suspend fun link(link: BookCategoryLink) {
        if (link !in links) links += link
    }
    override fun marks(bookId: Long) = flowOf(marks.filter { it.bookId == bookId })
    override suspend fun addMark(mark: BookMark) {
        marks += mark
    }
    override fun history() = flowOf(visits.toList())
    override suspend fun recordVisit(visit: BookVisit) {
        visits.removeAll { it.bookId == visit.bookId && it.day == visit.day }
        visits += visit
    }

    override suspend fun renameCategory(id: Long, name: String) = error("Not used")
    override suspend fun deleteCategory(id: Long) = error("Not used")
    override suspend fun unlink(bookId: Long, categoryId: Long) = error("Not used")
    override fun bookmarks() = error("Not used")
    override suspend fun updateMark(mark: BookMark) = error("Not used")
    override suspend fun deleteMark(id: Long) = error("Not used")
    override suspend fun deleteVisit(bookId: Long, day: Long) = error("Not used")
    override suspend fun deleteVisitsBefore(day: Long) = error("Not used")
    override suspend fun clearHistory() = error("Not used")
}
