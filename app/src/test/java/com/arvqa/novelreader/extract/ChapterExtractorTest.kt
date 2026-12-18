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
}
