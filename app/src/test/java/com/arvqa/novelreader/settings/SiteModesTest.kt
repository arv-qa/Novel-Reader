package com.arvqa.novelreader.settings

import com.arvqa.novelreader.browser.BrowseMode
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteModesTest {

    @Test
    fun siteModesSurviveSavingAndReading() {
        val modes = mapOf("lantern.blogspot.com" to BrowseMode.Reader, "novels.example" to BrowseMode.Normal)
        assertEquals(modes, parseSiteModes(formatSiteModes(modes)))
    }

    @Test
    fun unreadableLinesAreSkipped() {
        assertEquals(
            mapOf("a.example" to BrowseMode.Reader),
            parseSiteModes("a.example=Reader\nb.example=Sideways\n=Normal\n\njunk"),
        )
    }
}
