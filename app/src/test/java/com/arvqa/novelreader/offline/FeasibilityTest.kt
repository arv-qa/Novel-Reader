package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.SampleResult
import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import com.arvqa.novelreader.offline.FakeSite.Companion.indexHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The feasibility cases of the version 5 requirement REQ-C03. */
class FeasibilityTest {
    private val site = FakeSite()
    private val index = "$SITE/lantern"

    /** A 1,500 chapter novel whose chapters all load, but for [broken]. */
    private fun novel(broken: Set<Int> = emptySet()) {
        for (page in 1..15) {
            val next = if (page < 15) "<a href='/lantern?page=${page + 1}'>Next</a>" else ""
            site.put(if (page == 1) index else "$index?page=$page", indexHtml((page * 100 - 99)..(page * 100), next))
        }
        (1..1500).filter { it !in broken }.forEach { site.chapter(chapterUrl(it), "Chapter $it") }
    }

    private fun check() = checkFeasibility(index, site.load, site.fetcher)

    @Test // TC-C03-01
    fun fiveGoodSamplesOf1500IsSupportedWithTheRestUntested() {
        novel()
        val report = check().report
        assertEquals(Outcome.Supported, report.outcome)
        assertEquals(1500, report.discovered)
        assertEquals(5, report.samples.size)
        assertEquals(5, report.passed)
        assertEquals(0, report.failed)
        assertEquals(1495, report.untested)
        assertEquals(15, report.pages)
        // Fifteen index pages and five chapters were loaded, nothing more.
        assertEquals(20, site.loads.size)
    }

    @Test
    fun theSamplesAreTheEndsTheMiddleAndTheQuarters() {
        novel()
        assertEquals(setOf(1, 375, 750, 1126, 1500).map(::chapterUrl).toSet(), check().report.samples.map { it.url }.toSet())
        val few = (1..3).map { ChapterLink(chapterUrl(it), "Chapter $it") }
        assertEquals(few.toSet(), samplesOf(few).toSet())
        assertTrue(samplesOf(emptyList()).isEmpty())
    }

    @Test // TC-C03-02, TC-C03-06
    fun oneFailedSampleOfFiveIsPartialAndNamesTheFailure() {
        novel(broken = setOf(750))
        val report = check().report
        assertEquals(Outcome.Partial, report.outcome)
        assertEquals(4, report.passed)
        assertEquals(1, report.failed)
        assertEquals(1495, report.untested)
        assertEquals(listOf(chapterUrl(750) to ChapterError.NotFound), report.samples.filter { it.error != null }.map { it.url to it.error })
    }

    @Test // TC-C03-03
    fun anIndexWithNoChapterListIsUnsupported() {
        site.put(index, "<html><body><h1>The Lantern Archive</h1><p>Coming soon.</p></body></html>")
        val check = check()
        assertEquals(Outcome.Unsupported, check.report.outcome)
        assertEquals(0, check.report.discovered)
        assertTrue(check.report.samples.isEmpty())
    }

    @Test // TC-C03-04
    fun aNetworkLossWhileSamplingIsInconclusive() {
        novel()
        site.put(chapterUrl(750), "", status = 0)
        site.put(chapterUrl(1500), "", status = 0)
        assertEquals(Outcome.Inconclusive, check().report.outcome)
    }

    @Test
    fun anIndexThatCannotBeReachedIsInconclusiveAndABlockedOneUnsupported() {
        site.put(index, "", status = 0)
        assertEquals(Outcome.Inconclusive, check().report.outcome)
        site.put(index, "<html><body>Forbidden</body></html>", status = 403)
        val blocked = check().report
        assertEquals(Outcome.Unsupported, blocked.outcome)
        assertEquals(ChapterError.Forbidden, blocked.problem)
    }

    @Test
    fun aSignInWallIsUnsupportedAndStopsSampling() {
        novel()
        site.put(chapterUrl(1), "<html><body><h1>Sign in</h1><form><input type='password'></form></body></html>")
        val report = check().report
        assertEquals(Outcome.Unsupported, report.outcome)
        assertEquals(1, report.samples.size)
        assertEquals(1499, report.untested)
    }

