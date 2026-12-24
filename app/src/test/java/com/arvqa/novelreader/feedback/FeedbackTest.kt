package com.arvqa.novelreader.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class FeedbackTest {
    private fun body(url: String) = URLDecoder.decode(url.substringAfter("&body="), "UTF-8")

    @Test
    fun opensTheRepositoryNewIssueForm() {
        val url = feedbackUrl("1.0.1", "14", "samsung SM-M526B", "https://a.blogspot.com/p?x=1&y=2", emptyList())
        assertTrue(url.startsWith("https://github.com/arv-qa/Novel-Reader/issues/new?title=Feedback"))
    }

    @Test
    fun bodyCarriesVersionDeviceAndPage() {
        val body = body(feedbackUrl("1.0.1", "14", "samsung SM-M526B", "https://a.blogspot.com/p?x=1&y=2", emptyList()))
        assertTrue(body.contains("App 1.0.1 · Android 14 · samsung SM-M526B"))
        // Without its query, which can hold a sign-in.
        assertTrue(body.endsWith("Page: https://a.blogspot.com/p"))
    }

    @Test
    fun noPageSaysNone() {
        assertEquals(true, body(feedbackUrl("1.0.1", "10", "Xiaomi Redmi Note 7 Pro", "", emptyList())).endsWith("Page: none"))
    }

    @Test
    fun attachesTheSessionLogFoldedAway() {
        val body = body(feedbackUrl("3.5.0", "14", "samsung SM-M526B", "", listOf("09:15:01 App started", "09:15:09 Mode: Reader")))
        assertTrue(body.contains("<details><summary>Session log</summary>"))
        assertTrue(body.contains("09:15:01 App started\n09:15:09 Mode: Reader"))
    }

    @Test
    fun longLogKeepsItsNewestLinesWithinGitHubsLimit() {
        val log = (1..1000).map { "09:00:00 Page loaded in Clean, line $it" }
        val url = feedbackUrl("3.5.0", "14", "samsung SM-M526B", "", log)
        assertTrue(url.length <= MAX_URL_LENGTH)
        val body = body(url)
        assertTrue(body.contains("line 1000\n```"))
        assertFalse(body.contains("line 1\n"))
    }

    @Test
    fun extractionReportHasItsOwnTitleAndTheOutline() {
        val url = feedbackUrl("4.0.0", "14", "samsung SM-M526B", "https://a.com/c/1", emptyList(), title = "Reader: a.com", details = "Rule: Densest element")
        assertTrue(url.contains("?title=Reader%3A+a.com&"))
        assertTrue(body(url).endsWith("Page: https://a.com/c/1\n\n```\nRule: Densest element\n```"))
    }
}
