package com.arvqa.novelreader.books

import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content

/** Android's speech engines refuse longer pieces. */
private const val MAX_SPOKEN = 3900

/** A chapter file of a book for read aloud: its text, and where in the book each of its blocks is. */
class Spoken(val chapter: Chapter, val places: List<Locator>)

/** Stands for a chapter file, by its number in the book, where a web chapter has its address. */
fun spokenUrl(bookId: Long, file: Int) = "book:$bookId/$file"

/** The text of the chapter file at [file] in [book], or null when it has none. */
@OptIn(ExperimentalReadiumApi::class)
suspend fun spokenText(book: Publication, bookId: Long, file: Int, title: String?): Spoken? = withContext(Dispatchers.Default) {
    val start = book.readingOrder.getOrNull(file)?.let(book::locatorFromLink) ?: return@withContext null
    val blocks = mutableListOf<ReaderBlock>()
    val places = mutableListOf<Locator>()
    val elements = book.content(start)?.iterator() ?: return@withContext null
    while (elements.hasNext()) {
        val element = elements.next()
        // The content goes on into the next chapter.
        if (!element.locator.href.isEquivalent(start.href)) break
        val text = (element as? Content.TextElement)?.text?.trim().orEmpty()
        if (text.isEmpty()) continue
        pieces(text, MAX_SPOKEN).forEach {
            blocks += ReaderBlock.Paragraph(it)
            places += element.locator
        }
    }
    if (blocks.isEmpty()) return@withContext null
    Spoken(Chapter(spokenUrl(bookId, file), book.metadata.title, title, blocks, prevUrl = null, nextUrl = null), places)
}

/** [text] cut at spaces into pieces of at most [max] characters. */
internal fun pieces(text: String, max: Int): List<String> {
    val cut = mutableListOf<String>()
    var rest = text
    while (rest.length > max) {
        val at = rest.lastIndexOf(' ', max).takeIf { it > 0 } ?: max
        cut += rest.take(at)
        rest = rest.drop(at).trimStart()
    }
    return cut + rest
}

/**
 * Which of [texts] to start reading at: the one with the text at the top of the page,
 * [visible], nearest to [progress] through the chapter when several have it.
 */
internal fun startOf(texts: List<String>, visible: String?, progress: Double): Int {
    val near = progress * texts.size
    val top = visible.orEmpty().replace(Regex("\\s+"), " ").trim().take(80)
    val found = if (top.isEmpty()) emptyList() else texts.indices.filter { top in texts[it] || top.startsWith(texts[it]) }
    return found.minByOrNull { abs(it - near) } ?: near.toInt().coerceIn(texts.indices)
}
