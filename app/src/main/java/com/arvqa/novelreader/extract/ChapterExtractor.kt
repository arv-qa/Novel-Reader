package com.arvqa.novelreader.extract

import com.arvqa.novelreader.data.isWebUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

/**
 * Turns a page's rendered HTML into a [Chapter]. Blogger pages (the target sites) use
 * the Blogger rule, and infinite readers such as wtr-lab the chapter-block rule; other
 * pages fall back to the element holding the most paragraph text.
 */
object ChapterExtractor {

    /**
     * [siteSelector] is where the reader showed the chapter text is on this site. It comes
     * first, inside the page's current chapter block when there is one, and the other
     * rules are used when it finds nothing.
     */
    fun extract(html: String, url: String, siteSelector: String? = null): ExtractionResult {
        val doc = Jsoup.parse(html, url)
        doc.select(STRIPPED).remove()
        val blogger = isBlogger(doc, url)
        val block = chapterBlock(doc, url)
        val content = siteContent(doc, block?.element, siteSelector)
            ?: (if (blogger) doc.selectFirst(".post-body") else null)
            ?: block?.let { it.element.selectFirst(".chapter-body") ?: it.element }
            ?: densestElement(doc)
            ?: return ExtractionResult.Failed("No chapter text found on this page")
        if (blogger) content.select(BLOGGER_REMOVE).remove()

        val prev = chapterLink(doc, content, PREV_LATIN, PREV_CJK, "prev", if (blogger) "#blog-pager-older-link a" else null)
        val next = chapterLink(doc, content, NEXT_LATIN, NEXT_CJK, "next", if (blogger) "#blog-pager-newer-link a" else null)
        val prevUrl = block?.prevUrl ?: prev?.absUrl("href")?.takeIf(::isWebUrl)
        val nextUrl = block?.nextUrl ?: next?.absUrl("href")?.takeIf(::isWebUrl)
        // Chapter links inside the text become the Reader's own buttons.
        listOfNotNull(prev, next).filter { it.parents().contains(content) }.forEach { it.remove() }
        val novelTitle = text(doc, if (blogger) ".header-widget h1, #header h1" else null)
            ?: doc.selectFirst("meta[property=og:site_name]")?.attr("content")?.ifBlank { null }
        val chapterTitle = text(doc, if (blogger) ".post-title, h1.entry-title" else "h1")
            ?: doc.title().ifBlank { null }
        val blocks = withoutRepeats(blocks(content), chapterTitle)
        val chapter = Chapter(
            url = url,
            novelTitle = novelTitle,
            chapterTitle = chapterTitle,
            blocks = blocks,
            prevUrl = prevUrl,
            nextUrl = nextUrl,
        )
        val paragraphs = blocks.filterIsInstance<ReaderBlock.Paragraph>()
        val length = paragraphs.sumOf { it.text.length }
        return when {
            paragraphs.isEmpty() -> ExtractionResult.Failed("No chapter text found on this page")
            length >= MIN_TEXT && paragraphs.size >= MIN_PARAGRAPHS -> ExtractionResult.Success(chapter)
            else -> ExtractionResult.LowConfidence(chapter, "Only ${paragraphs.size} short paragraphs found")
        }
    }

    /**
     * How [extract] reads the page, for a bad-extraction report: the rule it uses, the
     * result, whether it found chapter links, and the five elements holding the most text.
     * It names elements by tag, id and classes only, so no page text goes in a report.
     */
    fun outline(html: String, url: String, siteSelector: String? = null): String {
        val result = extract(html, url, siteSelector)
        val doc = Jsoup.parse(html, url)
        doc.select(STRIPPED).remove()
        val rule = when {
            siteContent(doc, chapterBlock(doc, url)?.element, siteSelector) != null -> "Site pick ($siteSelector)"
            isBlogger(doc, url) && doc.selectFirst(".post-body") != null -> "Blogger"
            chapterBlock(doc, url) != null -> "Chapter block"
            else -> "Densest element"
        }
        val chapter = (result as? ExtractionResult.Success)?.chapter ?: (result as? ExtractionResult.LowConfidence)?.chapter
        val paragraphs = chapter?.blocks?.filterIsInstance<ReaderBlock.Paragraph>().orEmpty()
        val reason = (result as? ExtractionResult.LowConfidence)?.reason ?: (result as? ExtractionResult.Failed)?.reason
        val candidates = textScores(doc).entries.sortedByDescending { it.value }.take(5)
        return buildString {
            appendLine("Rule: $rule")
            appendLine("Result: ${result::class.simpleName}${reason?.let { " ($it)" }.orEmpty()}")
            appendLine("Paragraphs: ${paragraphs.size}, ${paragraphs.sumOf { it.text.length }} characters")
            appendLine("Previous link: ${if (chapter?.prevUrl != null) "found" else "none"}, next link: ${if (chapter?.nextUrl != null) "found" else "none"}")
            appendLine("Elements with the most text (score):")
            candidates.forEach { (el, score) -> appendLine("- ${path(el)} ($score)") }
        }.trimEnd()
    }

