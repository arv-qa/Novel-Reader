package com.arvqa.novelreader.reader

import org.json.JSONObject

/**
 * Keeps the reader's place when they switch between the web page and Reader Mode:
 * the text at the top of the page picks the Reader paragraph, and the Reader paragraph
 * is scrolled to the top of the page when Reader Mode closes.
 */

/** Characters of a paragraph that are enough to find it again. */
private const val KEY_LENGTH = 40

/**
 * Script returning the text at the top of the page, or "" when the page is still near
 * its top, so Reader Mode keeps its saved place. It reads the text under a few points
 * below the top edge: the paragraph there, or just the line in pages that split their
 * paragraphs with line breaks.
 */
const val TEXT_AT_TOP_SCRIPT = """(function() {
  if (window.scrollY < 50) return '';
  var x = window.innerWidth / 2;
  for (var y = 8; y < window.innerHeight / 2; y += 16) {
    var range = document.caretRangeFromPoint(x, y);
    var node = range && range.startContainer;
    if (!node || node.nodeType !== 3) continue;
    // The whole paragraph when the text sits in one, as links and italics cut it into pieces.
    var el = node.parentElement;
    while (el && el !== document.body && getComputedStyle(el).display === 'inline') el = el.parentElement;
    var whole = el && el.textContent.length < 2000 && !el.querySelector('br') ? el.textContent : node.data;
    var text = whole.replace(/\s+/g, ' ').trim();
    if (text.length >= 20) return text.substring(0, 200);
  }
  return '';
})()"""

/** [text] with every run of white space, no-break spaces included, as one space. */
internal fun squash(text: String): String = text.replace(SPACES, " ").trim()

private val SPACES = Regex("[\\s\\u00a0]+")

/**
 * The block of [blocks] that holds [pageText], the text at the top of the web page, or
 * null when none does. Page text can be a piece of a paragraph, cut by a link or italics.
 */
internal fun blockAt(blocks: List<String>, pageText: String): Int? {
    val key = squash(pageText).take(KEY_LENGTH)
    if (key.length < 20) return null
    return blocks.indexOfFirst { squash(it).contains(key) }.takeIf { it >= 0 }
}

/**
 * Script that scrolls the page so the visible text starting like [paragraph] is at the
 * top. Hidden copies of the text, such as a phone layout's, are passed over.
 */
fun scrollToTextScript(paragraph: String): String {
    val key = JSONObject.quote(squash(paragraph).take(30))
    return """(function(key) {
  if (key.length < 10) return;
  var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  for (var node = walker.nextNode(); node; node = walker.nextNode()) {
    var text = node.data.replace(/\s+/g, ' ').trim();
    if (text.length < 10) continue;
    if (text.indexOf(key) < 0 && key.indexOf(text.substring(0, 30)) !== 0) continue;
    var el = node.parentElement;
    if (!el || el.getClientRects().length === 0) continue;
    el.scrollIntoView({block: 'start'});
    return;
  }
})($key)"""
}
