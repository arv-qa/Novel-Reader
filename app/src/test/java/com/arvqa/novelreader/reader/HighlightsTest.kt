package com.arvqa.novelreader.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HighlightsTest {
    private val texts = listOf("Chapter one.", "Lin Feng drew his sword.", "The sword was cold.")

    @Test
    fun highlightStaysWhereItWasWhileTheTextMatches() {
        assertEquals(1 to (4 until 8), locateHighlight(1, 4, 8, "Feng", texts))
    }

    @Test
    fun highlightFollowsItsTextWhenTheChapterChanges() {
        val changed = listOf("Translator's note.") + texts
        assertEquals(2 to (4 until 8), locateHighlight(1, 4, 8, "Feng", changed))
        assertEquals(3 to (14 until 18), locateHighlight(2, 14, 18, "cold", changed))
    }

    @Test
    fun highlightWhoseTextIsGoneIsNotShown() {
        assertNull(locateHighlight(1, 4, 8, "Ming", texts))
        assertNull(locateHighlight(9, 0, 4, "Ming", texts))
    }
}
