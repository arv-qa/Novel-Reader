package com.arvqa.novelreader.data

import org.junit.Assert.assertEquals
import org.junit.Test

class UrlKeyTest {

    @Test
    fun sameChapterReachedDifferentWaysHasOneKey() {
        val key = "https://lantern.blogspot.com/2026/11/chapter-12.html"
        listOf(
            key,
            "http://lantern.blogspot.com/2026/11/chapter-12.html",
            "https://Lantern.Blogspot.com:443/2026/11/chapter-12.html",
            "https://lantern.blogspot.com/2026/11/chapter-12.html?m=1",
            "https://lantern.blogspot.com/2026/11/chapter-12.html?utm_source=x&fbclid=y#comments",
        ).forEach { assertEquals(it, key, normalizeUrl(it)) }
    }

    @Test
    fun otherQueryParametersAreKeptAndSorted() {
        assertEquals("https://novels.example/read?c=12&id=7", normalizeUrl("https://novels.example/read?id=7&c=12&ref=home"))
        assertEquals("https://novels.example:8080/", normalizeUrl("https://novels.example:8080"))
    }

    @Test
    fun onlyWebAddressesAreWebUrls() {
        listOf("https://a.com/1", "http://a.com", "HTTPS://A.com").forEach { assertEquals(it, true, isWebUrl(it)) }
        listOf("javascript:alert(1)", " https://a.com", "file:///sdcard/a", "content://a/b", "data:text/html,a", "https:a", "")
            .forEach { assertEquals(it, false, isWebUrl(it)) }
    }

    @Test
    fun unparsableUrlIsKeptAsIs() {
        assertEquals("not a url", normalizeUrl("not a url"))
    }
}
