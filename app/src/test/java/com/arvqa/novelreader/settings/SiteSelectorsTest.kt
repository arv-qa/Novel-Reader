package com.arvqa.novelreader.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SiteSelectorsTest {

    @Test
    fun selectorsWithEqualsSignsSurviveSavingAndReading() {
        val selectors = mapOf("wtr-lab.com" to "div[id^=\"chapter-\"] div.chapter-body", "novels.example" to "#content")
        assertEquals(selectors, parseSiteSelectors(formatSiteSelectors(selectors)))
    }

    @Test
    fun unreadableLinesAreSkipped() {
        assertEquals(mapOf("a.example" to "#text"), parseSiteSelectors("a.example=#text\nb.example=\n=#x\n\njunk"))
    }
}
