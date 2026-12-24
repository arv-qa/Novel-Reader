package com.arvqa.novelreader.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

class AppFolderTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val from by lazy { File(temp.root, "downloads") }
    private val to by lazy { File(temp.root, "app/Chapters/Novels") }

    private fun write(dir: File, name: String, text: String) = File(dir, name).apply { parentFile!!.mkdirs() }.writeText(text)

    @Test
    fun movesEveryFileAndThenLeavesTheNewFolderAlone() {
        write(from, "a.txt", "one")
        write(from, "quarantine/b.txt", "two")
        assertEquals(to, moveFolder(from, to))
        assertEquals("one", File(to, "a.txt").readText())
        assertEquals("two", File(to, "quarantine/b.txt").readText())
        assertEquals(listOf("app"), temp.root.list()!!.toList())

        write(to, "a.txt", "newer")
        assertEquals(to, moveFolder(from, to))
        assertEquals("newer", File(to, "a.txt").readText())
    }

    @Test
    fun startsAgainAfterStoppingHalfway() {
        write(from, "a.txt", "whole")
        write(to, "a.txt", "wh")
        assertEquals(to, moveFolder(from, to))
        assertEquals("whole", File(to, "a.txt").readText())
    }

    @Test
    fun aFolderWhoseMoveWasDoneButNotDeletedIsNotMovedAgain() {
        write(File(temp.root, "downloads.moved"), "a.txt", "old")
        write(to, "a.txt", "new")
        assertEquals(to, moveFolder(from, to))
        assertEquals("new", File(to, "a.txt").readText())
        assertFalse(File(temp.root, "downloads.moved").exists())
    }

    @Test
    fun keepsTheOldFolderWhenItCantBeMoved() {
        write(from, "a.txt", "one")
        write(temp.root, "app", "a file where the folder should go")
        assertEquals(from, moveFolder(from, to))
        assertEquals("one", File(from, "a.txt").readText())
    }

    @Test
    fun keepsTheLastBackupOfEachOfTheLastThreeDays() {
        val names = listOf(20 to 9, 21 to 9, 21 to 18, 23 to 7, 24 to 8, 24 to 12).map { (day, hour) -> backupName(LocalDateTime.of(2026, 12, day, hour, 5)) }
        assertEquals("NovelReader-backup-2026-12-24-120500.json", names.last())
        val outdated = outdated(names + "holiday.json")
        assertEquals(setOf(names[0], names[1], names[4]), outdated)
        assertTrue(isBackupName(names[2]))
        assertFalse(isBackupName("holiday.json"))
    }
}
