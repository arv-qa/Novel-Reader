package com.arvqa.novelreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceTest {
    private val blocks = listOf(
        "Chapter 12",
        "Lin Feng drew his sword and stepped into the hall without a word.",
        "The elders looked at one another, and nobody moved for a long while.",
    )

    @Test
    fun findsTheParagraphThatStartsWithThePageText() {
        assertEquals(2, blockAt(blocks, "The elders looked at one another, and nobody moved for a long while."))
    }

    @Test
    fun findsAPieceCutFromTheMiddleOfAParagraph() {
        // A link or italics splits a page paragraph into pieces.
        assertEquals(1, blockAt(blocks, "stepped into the hall without a word."))
    }

    @Test
    fun ignoresDifferencesInSpacing() {
        assertEquals(1, blockAt(blocks, "Lin Feng  drew his\u00a0sword and\nstepped into"))
    }

    @Test
    fun shortOrUnknownTextFindsNothing() {
        assertNull(blockAt(blocks, "Chapter 12"))
        assertNull(blockAt(blocks, ""))
        assertNull(blockAt(blocks, "Comments are closed for this post, sorry about that."))
    }
}
