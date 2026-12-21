package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ChapterExtractor
import com.arvqa.novelreader.extract.ExtractionResult
import org.jsoup.Jsoup
import java.net.URI

/**
 * A page as the hidden WebView rendered it: the address it ended on, its HTML, and the
 * main frame's HTTP [status] (0 when there was no answer). [retryAfter] is the server's
 * Retry-After in seconds.
 */
class Page(val url: String, val html: String, val status: Int = 200, val retryAfter: Int? = null)

/**
 * Why a chapter isn't saved. [retry] failures may pass on another try; [pause] failures
 * need the reader, so the download stops and asks, and nothing tries to get around them.
 */
enum class ChapterError(val retry: Boolean = false, val pause: Boolean = false) {
    Network(retry = true),
    Server(retry = true),
    RateLimited(retry = true),
    NotFound,
    Forbidden(pause = true),
    SignIn(pause = true),
    Captcha(pause = true),
    OffSite,
    WrongChapter,
    NoText,
    Short,
    MissingFile,
    Corrupted,
}

sealed interface Fetched {
    /** [parts] are the addresses of the further pages of a chapter split over pages. */
    class Ok(val chapter: Chapter, val parts: List<String>) : Fetched
    class Failed(val error: ChapterError, val retryAfter: Int? = null) : Fetched
}

/** What stops [page], asked for at [requested], from being read at all, or null. */
internal fun problemOf(page: Page, requested: String): ChapterError? = when {
    page.status == 0 -> ChapterError.Network
    isChallenge(page.html) -> ChapterError.Captcha
    page.status == 401 || page.status == 403 -> ChapterError.Forbidden
    page.status == 429 -> ChapterError.RateLimited
    page.status >= 500 -> ChapterError.Server
    page.status >= 400 -> ChapterError.NotFound
    hostOf(page.url) != hostOf(requested) -> ChapterError.OffSite
    else -> null
}

internal fun hostOf(url: String): String? = runCatching { URI(url).host?.lowercase()?.removePrefix("www.") }.getOrNull()

/** Whether [html] is a check that the visitor is human, such as Cloudflare's, in place of the page. */
internal fun isChallenge(html: String): Boolean {
    val doc = Jsoup.parse(html)
    return CHALLENGE_TITLE.containsMatchIn(doc.title()) || doc.selectFirst(CHALLENGE) != null
}

private val CHALLENGE_TITLE = Regex("just a moment|attention required|verify (that )?you are (a )?human|security check", RegexOption.IGNORE_CASE)
private const val CHALLENGE = "#challenge-form, #challenge-running, .cf-turnstile, .g-recaptcha, .h-captcha, iframe[src*=captcha]"
private const val MAX_PARTS = 10
private val NUMBER = Regex("\\d+")
private val PART_SUFFIX = Regex("[/_-](page[/=_-]?)?\\d+")

/**
 * Loads a chapter and checks it: the one way a chapter is read, for a feasibility sample
 * and for a download alike. [load] renders a page; [selectorFor] is the reader's own
 * Reader rule for a page's site, if any.
 */
class ChapterFetcher(private val load: (String) -> Page, private val selectorFor: (String) -> String?) {

    /**
     * The chapter at [url], or why it can't be saved. [listTitle] is its name in the
     * chapter list, and [isChapter] says whether an address is in that list: a Next link
     * that is not, and continues this address, is a further page of the same chapter.
     */
    fun fetch(url: String, listTitle: String?, isChapter: (String) -> Boolean): Fetched {
        val first = when (val read = read(url)) {
            is Fetched.Failed -> return read
            is Fetched.Ok -> read.chapter
        }
        val landed = normalizeUrl(first.url)
        if (landed != url && (isChapter(landed) || URI(landed).path == "/") || !sameChapter(listTitle, first.chapterTitle)) {
            return Fetched.Failed(ChapterError.WrongChapter)
        }
        var blocks = first.blocks
        var next = first.nextUrl
        val parts = ArrayList<String>()
        while (next != null && parts.size < MAX_PARTS && isContinuation(url, normalizeUrl(next), isChapter) && normalizeUrl(next) !in parts) {
            val part = when (val read = read(next, part = true)) {
                is Fetched.Failed -> return read
                is Fetched.Ok -> read.chapter
            }
            parts += normalizeUrl(next)
            blocks = blocks + part.blocks
            next = part.nextUrl
        }
        return Fetched.Ok(first.copy(url = url, blocks = blocks, nextUrl = next), parts)
    }

    /** One page's text. A [part] of a chapter split over pages may be short, as its last page often is. */
    private fun read(url: String, part: Boolean = false): Fetched {
        val page = load(url)
        problemOf(page, url)?.let { return Fetched.Failed(it, page.retryAfter) }
        val result = ChapterExtractor.extract(page.html, page.url, selectorFor(page.url))
        return when {
            result is ExtractionResult.Success -> Fetched.Ok(result.chapter, emptyList())
            result is ExtractionResult.LowConfidence && part -> Fetched.Ok(result.chapter, emptyList())
            // A page that asks for a password where the chapter should be is a sign-in page.
            else -> Fetched.Failed(
                when {
                    Jsoup.parse(page.html).selectFirst("input[type=password]") != null -> ChapterError.SignIn
                    result is ExtractionResult.LowConfidence -> ChapterError.Short
                    else -> ChapterError.NoText
                },
            )
        }
    }
}

/** False when the list and the page name different chapter numbers, as after a redirect to the latest chapter. */
internal fun sameChapter(listTitle: String?, pageTitle: String?): Boolean {
    fun numbers(text: String?) = NUMBER.findAll(text.orEmpty()).map { it.value.trimStart('0') }.toSet()
    val wanted = numbers(listTitle)
    val found = numbers(pageTitle)
    return wanted.isEmpty() || found.isEmpty() || wanted.any { it in found }
}

/** Whether [next] is a further page of the chapter at [url]: the same address plus a page number, and not a listed chapter. */
internal fun isContinuation(url: String, next: String, isChapter: (String) -> Boolean): Boolean {
    if (next == url || isChapter(next) || hostOf(next) != hostOf(url)) return false
    fun stem(u: String) = u.substringAfter("://").removeSuffix("/").removeSuffix(".html").removeSuffix(".htm")
    val rest = stem(next).removePrefix(stem(url).substringBefore('?'))
    return rest != stem(next) && (PART_SUFFIX.matches(rest) || Regex("\\?(.*&)?page=\\d+").matches(rest))
}
