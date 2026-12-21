package com.arvqa.novelreader.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class FeedbackTest {
    private fun body(url: String) = URLDecoder.decode(url.substringAfter("&body="), "UTF-8")

    @Test
    fun opensTheRepositoryNewIssueForm() {
        val url = feedbackUrl("1.0.1", "14", "samsung SM-M526B", "https://a.blogspot.com/p?x=1&y=2")
        assertTrue(url.startsWith("https://github.com/arv-qa/Novel-Reader/issues/new?title=Feedback"))
    }

    @Test
    fun bodyCarriesVersionDeviceAndPage() {
        val body = body(feedbackUrl("1.0.1", "14", "samsung SM-M526B", "https://a.blogspot.com/p?x=1&y=2"))
        assertTrue(body.contains("App 1.0.1 · Android 14 · samsung SM-M526B"))
        assertTrue(body.contains("Page: https://a.blogspot.com/p?x=1&y=2"))
    }

    @Test
    fun noPageSaysNone() {
        assertEquals(true, body(feedbackUrl("1.0.1", "10", "Xiaomi Redmi Note 7 Pro", "")).endsWith("Page: none"))
    }
}
