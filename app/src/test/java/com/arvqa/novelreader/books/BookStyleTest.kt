package com.arvqa.novelreader.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookStyleTest {
    @Test
    fun theBooksOwnStylingLeavesItsSpacingAndAlignmentAlone() {
        val style = BookStyle(lineSpacing = 1.8f, align = BookAlign.Justified, textSize = 2f)
        assertNull(style.preferences().lineHeight)
        assertNull(style.preferences().textAlign)
        assertEquals(2.0, style.preferences().fontSize!!, 0.001)
        assertEquals(1.8, style.copy(ownStyle = false).preferences().lineHeight!!, 0.001)
    }

    @Test
    fun marksTheChapterBeingRead() {
        // A cover, two chapters with the second in three parts, and a file with no entry of its own after it.
        val files = listOf(0, 1, 2, 2, 2, 5)
        assertEquals(1, currentEntry(files, 1))
        assertEquals(2, currentEntry(files, 2))
        assertEquals(2, currentEntry(files, 4))
        assertEquals(5, currentEntry(files, 9))
        assertEquals(-1, currentEntry(listOf(3, -1), 1))
        assertEquals(-1, currentEntry(emptyList(), 0))
    }
}
