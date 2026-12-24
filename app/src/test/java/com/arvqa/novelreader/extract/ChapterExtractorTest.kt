package com.arvqa.novelreader.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterExtractorTest {

    private val paragraphs = (1..6).joinToString("<br><br>") { "Paragraph $it. " + "The lanterns thinned as Eli walked on. ".repeat(3) }

    private val bloggerPage = """
        <html><head><title>The Lantern Archive: Chapter 12</title></head><body>
        <div class="header-widget"><h1>The Lantern Archive</h1></div>
        <div class="sidebar"><a href="/p/next-steps.html">Next steps for readers</a></div>
        <div class="post">
          <h3 class="post-title">Chapter 12: The Quiet Gate</h3>
          <div class="post-body entry-content">
            <a href="/2026/11/chapter-11.html">« Previous Chapter</a> | <a href="/p/toc.html">Index</a> |
            <a href="/2026/11/chapter-13.html">Next Chapter »</a>
            <div>$paragraphs</div>
            <ins class="adsbygoogle">ad</ins><script>evil()</script>
            <div class="post-share-buttons">Share</div>
          </div>
        </div>
        <div id="blog-pager"><span id="blog-pager-newer-link"><a href="/2026/11/newer.html">Newer Post</a></span></div>
        </body></html>
    """.trimIndent()

    @Test
    fun bloggerPageGivesTitlesParagraphsAndChapterLinks() {
        val result = ChapterExtractor.extract(bloggerPage, "https://lantern.blogspot.com/2026/11/chapter-12.html")
        val chapter = (result as ExtractionResult.Success).chapter
        assertEquals("The Lantern Archive", chapter.novelTitle)
        assertEquals("Chapter 12: The Quiet Gate", chapter.chapterTitle)
        assertEquals("https://lantern.blogspot.com/2026/11/chapter-11.html", chapter.prevUrl)
        assertEquals("https://lantern.blogspot.com/2026/11/chapter-13.html", chapter.nextUrl)
        val texts = chapter.blocks.filterIsInstance<ReaderBlock.Paragraph>().map { it.text }
        assertEquals(7, texts.size)
        assertEquals("| Index |", texts[0])
        assertTrue(texts[1].startsWith("Paragraph 1."))
        assertTrue(texts.none { "ad" == it || "Share" in it || "evil" in it || "Chapter" in it })
    }

    @Test
    fun bloggerPagerIsTheFallbackForNextChapter() {
        val page = bloggerPage.replace("""<a href="/2026/11/chapter-13.html">Next Chapter »</a>""", "")
        val chapter = (ChapterExtractor.extract(page, "https://lantern.blogspot.com/c12.html") as ExtractionResult.Success).chapter
        assertEquals("https://lantern.blogspot.com/2026/11/newer.html", chapter.nextUrl)
    }

    @Test
    fun chapterLinksThatAreNotWebAddressesAreLeftOut() {
        val page = bloggerPage.replace("/2026/11/chapter-13.html", "javascript:void(0)").replace("/2026/11/chapter-11.html", "file:///a")
        val chapter = (ChapterExtractor.extract(page, "https://lantern.blogspot.com/c12.html") as ExtractionResult.Success).chapter
        assertEquals(null, chapter.nextUrl)
        assertEquals(null, chapter.prevUrl)
    }

    @Test
    fun customDomainBloggerIsDetectedByGenerator() {
        val page = bloggerPage.replace("<head>", """<head><meta name="generator" content="blogger">""")
            .replace("""class="post-body entry-content"""", """class="post-body entry-content" id="body"""")
        val chapter = (ChapterExtractor.extract(page, "https://www.lantern-novels.com/c12.html") as ExtractionResult.Success).chapter
        assertEquals("The Lantern Archive", chapter.novelTitle)
    }

    @Test
    fun otherSitesUseTheDensestElementAndCjkLinks() {
        val body = (1..6).joinToString("") { "<p>第${it}段。" + "灯笼渐渐稀少，只剩下一盏。".repeat(10) + "</p>" }
        val page = """<html><head><title>第十二章</title></head><body><nav>Home</nav><h1>第十二章</h1>
            <article>$body</article><a href="/c11">上一章</a><a href="/c13">下一章</a></body></html>"""
        val chapter = (ChapterExtractor.extract(page, "https://novels.example/c12") as ExtractionResult.Success).chapter
        assertEquals("第十二章", chapter.chapterTitle)
        assertEquals(6, chapter.blocks.size)
        assertEquals("https://novels.example/c11", chapter.prevUrl)
        assertEquals("https://novels.example/c13", chapter.nextUrl)
    }

    @Test
    fun shortTextIsLowConfidenceAndEmptyPageFails() {
        val short = ChapterExtractor.extract("<html><body><p>Just one line.</p></body></html>", "https://a.example/")
        assertTrue(short is ExtractionResult.LowConfidence)
        val empty = ChapterExtractor.extract("<html><body><script>x()</script></body></html>", "https://a.example/")
        assertTrue(empty is ExtractionResult.Failed)
    }

    private fun infiniteReaderPage(vararg numbers: Int) = """<html><head><title>Saintess Chapter ${numbers[0]} - WTR-LAB</title></head><body>
        <div class="reader-container">""" + numbers.joinToString("") { n ->
        """<div class="chapter-wrap"><button><span>Prev</span></button><span>Ch. $n / 833</span><button><span>Next</span></button></div>
        <div id="chapter-$n" class="chapter-container"><span><b>#$n</b>Chapter $n</span>
        <div class="chapter-body">""" + (1..8).joinToString("") { line ->
            """<div data-line="$line" class="wtr-line">Chapter $n line $line. """ + "The demons watched the star map. ".repeat(line * 2) + "</div>"
        } + "</div></div>"
    } + "</div></body></html>"

    @Test
    fun infiniteReaderGivesTheAddressedChapterAndNumberedLinks() {
        val url = "https://wtr-lab.com/en/novel/39094/saintess/chapter-556?service=web"
        val chapter = (ChapterExtractor.extract(infiniteReaderPage(556, 557, 558), url) as ExtractionResult.Success).chapter
        val texts = chapter.blocks.filterIsInstance<ReaderBlock.Paragraph>().map { it.text }
        assertEquals((1..8).map { "Chapter 556 line $it." }, texts.map { it.substringBefore(" The") })
        assertEquals("https://wtr-lab.com/en/novel/39094/saintess/chapter-555?service=web", chapter.prevUrl)
        assertEquals("https://wtr-lab.com/en/novel/39094/saintess/chapter-557?service=web", chapter.nextUrl)
    }

    @Test
    fun infiniteReaderLastChapterHasNoNext() {
        val chapter = (ChapterExtractor.extract(infiniteReaderPage(833), "https://wtr-lab.com/en/novel/1/s/chapter-833") as ExtractionResult.Success).chapter
        assertEquals("https://wtr-lab.com/en/novel/1/s/chapter-832", chapter.prevUrl)
        assertEquals(null, chapter.nextUrl)
    }

    private val line = "The demons watched the star map in silence. "

    private fun genericPage(chapter: String) = """<html><head><title>Chapter 9</title></head><body>
        <ul class="menu">${(1..20).joinToString("") { "<li><a href=\"/n$it\">Novel number $it of the month</a></li>" }}</ul>
        <div class="sidebar"><p>${line.repeat(3)}</p></div>
        $chapter
        <div class="footer"><a href="/c8">Previous</a><a href="/c10">Next</a></div></body></html>"""

    private fun paragraphsOf(page: String) =
        (ChapterExtractor.extract(page, "https://novels.example/c9") as ExtractionResult.Success).chapter
            .blocks.filterIsInstance<ReaderBlock.Paragraph>().map { it.text }

    @Test
    fun paragraphsMarkedByDivsAreReadInFull() {
        val texts = paragraphsOf(genericPage("<main><div class=\"text\">" + (1..10).joinToString("") { "<div>Line $it. ${line.repeat(it)}</div>" } + "</div></main>"))
        assertEquals((1..10).map { "Line $it." }, texts.map { it.substringBefore(" The") })
    }

    @Test
    fun paragraphsWrappedOneByOneAreReadInFull() {
        val texts = paragraphsOf(genericPage("<article>" + (1..10).joinToString("") { "<div class=\"p\"><p>Line $it. ${line.repeat(it)}</p></div>" } + "</article>"))
        assertEquals(10, texts.size)
    }

    @Test
    fun paragraphsSplitByLineBreaksAreReadInFull() {
        val texts = paragraphsOf(genericPage("<div id=\"content\">" + (1..10).joinToString("<br><br>") { "Line $it. ${line.repeat(it)}" } + "</div>"))
        assertEquals(10, texts.size)
    }

    @Test
    fun paragraphsWrappedTwiceAreReadInFull() {
        val texts = paragraphsOf(genericPage("<div class=\"cha-words\">" + (1..10).joinToString("") {
            "<div class=\"para\"><div class=\"dib\"><p>Line $it. ${line.repeat(it)}</p><i class=\"icon\"></i></div></div>"
        } + "</div>"))
        assertEquals((1..10).map { "Line $it." }, texts.map { it.substringBefore(" The") })
    }

    @Test
    fun textHeldTwiceIsShownOnce() {
        val text = (1..6).joinToString("") { "<p>Line $it. ${line.repeat(2)}</p>" }
        val texts = paragraphsOf(genericPage("<article>$text<p>***</p><p>***</p><div class=\"mobile\">$text</div></article>"))
        assertEquals((1..6).map { "Line $it." } + listOf("***", "***"), texts.map { it.substringBefore(" The") })
    }

    @Test
    fun chapterTitleAtTheTopOfTheTextIsDropped() {
        val chapter = (ChapterExtractor.extract(
            genericPage("<article><h1>Chapter 9</h1>" + (1..6).joinToString("") { "<p>Line $it. ${line.repeat(2)}</p>" } + "</article>"),
            "https://novels.example/c9",
        ) as ExtractionResult.Success).chapter
        assertEquals("Chapter 9", chapter.chapterTitle)
        assertTrue(chapter.blocks.none { it is ReaderBlock.Heading })
        assertEquals(6, chapter.blocks.size)
    }

    @Test
    fun outlineNamesTheRuleAndElementsButNoPageText() {
        val outline = ChapterExtractor.outline(bloggerPage, "https://lantern.blogspot.com/2026/11/chapter-12.html")
        assertTrue(outline, outline.startsWith("Rule: Blogger\nResult: Success\nParagraphs: 7,"))
        assertTrue(outline, outline.contains("Previous link: found, next link: found"))
        assertTrue(outline, outline.contains("div.post > div.post-body.entry-content"))
        assertTrue(outline, "lanterns" !in outline && "Quiet Gate" !in outline)
    }

    @Test
    fun aPickedSelectorComesFirstAndOthersStillWorkWithoutIt() {
        val page = "<html><body><div class=\"notes\">" + "Translator notes go here and run long. ".repeat(40) +
            "</div><div class=\"story\">" + (1..6).joinToString("") { "<p>Story paragraph $it. " + "Snow fell on the pass. ".repeat(5) + "</p>" } +
            "</div></body></html>"
        val picked = (ChapterExtractor.extract(page, "https://n.example/c/2", "div.story") as ExtractionResult.Success).chapter
        assertTrue(picked.blocks.first().text.startsWith("Story paragraph 1."))
        // A selector that finds nothing, or that Jsoup can't read, leaves the usual rules.
        assertEquals(
            ChapterExtractor.extract(page, "https://n.example/c/2"),
            ChapterExtractor.extract(page, "https://n.example/c/2", "div.gone"),
        )
        assertEquals(
            ChapterExtractor.extract(page, "https://n.example/c/2"),
            ChapterExtractor.extract(page, "https://n.example/c/2", "div[[["),
        )
        assertTrue(ChapterExtractor.outline(page, "https://n.example/c/2", "div.story").startsWith("Rule: Site pick (div.story)"))
    }
}
