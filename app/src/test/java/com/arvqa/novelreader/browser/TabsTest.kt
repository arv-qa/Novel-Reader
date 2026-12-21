package com.arvqa.novelreader.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class TabsTest {
    @Test
    fun openedTabsAppendAndSelectOnlyWhenAsked() {
        val tabs = Tabs("a")
        tabs.open("b", select = false)
        tabs.open("c", select = true)
        assertEquals(listOf("a", "b", "c"), tabs.all.toList())
        assertEquals("c", tabs.selected)
        assertEquals(listOf("c", "a", "b"), tabs.recent)
    }

    @Test
    fun closingTheSelectedTabReturnsToTheOneShownBefore() {
        val tabs = Tabs("a")
        tabs.open("b", select = true)
        tabs.open("c", select = true)
        tabs.select("a")
        tabs.close("a")
        assertEquals("c", tabs.selected)
        assertEquals(listOf("b", "c"), tabs.all.toList())
    }

    @Test
    fun closingAnotherTabKeepsTheSelection() {
        val tabs = Tabs("a")
        tabs.open("b", select = true)
        tabs.close("a")
        assertEquals("b", tabs.selected)
        assertEquals(listOf("b"), tabs.recent)
    }

    @Test(expected = IllegalArgumentException::class)
    fun theLastTabCannotBeClosed() {
        Tabs("a").close("a")
    }
}
