package com.arvqa.novelreader.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {

    @Test
    fun blankSearchMatchesEverything() {
        assertTrue(matches(searchWords(""), null))
        assertTrue(matches(searchWords("   "), "The Lantern Keeper"))
    }

    @Test
    fun everyWordMustAppearInTheTitleOrAddressIgnoringCase() {
        val title = "The Lantern Keeper"
        val url = "https://lantern.blogspot.com/2026/11/chapter-12.html"
        assertTrue(matches(searchWords("lantern"), title, url))
        assertTrue(matches(searchWords("KEEPER chapter-12"), title, url))
        assertFalse(matches(searchWords("keeper chapter-13"), title, url))
        assertFalse(matches(searchWords("lantern"), null, null))
    }
}
