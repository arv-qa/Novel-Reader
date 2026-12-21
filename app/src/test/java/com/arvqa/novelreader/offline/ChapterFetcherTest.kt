package com.arvqa.novelreader.offline

import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterHtml
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterFetcherTest {
    private val site = FakeSite()
    private val listed = (1..10).map(::chapterUrl).toSet()

    private fun fetch(n: Int, title: String? = "Chapter $n") = site.fetcher.fetch(chapterUrl(n), title) { it in listed }

    private fun error(fetched: Fetched) = (fetched as Fetched.Failed).error

    @Test
    fun aGoodChapterIsFetched() {
        site.chapter(chapterUrl(3), "Chapter 3: The Quiet Gate")
        val ok = fetch(3) as Fetched.Ok
        assertEquals(chapterUrl(3), ok.chapter.url)
        assertEquals("Chapter 3: The Quiet Gate", ok.chapter.chapterTitle)
        assertEquals(6, ok.chapter.blocks.size)
        assertTrue(ok.parts.isEmpty())
    }

    @Test
    fun httpErrorsAreToldApart() {
        assertEquals(ChapterError.NotFound, error(fetch(1)))
        site.put(chapterUrl(2), chapterHtml("Forbidden"), status = 403)
        assertEquals(ChapterError.Forbidden, error(fetch(2)))
        site.put(chapterUrl(3), chapterHtml("Busy"), status = 503)
        assertEquals(ChapterError.Server, error(fetch(3)))
        site.pages[chapterUrl(4)] = Page(chapterUrl(4), "Slow down", status = 429, retryAfter = 30)
        val limited = fetch(4) as Fetched.Failed
        assertEquals(ChapterError.RateLimited, limited.error)
        assertEquals(30, limited.retryAfter)
        site.put(chapterUrl(5), "", status = 0)
        assertEquals(ChapterError.Network, error(fetch(5)))
    }

    @Test // A 200 answer alone is not success.
    fun aSignInPageAnsweredWith200IsNotAChapter() {
        site.put(chapterUrl(1), "<html><body><h1>Sign in to read</h1><form><input type='text'><input type='password'></form></body></html>")
        assertEquals(ChapterError.SignIn, error(fetch(1)))
    }

    @Test
    fun aChapterPageWithASignInBoxInItsHeaderIsStillAChapter() {
        site.chapter(chapterUrl(1), "Chapter 1", extra = "<form><input type='password'></form>")
        assertTrue(fetch(1) is Fetched.Ok)
    }

    @Test
    fun aCaptchaPageIsNotAChapter() {
        site.put(chapterUrl(1), "<html><title>Just a moment...</title><body>Checking your browser</body></html>")
        assertEquals(ChapterError.Captcha, error(fetch(1)))
    }

    @Test
    fun shortOrEmptyPagesAreNotChapters() {
        site.put(chapterUrl(1), "<html><body><h1>Chapter 1</h1><p>This chapter is locked.</p></body></html>")
        assertEquals(ChapterError.Short, error(fetch(1)))
        site.put(chapterUrl(2), "<html><body></body></html>")
        assertEquals(ChapterError.NoText, error(fetch(2)))
    }

    @Test
    fun aRedirectToAnotherSiteOrAnotherChapterIsNotThisChapter() {
        site.pages[chapterUrl(1)] = Page("https://ads.example/landing", chapterHtml("Chapter 1"))
        assertEquals(ChapterError.OffSite, error(fetch(1)))
        site.pages[chapterUrl(2)] = Page(chapterUrl(10), chapterHtml("Chapter 10"))
        assertEquals(ChapterError.WrongChapter, error(fetch(2)))
        site.pages[chapterUrl(3)] = Page("$SITE/", chapterHtml("Welcome"))
        assertEquals(ChapterError.WrongChapter, error(fetch(3)))
        // The right address showing another chapter's number.
        site.chapter(chapterUrl(4), "Chapter 10")
        assertEquals(ChapterError.WrongChapter, error(fetch(4)))
    }

    @Test
    fun titlesAreComparedOnlyWhenBothHaveNumbers() {
        assertTrue(sameChapter("Chapter 12", "Chapter 12: The Quiet Gate"))
        assertTrue(sameChapter("Vol 2 Chapter 5", "Chapter 5"))
        assertTrue(sameChapter("Chapter 012", "12. The Quiet Gate"))
        assertTrue(sameChapter("Prologue", "Chapter 1"))
        assertTrue(sameChapter("Chapter 12", "The Quiet Gate"))
        assertTrue(sameChapter("Chapter 12", null))
        assertFalse(sameChapter("Chapter 12", "Chapter 340"))
    }

    @Test
    fun aChapterSplitOverPagesIsJoinedInOrder() {
        site.chapter(chapterUrl(1), "Chapter 1", extra = "<a href='/lantern/chapter-1/2'>Next page</a>")
        site.put("${chapterUrl(1)}/2", chapterHtml("Chapter 1", "<a href='/lantern/chapter-1/3'>Next</a>", text = "Second part."))
        site.put("${chapterUrl(1)}/3", chapterHtml("Chapter 1", "<a href='/lantern/chapter-2'>Next</a>", text = "Third part."))
        val ok = fetch(1) as Fetched.Ok
        assertEquals(listOf("${chapterUrl(1)}/2", "${chapterUrl(1)}/3"), ok.parts)
        val texts = ok.chapter.blocks.filterIsInstance<ReaderBlock.Paragraph>().map { it.text }
        assertEquals(18, texts.size)
        assertTrue("Eli" in texts[0] && "Second part" in texts[6] && "Third part" in texts[12])
        assertEquals(chapterUrl(2), ok.chapter.nextUrl)
    }

    @Test
    fun aMissingLaterPageFailsTheWholeChapter() {
        site.chapter(chapterUrl(1), "Chapter 1", extra = "<a href='/lantern/chapter-1/2'>Next page</a>")
        assertEquals(ChapterError.NotFound, error(fetch(1)))
    }

    @Test
    fun onlyTheSameAddressWithAPageNumberIsAContinuation() {
        val isChapter = { url: String -> url in listed }
        assertTrue(isContinuation("$SITE/n/c-5", "$SITE/n/c-5/2", isChapter))
        assertTrue(isContinuation("$SITE/n/c-5.html", "$SITE/n/c-5_2.html", isChapter))
        assertTrue(isContinuation("$SITE/n/c-5", "$SITE/n/c-5?page=2", isChapter))
        assertFalse(isContinuation("$SITE/n/c-1", "$SITE/n/c-12", isChapter))
        assertFalse(isContinuation("$SITE/n/c-5", "$SITE/n/c-6", isChapter))
        assertFalse(isContinuation(chapterUrl(1), chapterUrl(2), isChapter))
        assertFalse(isContinuation("$SITE/n/c-5", "https://other.example/n/c-5/2", isChapter))
    }

    @Test
    fun aChapterThatLinksToItselfForeverStopsAtTenPages() {
        site.chapter(chapterUrl(1), "Chapter 1", extra = "<a href='/lantern/chapter-1/2'>Next page</a>")
        for (page in 2..40) {
            site.put("${chapterUrl(1)}/$page", chapterHtml("Chapter 1", "<a href='/lantern/chapter-1/${page + 1}'>Next</a>", text = "Part $page."))
        }
        assertEquals(10, (fetch(1) as Fetched.Ok).parts.size)
    }
}
