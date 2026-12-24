package com.arvqa.novelreader.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate

class SessionLogTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun removesAddressesWithOrWithoutScheme() {
        assertEquals("Opened [url] then [url]", scrub("Opened https://wtr-lab.com/en/novel/1?token=x then www.royalroad.com/fiction/2"))
        assertEquals("Failed: [url]", scrub("Failed: content://com.android.providers/document/5"))
    }

    @Test
    fun keepsKotlinNamesAndPlainMessages() {
        assertEquals("Reader: LowConfidence, 12 blocks, next true", scrub("Reader: LowConfidence, 12 blocks, next true"))
        assertEquals("Page error: No connection (net::ERR_INTERNET_DISCONNECTED)", scrub("Page error: No connection (net::ERR_INTERNET_DISCONNECTED)"))
    }

    @Test
    fun removesEmailsSecretsTokensAndNumbers() {
        assertEquals("Signed in as [email]", scrub("Signed in as reader.one+x@example.co.uk"))
        assertEquals("password=[redacted] token=[redacted]", scrub("password=hunter2 token: abc"))
        assertEquals("Authorization: Bearer [redacted]", scrub("Authorization: Bearer abc.def"))
        assertEquals("key [redacted]", scrub("key ghp_A1b2C3d4E5f6G7h8I9j0K1l2M3n4"))
        assertEquals("Call [number]", scrub("Call +91 98765 43210"))
    }

    @Test
    fun keepsOnlyTheNewestLinesScrubbed() {
        repeat(310) { SessionLog.log("line $it https://site.example/page") }
        val lines = SessionLog.lines()
        assertEquals(300, lines.size)
        assertTrue(lines.last().endsWith("line 309 [url]"))
    }

    @Test
    fun keepsOnlyTodaysFileWithScrubbedMessagesAndWholeTraces() {
        val yesterday = File(temp.root, "novelreader-${LocalDate.now().minusDays(1)}.log").apply { writeText("old") }
        val other = File(temp.root, "notes.txt").apply { writeText("mine") }
        SessionLog.keepIn { temp.root }
        SessionLog.log("Failed", IllegalStateException("no page at https://site.example/a", RuntimeException("token=abc")))
        SessionLog.flush()

        assertFalse(yesterday.exists())
        assertTrue(other.exists())
        val text = File(temp.root, "novelreader-${LocalDate.now()}.log").readText()
        assertTrue(text, "java.lang.IllegalStateException: no page at [url]" in text)
        assertTrue(text, "Caused by: java.lang.RuntimeException: token=[redacted]" in text)
        assertTrue(text, "at com.arvqa.novelreader.feedback.SessionLogTest." in text)
        assertFalse(text, "site.example" in text)
        assertFalse("The trace stays out of public feedback", SessionLog.lines().last().contains("\n"))
    }
}