    @Test
    fun everySampleFailingIsUnsupported() {
        site.put(index, indexHtml(1..50))
        assertEquals(Outcome.Unsupported, check().report.outcome)
    }

    @Test
    fun anIncompleteIndexOrOffSiteChaptersMakeItPartial() {
        novel()
        site.pages.remove("$index?page=9")
        val cut = check().report
        assertEquals(Outcome.Partial, cut.outcome)
        assertEquals(IndexStop.PageFailed, cut.stop)
        assertEquals(800, cut.discovered)

        site.pages.clear()
        site.put(index, indexHtml(1..20).replace("<li><a href='/lantern/chapter-9'>", "<li><a href='https://other.example/x/chapter-8-5'>Chapter 8.5</a></li><li><a href='/lantern/chapter-9'>"))
        (1..20).forEach { site.chapter(chapterUrl(it), "Chapter $it") }
        val offSite = check()
        assertEquals(Outcome.Partial, offSite.report.outcome)
        assertEquals(20, offSite.report.discovered)
        assertEquals(1, offSite.report.offSite)
        assertEquals(21, offSite.chapters.size)
    }

    @Test
    fun theSizeEstimateComesFromTheSamplesThatPassed() {
        val report = Report(
            Outcome.Partial, 1000, 0, 1, null, null, 0, 0,
            listOf(Sample("a", "A", null, 18_000), Sample("b", "B", null, 31_000), Sample("c", "C", ChapterError.Short, 0)),
        )
        assertEquals(3_600_000L..6_200_000L, report.estimate(200))
        assertNull(report.copy(samples = report.samples.takeLast(1)).estimate(200))
    }

    @Test
    fun aReportSurvivesEncodingAndDecoding() {
        novel(broken = setOf(750))
        val report = check().report
        assertEquals(report, Report.decode(report.encode()))
        val odd = report.copy(stop = IndexStop.Loop, problem = ChapterError.Captcha, samples = listOf(Sample("u", "Tab\tand\nbreak", null, 5)))
        assertEquals("Tab and break", Report.decode(odd.encode())!!.samples.single().title)
        assertNull(Report.decode("something else"))
        assertNull(Report.decode(""))
    }

    @Test // AC-C03-01, AC-C03-02
    fun aCheckNeverMarksAChapterDownloaded() {
        novel(broken = setOf(750))
        val check = check()
        val rows = mergeChapters(7, emptyList(), check)
        assertEquals(1500, rows.size)
        assertTrue(rows.all { it.state == ChapterState.Skipped && it.novelId == 7L })
        assertEquals(4, rows.count { it.sample == SampleResult.Passed })
        assertEquals(1, rows.count { it.sample == SampleResult.Failed })
        assertEquals(1495, rows.count { it.sample == SampleResult.NotTested })
        assertEquals((0 until 1500).toList(), rows.map { it.listOrder })
    }

    @Test
    fun aLaterCheckKeepsWhatWasDownloaded() {
        site.put(index, indexHtml(1..10))
        (1..12).forEach { site.chapter(chapterUrl(it), "Chapter $it") }
        val before = mergeChapters(7, emptyList(), check()).mapIndexed { i, row -> row.copy(id = i + 1L) }
            .map { if (it.listOrder < 4) it.copy(state = ChapterState.Verified, sha256 = "abc", bytes = 9) else it }
        // Two chapters are added and one moves to another site.
        site.put(index, indexHtml(1..12).replace("href='/lantern/chapter-2'", "href='https://other.example/x/chapter-2'"))
        val after = mergeChapters(7, before, check())
        assertEquals(12, after.size)
        assertEquals(listOf(1L, 0L, 3L, 4L), after.take(4).map { it.id })
        assertEquals(Discovery.Excluded, after[1].discovery)
        assertEquals(3, after.count { it.state == ChapterState.Verified && it.sha256 == "abc" })
        assertEquals(listOf(0L, 0L), after.takeLast(2).map { it.id })
    }
}
