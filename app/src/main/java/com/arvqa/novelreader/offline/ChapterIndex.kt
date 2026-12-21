package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.normalizeUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI

/** A chapter in a novel's chapter list. [offSite] ones are on another site and are never downloaded. */
data class ChapterLink(val url: String, val title: String, val offSite: Boolean = false)

/** One page of a chapter list. [duplicates] and [invalid] count links left out of [chapters]. */
class IndexPage(val chapters: List<ChapterLink>, val nextPage: String?, val duplicates: Int, val invalid: Int, val inferred: Int = 0)

/** Why reading a chapter list stopped before its last page, so the list may be incomplete. */
enum class IndexStop { PageLimit, TimeLimit, Loop, PageFailed }

/**
 * A novel's chapter list as found: [chapters] in reading order over [pages] index pages.
 * These are discovered links, not chapters known to download. [problem] is why the first
 * page couldn't be read at all. [inferred] of them are not links on the page but worked
 * out from the chapter numbering and the page's own count of chapters.
 */
class Discovered(
    val chapters: List<ChapterLink>,
    val pages: Int,
    val stop: IndexStop?,
    val duplicates: Int,
    val invalid: Int,
    val problem: ChapterError?,
    val inferred: Int = 0,
)

const val MAX_INDEX_PAGES = 100
private const val MAX_INDEX_MILLIS = 5 * 60 * 1000L
private const val MIN_CHAPTERS = 3

/**
 * Reads the chapter list at [indexUrl], following its Next links for at most [maxPages]
 * pages and five minutes, and never loading a page twice. [load] renders a page.
 */
fun discover(
    indexUrl: String,
    load: (String) -> Page,
    now: () -> Long = System::currentTimeMillis,
    maxPages: Int = MAX_INDEX_PAGES,
): Discovered {
    val started = now()
    val visited = HashSet<String>()
    val chapters = LinkedHashMap<String, ChapterLink>()
    var duplicates = 0
    var invalid = 0
    var inferred = 0
    var stop: IndexStop? = null
    var next: String? = indexUrl
    while (next != null) {
        stop = when {
            visited.size == maxPages -> IndexStop.PageLimit
            now() - started > MAX_INDEX_MILLIS -> IndexStop.TimeLimit
            !visited.add(normalizeUrl(next)) -> IndexStop.Loop
            else -> null
        }
        if (stop != null) break
        val page = load(next)
        val problem = problemOf(page, next)
        if (problem != null) {
            if (visited.size == 1) return Discovered(emptyList(), 0, null, 0, 0, problem)
            visited.remove(normalizeUrl(next))
            stop = IndexStop.PageFailed
            break
        }
        val read = ChapterIndex.read(page.html, page.url)
        duplicates += read.duplicates + read.chapters.count { it.url in chapters }
        invalid += read.invalid
        inferred += read.inferred
        read.chapters.forEach { chapters.putIfAbsent(it.url, it) }
        next = read.nextPage
    }
    val ordered = chapters.values.toList().let { if (newestFirst(it)) it.reversed() else it }
    return Discovered(ordered, visited.size, stop, duplicates, invalid, null, inferred)
}

/** Whether the list counts down, as on sites that show the latest chapter first. */
private fun newestFirst(chapters: List<ChapterLink>): Boolean {
    val numbers = chapters.mapNotNull { NUMBER.find(it.title)?.value?.toLongOrNull() }
    val steps = numbers.zipWithNext()
    return steps.count { (a, b) -> b < a } > steps.count { (a, b) -> b > a }
}

