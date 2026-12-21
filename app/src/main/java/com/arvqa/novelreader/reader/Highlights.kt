package com.arvqa.novelreader.reader

import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/** The highlight colours, by a saved highlight's colour number, and their names for screen readers. */
internal val HIGHLIGHT_COLORS = listOf(Color(0x80FFD54F), Color(0x8081C784), Color(0x80F48FB1))
internal val HIGHLIGHT_NAMES = listOf("yellow", "green", "pink")

/**
 * Where a highlight saved as characters [start] to [end] of block [block], reading [quote],
 * is in the chapter's [texts] now: there if the text still matches, otherwise the nearest
 * block holding [quote], as when the site added a line. Null when the text is gone.
 */
internal fun locateHighlight(block: Int, start: Int, end: Int, quote: String, texts: List<String>): Pair<Int, IntRange>? {
    val text = texts.getOrNull(block)
    if (text != null && start in 0..end && end <= text.length && text.substring(start, end) == quote) {
        return block to (start until end)
    }
    return texts.indices.sortedBy { abs(it - block) }.firstNotNullOfOrNull { i ->
        texts[i].indexOf(quote).takeIf { it >= 0 }?.let { i to (it until it + quote.length) }
    }
}
