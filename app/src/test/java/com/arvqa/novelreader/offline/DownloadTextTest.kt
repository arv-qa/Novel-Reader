package com.arvqa.novelreader.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadTextTest {
    private fun report(outcome: Outcome, discovered: Int, samples: List<Sample>, problem: ChapterError? = null, stop: IndexStop? = null) =
        Report(outcome, discovered, offSite = 0, pages = 2, stop = stop, problem = problem, duplicates = 0, invalid = 0, samples = samples)

    @Test
    fun `found, tested and untested chapters are counted apart`() {
        val samples = listOf(
            Sample("https://site.example/c1", "Chapter 1", null, 1024 * 1024),
            Sample("https://site.example/c50", "Chapter 50", ChapterError.NoText, 0),
        )
        val lines = reportLines(report(Outcome.Partial, 100, samples))
        assertEquals("100 chapters found on 2 list pages.", lines[0])
        assertEquals("2 tested: 1 read, 1 failed.", lines[1])
        assertEquals("98 not tested. Each one is checked when it downloads.", lines[2])
        assertTrue("Chapter 50: no chapter text was found." in lines)
        assertTrue("All chapters would take about 100.0 MB to 100.0 MB." in lines)
    }

    @Test
    fun `a page with no chapter list says what to do`() {
        val lines = reportLines(report(Outcome.Unsupported, 0, emptyList()))
        assertEquals(1, lines.size)
        assertTrue(lines[0].startsWith("No chapter list was found"))
    }

    @Test
    fun `a page that didn't load and a list cut short are both named`() {
        assertEquals(
            listOf("The page couldn't be read: no connection, or the site didn't answer."),
            reportLines(report(Outcome.Inconclusive, 0, emptyList(), problem = ChapterError.Network)),
        )
        assertTrue(reportLines(report(Outcome.Partial, 10, emptyList(), stop = IndexStop.PageFailed)).any { "may be incomplete" in it })
    }

    @Test
    fun `every pause reason tells the reader what to do`() {
        PauseReason.entries.forEach { assertTrue(it.name, pauseText(it.name).isNotEmpty()) }
        assertEquals("", pauseText(null))
        assertEquals("", pauseText("NotAReason"))
    }

    @Test
    fun `chapters worked out from the numbering are said apart from the ones on the page`() {
        val report = report(Outcome.Supported, 897, emptyList()).copy(inferred = 885)
        assertTrue(reportLines(report)[1].startsWith("The page shows 12 of them. The other 885 are worked out"))
        assertEquals(885, Report.decode(report.encode())!!.inferred)
        assertEquals(0, Report.decode(report.encode().lines()[0].substringBeforeLast('\t'))!!.inferred)
    }
}
