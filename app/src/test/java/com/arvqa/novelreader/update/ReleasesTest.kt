package com.arvqa.novelreader.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasesTest {

    @Test
    fun comparesVersionsByNumberNotText() {
        assertTrue(isNewer("v1.0.1", "1.0.0"))
        assertTrue(isNewer("v1.0.10", "1.0.9"))
        assertTrue(isNewer("v2.0", "1.9.9"))
        assertFalse(isNewer("v1.0.0", "1.0.0"))
        assertFalse(isNewer("v1.0", "1.0.0"))
        assertFalse(isNewer("v1.0.0", "1.0.1"))
    }

    @Test
    fun turnsGitHubNotesIntoPlainText() {
        val markdown = """
            ## What's Changed
            * Fix the black screen in dark mode by @arv-qa in https://github.com/arv-qa/Novel-Reader/pull/20
            - **Update checker**

            **Full Changelog**: https://github.com/arv-qa/Novel-Reader/compare/v1.0.0...v1.0.1
        """.trimIndent()
        assertEquals(
            "What's Changed\n• Fix the black screen in dark mode\n• Update checker",
            plainNotes(markdown),
        )
    }
}
