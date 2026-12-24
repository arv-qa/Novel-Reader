package com.arvqa.novelreader.books

import java.io.ByteArrayInputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.DocumentType
import org.jsoup.nodes.Element
import org.jsoup.nodes.Entities
import org.jsoup.nodes.ProcessingInstruction
import org.jsoup.parser.Parser

/**
 * A book's page, HTML or SVG, without anything that runs or that loads another page inside
 * it: scripts, event handlers, script links and frames. Books come from anywhere and
 * Readium leaves JavaScript on, for its own use. [xml] is false for the older HTML pages
 * that are not well-formed XML.
 */
internal fun withoutScripts(page: ByteArray, xml: Boolean): ByteArray {
    // Without a charset, jsoup takes it from the page itself and falls back to UTF-8.
    val document = Jsoup.parse(ByteArrayInputStream(page), null, "", if (xml) Parser.xmlParser() else Parser.htmlParser())
    // A doctype can add handlers to every tag, and XHTML shows the same without one.
    if (xml) document.childNodes().filterIsInstance<DocumentType>().forEach { it.remove() }
    // An XSLT style sheet can write scripts into the page.
    document.childNodes().filter { it is ProcessingInstruction && it.target() == "xml-stylesheet" && !it.data().contains("text/css") }
        .forEach { it.remove() }
    document.allElements.toList().forEach { element ->
        when (localName(element.tagName())) {
            "script", "iframe", "frame", "embed" -> element.remove()
            // Its content is what shows when the object can't, usually a picture.
            "object" -> element.unwrap()
            "meta" -> if (element.attr("http-equiv").trim().equals("refresh", ignoreCase = true)) element.remove()
            else -> Unit
        }
        dropScriptAttributes(element)
    }
    document.outputSettings().prettyPrint(false).escapeMode(Entities.EscapeMode.xhtml)
    document.charset(Charsets.UTF_8)
    return document.outerHtml().toByteArray()
}

private fun dropScriptAttributes(element: Element) {
    val unsafe = element.attributes().asList().filter { attribute ->
        val name = localName(attribute.key)
        name.startsWith("on") || (name in ADDRESSES && SPACES.replace(attribute.value, "").contains("javascript:", ignoreCase = true))
    }
    unsafe.forEach { element.removeAttr(it.key) }
}

/** The name without its namespace prefix, as `svg:script` runs like `script`. */
private fun localName(name: String): String = name.substringAfterLast(':').lowercase()

/** Attributes that hold an address, and those that SVG animations use to change one. */
private val ADDRESSES = setOf("href", "src", "action", "formaction", "data", "to", "from", "by", "values")

/** Browsers skip these inside an address, so `java&#10;script:` is one too. */
private val SPACES = Regex("[\\s\\p{Cntrl}]+")
