package com.arvqa.novelreader.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderFindTest {
    @Test
    fun findsEveryMatchInReadingOrderIgnoringCase() {
        val texts = listOf("Lin Feng drew his sword.", "No one here.", "lin feng smiled; LIN FENG left.")
        assertEquals(
            listOf(FindMatch(0, 0), FindMatch(2, 0), FindMatch(2, 17)),
            findMatches(texts, "Lin Feng"),
        )
    }

    @Test
    fun matchesDoNotOverlap() {
        assertEquals(listOf(FindMatch(0, 0), FindMatch(0, 2)), findMatches(listOf("aaaa"), "aa"))
    }

    @Test
    fun anEmptyQueryFindsNothing() {
        assertEquals(emptyList<FindMatch>(), findMatches(listOf("text"), ""))
    }
}