    /** The element [selector] finds, in [block] first, or null; a selector Jsoup can't read finds nothing. */
    private fun siteContent(doc: Document, block: Element?, selector: String?): Element? {
        if (selector.isNullOrBlank()) return null
        return runCatching { block?.selectFirst(selector) ?: doc.selectFirst(selector) }.getOrNull()
            ?.takeIf { it.text().isNotBlank() }
    }

    /** [el] and up to three ancestors as `tag#id.class`, outermost first. */
    private fun path(el: Element): String =
        (el.parents().take(3).reversed() + el).joinToString(" > ") { e ->
            e.tagName() + (if (e.id().isEmpty()) "" else "#" + e.id()) + e.classNames().take(3).joinToString("") { ".$it" }
        }

    private fun isBlogger(doc: Document, url: String): Boolean =
        url.substringAfter("://").substringBefore('/').endsWith(".blogspot.com") ||
            doc.selectFirst("meta[name=generator]")?.attr("content").equals("blogger", ignoreCase = true)

    private class ChapterBlock(val element: Element, val prevUrl: String?, val nextUrl: String?)

    /**
     * The `#chapter-N` element of a page whose address ends in `chapter-N`. Infinite readers
     * such as wtr-lab hold the next chapters on the same page, and mark chapter changes with
     * buttons, not links, so the chapter links are the address with N - 1 and N + 1. Next is
     * offered only when the page already holds chapter N + 1, so the last chapter has none.
     */
    private fun chapterBlock(doc: Document, url: String): ChapterBlock? {
        val match = CHAPTER_URL.find(url) ?: return null
        val number = match.groupValues[1].toInt()
        val element = doc.getElementById("chapter-$number") ?: return null
        fun urlFor(n: Int) = url.replaceRange(match.groups[1]!!.range, n.toString())
        return ChapterBlock(
            element = element,
            prevUrl = if (number > 1) urlFor(number - 1) else null,
            nextUrl = if (doc.getElementById("chapter-${number + 1}") != null) urlFor(number + 1) else null,
        )
    }

    private fun text(doc: Document, selector: String?): String? =
        selector?.let { doc.selectFirst(it)?.text()?.ifBlank { null } }

    /**
     * The element holding the most chapter text. Each text block (a block element with no
     * block inside it, such as a <p> or a one-line <div>) adds its text, less its link text,
     * to the parent and half of it to the grandparent of its paragraph: the block with any
     * wrappers that hold only it, as on webnovel, where each <p> sits in two <div>s. So
     * paragraphs count whatever tag marks them and however they are wrapped. A block that
     * splits its text with <br> holds the paragraphs itself, so it keeps its own text and
     * its parent gets the half.
     */
    private fun densestElement(doc: Document): Element? =
        textScores(doc).maxByOrNull { it.value }?.key?.takeIf { it.text().isNotBlank() }

