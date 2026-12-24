package com.arvqa.novelreader.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookMarkupTest {
    private fun clean(body: String, xml: Boolean = true) =
        withoutScripts("""<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>T</title></head><body>$body</body></html>""".toByteArray(), xml)
            .decodeToString()

    @Test
    fun keepsAnOrdinaryPageAsItIs() {
        val body = """<h1 id="c1">One</h1><p class="x">It’s <em>fine</em>.<br /><img src="a.jpg" alt="javascript: a guide" /></p><a id="n"></a>"""
        assertTrue(clean(body).contains(body))
    }

    @Test
    fun removesScriptsWhateverTheirPrefixOrCase() {
        for (script in listOf("<script>bad()</script>", "<SCRIPT src=\"bad.js\"/>", "<svg:script>bad()</svg:script>")) {
            assertEquals(clean("<p>a</p>"), clean("<p>a</p>$script"))
        }
    }

    @Test
    fun removesHandlersAndScriptLinks() {
        for (attribute in listOf("onclick=\"bad()\"", "href=\"javascript:bad()\"", "xlink:href=\" java&#10;script:bad()\"", "to=\"JavaScript:bad()\"")) {
            assertFalse(attribute, clean("<a $attribute>x</a>").contains("bad"))
        }
    }

    @Test
    fun removesFramesAndRefreshesAndKeepsWhatAnObjectFallsBackTo() {
        val page = clean("""<iframe src="data:text/html,bad"/><meta http-equiv="refresh" content="0;url=bad"/><object data="bad"><img src="ok.png"/></object>""")
        assertFalse(page.contains("bad"))
        assertTrue(page.contains("""<img src="ok.png" />"""))
    }

    @Test
    fun removesStyleSheetsThatCanWriteScripts() {
        val page = withoutScripts("""<?xml-stylesheet type="text/xsl" href="bad.xsl"?><html><body/></html>""".toByteArray(), xml = true)
        assertFalse(page.decodeToString().contains("bad"))
    }

    @Test
    fun removesHandlersAddedByTheDoctype() {
        val page = withoutScripts("""<!DOCTYPE html [<!ATTLIST body onload CDATA "bad()">]><html><body>&nbsp;ok</body></html>""".toByteArray(), xml = true)
        assertEquals("<html><body>&#xa0;ok</body></html>", page.decodeToString().substringAfter("?>"))
    }

    @Test
    fun readsOtherCharsetsAndLooseHtml() {
        val page = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><html><body><p>Глава</p></body></html>".toByteArray(charset("windows-1251"))
        assertTrue(withoutScripts(page, xml = true).decodeToString().contains("Глава"))
        assertTrue(clean("<p>one<p>two<script>bad()</script>", xml = false).let { it.contains("two") && !it.contains("bad") })
    }

    @Test
    fun knowsMarkupByItsStart() {
        assertTrue(startsLikeMarkup("\uFEFF \n<html/>".toByteArray()))
        assertTrue(startsLikeMarkup("<html/>".toByteArray(Charsets.UTF_16)))
        assertFalse(startsLikeMarkup(byteArrayOf(0x89.toByte(), 'P'.code.toByte())))
        assertFalse(startsLikeMarkup(ByteArray(0)))
    }
}