private val NUMBER = Regex("\\d+")
private val CHAPTER_TEXT = Regex("\\d|chapter|episode|prologue|epilogue|第.{1,8}[章话話回节節]|序章|番外", RegexOption.IGNORE_CASE)
private val NEXT_TEXT = Regex("next( page)?|older( posts?)?|下一[页頁]|次へ|다음")
private val NEXT_ARROWS = setOf("›", "»", ">", ">>", "→")
private const val ARROWS = "‹›«»<>←→ "
private val PAGE_NUMBER = Regex("([?&]page=|/page/)(\\d+)")
private val NUMBERED = Regex("(.*\\D)(\\d+)(/?)")
private val CHAPTER_ADDRESS = Regex("chapter|episode", RegexOption.IGNORE_CASE)
// "897 chapters" or "Chapters: 598", with or without the space: page text often runs labels and numbers together.
private val CHAPTER_COUNT = Regex("(\\d[\\d,]*)\\s*chapters|chapters\\s*[:：]?\\s*(\\d[\\d,]*)", RegexOption.IGNORE_CASE)
private const val MAX_INFERRED = 10_000
private val CONTENTS_TEXT = Regex("table of contents|chapter list|all chapters|目录|目錄|目次", RegexOption.IGNORE_CASE)
private val CONTENTS_ADDRESS = Regex("/(catalog|toc|chapters)/?$", RegexOption.IGNORE_CASE)

object ChapterIndex {

    /**
     * The chapter links on a chapter-list page, in the page's order. They are the largest
     * group of links to one place on this site (addresses alike but for their numbers and
     * last part) whose text reads like a chapter. Links to this group that sit between its
     * first and last chapter are kept whatever their text, so a Prologue stays in. A link
     * there to another site that reads like a chapter is kept as off-site.
     *
     * Some sites show only the first chapters, or just a Start reading button, and draw
     * the rest with script. When the page has no next page, [numbered] fills in the rest.
     * Others keep the list on a page of its own, which is given as the next page.
     */
    fun read(html: String, url: String): IndexPage {
        val doc = Jsoup.parse(html, url)
        val here = normalizeUrl(url)
        val page = listed(doc, here)
        if (page.nextPage != null) return page
        // A novel's page with no list of its own often links to one, which is read as its next page.
        if (page.chapters.isEmpty()) contentsLink(doc, here)?.let { return IndexPage(emptyList(), it, 0, 0) }
        val all = numbered(doc, here, page.chapters) ?: return page
        return IndexPage(all, null, page.duplicates, page.invalid, inferred = all.size - page.chapters.size)
    }

    /**
     * Chapters 1 to the page's own count of chapters, when the addresses on the page
     * differ only by a number that counts up from 1 without a gap: [listed], or with
     * none listed, the links to an address that says chapter. The chapters that aren't
     * on the page are named by their number. Null when the page doesn't fit.
     */
    private fun numbered(doc: Document, here: String, listed: List<ChapterLink>): List<ChapterLink>? {
        if (listed.any { it.offSite }) return null
        val known = listed.ifEmpty {
            doc.select("a[href]").map { normalizeUrl(it.absUrl("href")) }.distinct()
                .filter { hostOf(it) == hostOf(here) && CHAPTER_ADDRESS.containsMatchIn(it) && NUMBERED.matches(it) }
                .map { ChapterLink(it, "") }
        }
        // Each address as what comes before its last number, the number, and what comes after.
        val parts = known.map { NUMBERED.matchEntire(it.url)?.groupValues ?: return null }
        val (_, stem, _, end) = parts.firstOrNull() ?: return null
        if (parts.any { it[1] != stem || it[3] != end }) return null
        val titles = parts.zip(known).associate { (part, link) -> part[2].toIntOrNull() to link.title }
        if (titles.keys != (1..known.size).toSet()) return null
        val count = CHAPTER_COUNT.findAll(doc.text())
            .mapNotNull { (it.groupValues[1] + it.groupValues[2]).replace(",", "").toIntOrNull() }
            .firstOrNull { it > known.size && it <= MAX_INFERRED } ?: return null
        return (1..count).map { n -> ChapterLink("$stem$n$end", titles[n]?.ifEmpty { null } ?: "Chapter $n") }
    }

