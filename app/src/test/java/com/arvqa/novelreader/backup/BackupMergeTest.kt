package com.arvqa.novelreader.backup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupMergeTest {

    @Test
    fun aRowMissingHereIsRestored() {
        assertTrue(isNewer(here = null, backup = 1_000))
    }

    @Test
    fun theNewerCopyWins() {
        assertTrue(isNewer(here = 1_000, backup = 2_000))
        assertFalse(isNewer(here = 2_000, backup = 1_000))
        assertFalse(isNewer(here = 2_000, backup = 2_000))
    }
}
