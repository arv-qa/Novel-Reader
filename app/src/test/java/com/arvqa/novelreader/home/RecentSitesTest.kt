package com.arvqa.novelreader.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecentSitesTest {

    @Test
    fun siteIsTheHostWithoutWww() {
        assertEquals("lantern.blogspot.com", siteKey("https://lantern.blogspot.com/2026/11/chapter-12.html"))
        assertEquals("novels.example", siteKey("http://WWW.Novels.example/read?id=7"))
        assertNull(siteKey("about:blank"))
        assertNull(siteKey("not a url"))
    }

    @Test
    fun visitMovesTheSiteFirstWithItsLatestPage() {
        val urls = listOf("https://a.example/1", "https://b.example/1", "https://c.example/1")
        assertEquals(
            listOf("https://www.b.example/2", "https://a.example/1", "https://c.example/1"),
            withVisit(urls, "https://www.b.example/2"),
        )
    }

    @Test
    fun onlyTheMostRecentSitesAreKept() {
        val urls = (1..MAX_RECENT_SITES).map { "https://site$it.example/" }
        val next = withVisit(urls, "https://new.example/")
        assertEquals(MAX_RECENT_SITES, next.size)
        assertEquals("https://new.example/", next.first())
        assertEquals("https://site${MAX_RECENT_SITES - 1}.example/", next.last())
    }

    @Test
    fun nonWebPagesAreNotRecorded() {
        val urls = listOf("https://a.example/1")
        assertEquals(urls, withVisit(urls, "about:blank"))
    }
}