    /** The link to the novel's table of contents on a page of its own, by what the link says or where it leads. */
    private fun contentsLink(doc: Document, here: String): String? =
        doc.select("a[href]").filter { it.absUrl("href").startsWith("http") }
            .map { it.text() to normalizeUrl(it.absUrl("href")) }
            .firstOrNull { (text, url) ->
                hostOf(url) == hostOf(here) && url != here && (CONTENTS_TEXT.containsMatchIn(text) || CONTENTS_ADDRESS.containsMatchIn(url))
            }?.second

    private fun listed(doc: Document, here: String): IndexPage {
        val links = doc.select("a[href]").mapNotNull { a ->
            val href = a.attr("href").trim()
            val title = a.text().trim().ifEmpty { a.attr("title").trim() }
            if (href.startsWith("#") || title.isEmpty()) return@mapNotNull null
            val abs = a.absUrl("href")
            val valid = abs.startsWith("http://") || abs.startsWith("https://")
            Link(if (valid) normalizeUrl(abs) else href, title, valid, CHAPTER_TEXT.containsMatchIn(title))
        }
        val host = hostOf(here)
        val onSite = links.filter { it.valid && hostOf(it.url) == host && it.url != here }
        val shape = onSite.filter { it.likely }.distinctBy { it.url }.groupingBy { shapeOf(it.url) }.eachCount()
            .maxByOrNull { it.value }?.takeIf { it.value >= MIN_CHAPTERS }?.key
            ?: return IndexPage(emptyList(), nextPage(doc, here), 0, 0)
        fun inList(link: Link) = link.valid && hostOf(link.url) == host && link.url != here && shapeOf(link.url) == shape
        val first = links.indexOfFirst { inList(it) && it.likely }
        val last = links.indexOfLast { inList(it) && it.likely }
        val region = links.subList(first, last + 1)

        val listed = region.filter { inList(it) || (it.valid && it.likely && hostOf(it.url) != host) }
        // A chapter linked twice keeps its later place: the first is often a "Latest chapter" button above the list.
        val chapters = listed.asReversed().distinctBy { it.url }.asReversed()
            .map { ChapterLink(it.url, it.title, offSite = hostOf(it.url) != host) }
        return IndexPage(chapters, nextPage(doc, here), listed.size - chapters.size, region.count { !it.valid && it.likely })
    }

    private class Link(val url: String, val title: String, val valid: Boolean, val likely: Boolean)

    /** The site and folder of [url] with numbers blanked, so chapter 1 and chapter 250 look alike. */
    private fun shapeOf(url: String): String {
        val uri = URI(url)
        val folder = uri.rawPath.orEmpty().removeSuffix("/").substringBeforeLast('/', "")
        return uri.host + folder.replace(NUMBER, "#")
    }

    /** The next page of the list: rel=next, a link that says Next, or this address with the next page number. */
    private fun nextPage(doc: Document, here: String): String? {
        val host = hostOf(here)
        val anchors = doc.select("a[href]").filter { it.absUrl("href").startsWith("http") }
            .map { it to normalizeUrl(it.absUrl("href")) }
            .filter { (_, url) -> hostOf(url) == host && url != here }
        val page = PAGE_NUMBER.find(here)?.groupValues?.get(2)?.toIntOrNull() ?: 1
        fun withoutPage(url: String) = url.replace(PAGE_NUMBER, "").removeSuffix("/")
        return doc.selectFirst("a[rel=next][href], link[rel=next][href]")?.absUrl("href")?.ifBlank { null }?.let(::normalizeUrl)
            ?.takeIf { it != here }
            ?: anchors.firstOrNull { (a, _) -> a.text().trim() in NEXT_ARROWS || NEXT_TEXT.matches(a.text().lowercase().trim { it in ARROWS }) }?.second
            ?: anchors.firstOrNull { (_, url) ->
                PAGE_NUMBER.find(url)?.groupValues?.get(2)?.toIntOrNull() == page + 1 && withoutPage(url) == withoutPage(here)
            }?.second
    }
}
