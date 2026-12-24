package com.arvqa.novelreader.books

import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategoryLink
import com.arvqa.novelreader.library.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrganiseTest {
    @Test
    fun choosesBooksByStatusAndCategory() {
        val a = Book(1, "a", "a", "A", null, addedAt = 1)
        val b = Book(2, "b", "b", "B", null, addedAt = 1, status = "Completed")
        val c = Book(3, "c", "c", "C", null, addedAt = 1, status = "Completed")
        val books = listOf(a, b, c)
        val links = listOf(BookCategoryLink(1, 7), BookCategoryLink(3, 7), BookCategoryLink(3, 8))
        assertEquals(books, chosen(books, links, null, null))
        assertEquals(listOf(a), chosen(books, links, ReadingStatus.Reading, null))
        assertEquals(listOf(a, c), chosen(books, links, null, 7))
        assertEquals(listOf(c), chosen(books, links, ReadingStatus.Completed, 7))
        assertTrue(chosen(books, links, null, 9).isEmpty())
    }

    @Test
    fun findsTheBookmarkOnThePage() {
        // Ten pages, so page three starts at 0.2.
        assertTrue(isOnPage(0.2, 0.2, 10))
        assertTrue(isOnPage(0.21, 0.2, 10))
        assertFalse(isOnPage(0.3, 0.2, 10))
        assertFalse(isOnPage(0.1, 0.2, 10))
        assertTrue(isOnPage(0.0, 0.0, 0))
    }
}