    /** Each element's text score, as [densestElement] counts it. */
    private fun textScores(doc: Document): Map<Element, Int> {
        val scores = LinkedHashMap<Element, Int>()
        fun add(el: Element?, score: Int) {
            if (el != null && score > 0) scores[el] = (scores[el] ?: 0) + score
        }
        for (el in doc.body().select("*")) {
            if (!el.isBlock || el.children().any { it.isBlock }) continue
            val length = el.text().length - el.select("a").sumOf { it.text().length }
            if (el.selectFirst("br") != null) {
                add(el, length)
                add(el.parent(), length / 2)
            } else {
                var paragraph = el
                while (paragraph.parent()?.let { it !== doc.body() && it.children().count { c -> c.isBlock } == 1 } == true) {
                    paragraph = paragraph.parent()!!
                }
                add(paragraph.parent(), length)
                add(paragraph.parent()?.parent(), length / 2)
            }
        }
        return scores
    }

    /**
     * Splits [content] into blocks at block elements and line breaks: novel blogs mark
     * paragraphs with either. Only text and headings survive.
     */
    private fun blocks(content: Element): List<ReaderBlock> {
        val blocks = mutableListOf<ReaderBlock>()
        val line = StringBuilder()
        fun flush() {
            val text = line.toString().replace(WHITESPACE, " ").trim()
            if (text.isNotEmpty()) blocks += ReaderBlock.Paragraph(text)
            line.clear()
        }
        NodeTraversor.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                when {
                    node is TextNode -> line.append(node.text())
                    node !is Element -> Unit
                    node.tagName() == "br" -> flush()
                    node.tagName() in HEADINGS -> flush()
                    node.isBlock -> flush()
                }
            }

            override fun tail(node: Node, depth: Int) {
                if (node !is Element) return
                if (node.tagName() in HEADINGS) {
                    val text = line.toString().replace(WHITESPACE, " ").trim()
                    if (text.isNotEmpty()) blocks += ReaderBlock.Heading(text)
                    line.clear()
                } else if (node.isBlock) {
                    flush()
                }
            }
        }, content)
        flush()
        return blocks
    }

    /**
     * [blocks] without the chapter title at the top, which the Reader already shows, and
     * without a long paragraph seen before: pages that hold the text twice, such as a
     * hidden phone copy, would otherwise show it twice. Short lines such as "***" may repeat.
     */
    internal fun withoutRepeats(blocks: List<ReaderBlock>, chapterTitle: String?): List<ReaderBlock> {
        val seen = HashSet<String>()
        return blocks.filterIndexed { i, block ->
            val text = block.text
            when {
                i == 0 && text.equals(chapterTitle, ignoreCase = true) -> false
                text.length < MIN_REPEAT -> true
                else -> seen.add(text)
            }
        }
    }

    /**
     * A link whose text reads as the next or previous chapter, inside the content first,
     * then anywhere on the page, then rel=next/prev, then the [fallback] selector.
     */
    private fun chapterLink(doc: Document, content: Element, latin: Regex, cjk: List<String>, rel: String, fallback: String?): Element? {
        fun matches(a: Element): Boolean {
            val text = a.text().lowercase().trim { it.isWhitespace() || it in ARROWS }
            return text.matches(latin) || cjk.any { text.startsWith(it) }
        }
        return content.select("a[href]").firstOrNull(::matches)
            ?: doc.select("a[href]").firstOrNull(::matches)
            ?: doc.selectFirst("a[rel=$rel][href], link[rel=$rel][href]")
            ?: fallback?.let { doc.selectFirst(it) }
    }

    private const val MIN_TEXT = 500
    private const val MIN_PARAGRAPHS = 5
    private const val MIN_REPEAT = 40
    private const val STRIPPED = "script, style, noscript, iframe, form, button, input, select, textarea, svg, ins.adsbygoogle"
    private const val BLOGGER_REMOVE = ".post-share-buttons, .post-footer, #comments, .sidebar"
    private val CHAPTER_URL = Regex("/chapter-(\\d+)/?(?=[?#]|$)")
    private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
    private val WHITESPACE = Regex("\\s+")
    private const val ARROWS = "‹›«»<>←→"
    private val NEXT_LATIN = Regex("next( (chapter|page|part|episode))?")
    private val PREV_LATIN = Regex("prev(ious)?( (chapter|page|part|episode))?")
    private val NEXT_CJK = listOf("下一章", "下一页", "다음 화", "다음화", "次へ", "次の話")
    private val PREV_CJK = listOf("上一章", "上一页", "이전 화", "이전화", "前へ", "前の話")
}
