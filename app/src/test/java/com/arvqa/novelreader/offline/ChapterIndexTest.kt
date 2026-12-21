package com.arvqa.novelreader.offline

import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import com.arvqa.novelreader.offline.FakeSite.Companion.indexHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterIndexTest {
    private val site = FakeSite()
    private val index = "$SITE/lantern"

    @Test
    fun aSinglePageListGivesItsChaptersInOrder() {
        site.put(index, indexHtml(1..40))
        val found = discover(index, site.load)
        assertEquals((1..40).map(::chapterUrl), found.chapters.map { it.url })
        assertEquals("Chapter 7", found.chapters[6].title)
        assertEquals(1, found.pages)
        assertNull(found.stop)
        assertNull(found.problem)
    }

    @Test
    fun linksAroundTheListAreLeftOutAndAPrologueInsideItIsKept() {
        val html = indexHtml(1..5).replace(
            "<li><a href='/lantern/chapter-3'>",
            "<li><a href='/lantern/interlude'>Interlude</a></li><li><a href='/lantern/chapter-3'>",
        )
        val page = ChapterIndex.read(html, index)
        assertEquals(listOf("Chapter 1", "Chapter 2", "Interlude", "Chapter 3", "Chapter 4", "Chapter 5"), page.chapters.map { it.title })
    }

    @Test
    fun aPageWithoutAChapterListGivesNone() {
        val page = ChapterIndex.read("<html><body><a href='/a'>About</a><a href='/b'>Chapter 1</a><p>Hello</p></body></html>", index)
        assertTrue(page.chapters.isEmpty())
    }

    @Test
    fun aChapterLinkedTwiceIsCountedOnceAtItsPlaceInTheList() {
        val html = indexHtml(1..5).replace("<ul>", "<a href='/lantern/chapter-5'>Latest: Chapter 5</a><ul>")
        val page = ChapterIndex.read(html, index)
        assertEquals((1..5).map(::chapterUrl), page.chapters.map { it.url })
        assertEquals(1, page.duplicates)
    }

    @Test
    fun chaptersOnAnotherSiteAndDeadLinksAreSetApart() {
        val html = indexHtml(1..5).replace(
            "<li><a href='/lantern/chapter-4'>",
            "<li><a href='https://other.example/p/chapter-3-5'>Chapter 3.5</a></li><li><a href='javascript:void(0)'>Chapter 3.6</a></li>" +
                "<li><a href='/lantern/chapter-4'>",
        )
        val page = ChapterIndex.read(html, index)
        assertEquals(6, page.chapters.size)
        assertEquals(listOf("Chapter 3.5"), page.chapters.filter { it.offSite }.map { it.title })
        assertEquals(1, page.invalid)
    }

    @Test
    fun aNewestFirstListIsPutInReadingOrder() {
        site.put(index, indexHtml(30 downTo 1))
        assertEquals((1..30).map(::chapterUrl), discover(index, site.load).chapters.map { it.url })
    }

    @Test
    fun pagesAreFollowedByRelNextNextTextAndPageNumbers() {
        site.put(index, indexHtml(1..10, "<a rel='next' href='/lantern?page=2'>2</a>"))
        site.put("$index?page=2", indexHtml(11..20, "<a href='/lantern?page=1'>Prev</a> <a href='/lantern?page=3'>Next »</a>"))
        site.put("$index?page=3", indexHtml(21..30, "<a href='/lantern?page=2'>2</a> <a href='/lantern?page=4'>4</a>"))
        site.put("$index?page=4", indexHtml(31..35, "<a href='/lantern?page=3'>3</a>"))
        val found = discover(index, site.load)
        assertEquals((1..35).map(::chapterUrl), found.chapters.map { it.url })
        assertEquals(4, found.pages)
        assertNull(found.stop)
    }

    @Test
    fun aNewestFirstListOverSeveralPagesIsPutInReadingOrder() {
        site.put(index, indexHtml(20 downTo 11, "<a href='/lantern/page/2'>Older posts</a>"))
        site.put("$index/page/2", indexHtml(10 downTo 1))
        assertEquals((1..20).map(::chapterUrl), discover(index, site.load).chapters.map { it.url })
    }

    @Test
    fun pagesThatLinkInACircleStopAtTheLoop() {
        site.put(index, indexHtml(1..10, "<a href='/lantern?page=2'>Next</a>"))
        site.put("$index?page=2", indexHtml(11..20, "<a href='/lantern'>Next</a>"))
        val found = discover(index, site.load)
        assertEquals(IndexStop.Loop, found.stop)
        assertEquals(20, found.chapters.size)
        assertEquals(2, site.loads.size)
    }

    @Test
    fun readingStopsAtThePageLimit() {
        for (page in 1..150) {
            val url = if (page == 1) index else "$index?page=$page"
            site.put(url, indexHtml((page * 10 - 9)..(page * 10), "<a href='/lantern?page=${page + 1}'>Next</a>"))
        }
        val found = discover(index, site.load)
        assertEquals(IndexStop.PageLimit, found.stop)
        assertEquals(100, found.pages)
        assertEquals(1000, found.chapters.size)
        assertEquals(100, site.loads.size)
    }

    @Test
    fun readingStopsAfterFiveMinutes() {
        for (page in 1..20) {
            site.put(if (page == 1) index else "$index?page=$page", indexHtml((page * 10 - 9)..(page * 10), "<a href='/lantern?page=${page + 1}'>Next</a>"))
        }
        var clock = 0L
        val found = discover(index, site.load, now = { clock.also { clock += 61_000 } })
        assertEquals(IndexStop.TimeLimit, found.stop)
        assertTrue(found.pages in 4..6)
    }

    @Test
    fun aLaterPageThatFailsLeavesAnIncompleteList() {
        site.put(index, indexHtml(1..10, "<a href='/lantern?page=2'>Next</a>"))
        val found = discover(index, site.load)
        assertEquals(IndexStop.PageFailed, found.stop)
        assertEquals(10, found.chapters.size)
        assertEquals(1, found.pages)
        assertNull(found.problem)
    }

    @Test
    fun aFirstPageThatCannotBeReadIsAProblemNotAnEmptyList() {
        site.put(index, "<html><title>Just a moment...</title><body><div id='challenge-form'></div></body></html>", status = 403)
        assertEquals(ChapterError.Captcha, discover(index, site.load).problem)
        site.put(index, "", status = 0)
        assertEquals(ChapterError.Network, discover(index, site.load).problem)
        site.put(index, "<html><body>Slow down</body></html>", status = 429)
        assertEquals(ChapterError.RateLimited, discover(index, site.load).problem)
    }

    // Like novtales: the page shows the first 12 chapters, says how many there are, and draws the rest with script.
    @Test
    fun aListThatShowsOnlyItsFirstChaptersIsFilledInFromTheNumberingAndThePagesCount() {
        site.put(index, indexHtml(1..12, "<p>Page 1 of 75 · 897 chapters</p><button>Next</button>"))
        val found = discover(index, site.load)
        assertEquals((1..897).map(::chapterUrl), found.chapters.map { it.url })
        assertEquals("Chapter 12", found.chapters[11].title)
        assertEquals("Chapter 897", found.chapters.last().title)
        assertEquals(885, found.inferred)
    }

    // Like wtr-lab: only a Start Reading button, and "Chapters" with the count beside it.
    @Test
    fun aPageWithOnlyAStartReadingButtonIsFilledInFromItsCount() {
        val html = "<html><body><h1>Tomb</h1><a href='/lantern/chapter-1'>Start Reading</a>" +
            "<span>Chapters</span><span>598</span><a href='/about'>About</a></body></html>"
        val page = ChapterIndex.read(html, index)
        assertEquals((1..598).map(::chapterUrl), page.chapters.map { it.url })
        assertEquals(598, page.inferred)
        assertEquals("Chapter 1", page.chapters[0].title)
    }

    @Test
    fun nothingIsFilledInWithoutACountOrWhenTheNumberingHasAGapOrNamesInIt() {
        assertEquals(12, ChapterIndex.read(indexHtml(1..12), index).chapters.size)
        assertEquals(11, ChapterIndex.read(indexHtml((1..12) - 5, "<p>897 chapters</p>"), index).chapters.size)
        val named = indexHtml(1..5, "<p>897 chapters</p>").replace("/lantern/chapter-3'", "/lantern/chapter-3-the-gate'")
        assertEquals(5, ChapterIndex.read(named, index).chapters.size)
        assertEquals(0, ChapterIndex.read(indexHtml(1..12, "<p>12 chapters</p>"), index).inferred)
    }

    @Test
    fun aListWithANextPageIsReadPageByPageNotFilledIn() {
        val page = ChapterIndex.read(indexHtml(1..10, "<p>897 chapters</p><a href='/lantern?page=2'>Next</a>"), index)
        assertEquals(10, page.chapters.size)
        assertEquals(0, page.inferred)
    }

    // Like webnovel's phone site: the novel's page has a Read button and a link to the table of contents.
    @Test
    fun aNovelPageWithoutAListFollowsItsTableOfContentsLink() {
        site.put(
            index,
            "<html><body><h1>The Lantern Archive</h1><a href='/lantern/31208015751346911'>read now</a>" +
                "<a href='/lantern/catalog'>Table of Contents1432 Chapters Updated</a></body></html>",
        )
        site.put("$index/catalog", indexHtml(1..40, "<a href='/lantern/catalog'>Table of Contents</a>"))
        val found = discover(index, site.load)
        assertEquals((1..40).map(::chapterUrl), found.chapters.map { it.url })
        assertEquals(2, found.pages)
        assertEquals(0, found.inferred)
        assertNull(found.stop)
    }

    @Test
    fun aTableOfContentsLinkIsPreferredToWorkingTheChaptersOut() {
        val html = "<html><body><a href='/lantern/chapter-1'>Start Reading</a><span>Chapters</span><span>598</span>" +
            "<a href='/lantern/chapters'>See all</a></body></html>"
        assertEquals("$index/chapters", ChapterIndex.read(html, index).nextPage)
    }
}
