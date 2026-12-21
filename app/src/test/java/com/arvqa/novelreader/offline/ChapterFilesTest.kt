package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The crash and corruption cases of the version 5 requirements REQ-C01 and REQ-C02. */
class ChapterFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dao = FakeOfflineDao()
    private val files by lazy { ChapterFiles(folder.root, dao) }
    private val day = 24 * 60 * 60 * 1000L

    private fun url(n: Int) = "https://novels.example/lantern/chapter-$n"

    private fun row(n: Int, state: ChapterState, attempts: Int = 0) =
        dao.add(OfflineChapter(novelId = 1, url = url(n), listOrder = n, title = "Chapter $n", state = state, attempts = attempts))

    private fun chapter(n: Int) = Chapter(
        url = url(n),
        novelTitle = "The Lantern Archive",
        chapterTitle = "Chapter $n",
        blocks = listOf(ReaderBlock.Paragraph("Eli walked on. The lanterns thinned.")),
        prevUrl = null,
        nextUrl = null,
    )

    private fun state(n: Int) = dao.chapter(url(n))!!.state

    /** The files in the folder that are saved chapters, as opposed to temporary or quarantined ones. */
    private fun saved(): List<File> = folder.root.listFiles()!!.filter { it.isFile && it.name.endsWith(".txt") }

    private fun quarantined(): List<File> = File(folder.root, "quarantine").listFiles().orEmpty().toList()

    @Test
    fun aSavedChapterIsVerifiedAndOpens() {
        val saved = files.save(row(1, ChapterState.Validating), chapter(1), now = 5)
        assertEquals(ChapterState.Verified, saved.state)
        assertEquals(saved.bytes, saved().single().length())
        assertEquals(5L, saved.verifiedAt)
        assertEquals(chapter(1), files.open(url(1)))
        // The same chapter reached by another form of its address.
        assertEquals(chapter(1), files.open("http://novels.example/lantern/chapter-1?utm_source=x#top"))
    }

    @Test
    fun aChapterThatIsNotVerifiedDoesNotOpen() {
        row(1, ChapterState.Pending)
        assertNull(files.open(url(1)))
        assertNull(files.open(url(2)))
    }

    @Test // TC-C02-01
    fun aCrashBeforeTheTemporaryFileIsFinishedLeavesTheChapterUnverified() {
        row(1, ChapterState.Validating)
        folder.newFile("half-written.txt.tmp").writeText("novelreader-chapter 1\nhttps://novels.exa")
        files.reconcile(now = 0)
        assertEquals(ChapterState.Pending, state(1))
        assertTrue(folder.root.listFiles()!!.none { it.isFile })
        assertNull(files.open(url(1)))
    }

    @Test // TC-C01-02
    fun aChapterStoppedWhileDownloadingOrValidatingGoesBackToPendingWithItsAttempts() {
        row(1, ChapterState.Downloading, attempts = 2)
        row(2, ChapterState.Validating, attempts = 1)
        files.reconcile(now = 0)
        assertEquals(listOf(ChapterState.Pending, ChapterState.Pending), dao.chapters().map { it.state })
        assertEquals(listOf(2, 1), dao.chapters().map { it.attempts })
    }

    @Test // TC-C02-02
    fun aCrashAfterTheRenameAndBeforeTheRowIsSavedIsRecovered() {
        val row = row(1, ChapterState.Validating)
        dao.failNextUpdate = true
        assertThrows(IOException::class.java) { files.save(row, chapter(1), now = 5) }
        assertEquals(ChapterState.Validating, state(1))
        assertNull(files.open(url(1)))

        files.reconcile(now = 9)
        assertEquals(ChapterState.Verified, state(1))
        assertEquals(chapter(1), files.open(url(1)))
        assertTrue(quarantined().isEmpty())
    }

    @Test
    fun aFinishedFileThatIsNotTheChapterIsQuarantinedNotVerified() {
        val row = row(1, ChapterState.Validating)
        dao.failNextUpdate = true
        assertThrows(IOException::class.java) { files.save(row, chapter(1), now = 5) }
        saved().single().writeText("not a chapter")

        files.reconcile(now = 9)
        assertEquals(ChapterState.Pending, state(1))
        assertTrue(saved().isEmpty())
        assertEquals(1, quarantined().size)
    }

    @Test // TC-C02-03
    fun aDeletedFileIsDetected() {
        files.save(row(1, ChapterState.Validating), chapter(1), now = 5)
        files.save(row(2, ChapterState.Validating), chapter(2), now = 5)
        saved().forEach { it.delete() }

        assertNull(files.open(url(1)))
        assertEquals(ChapterError.MissingFile.name, dao.chapter(url(1))!!.error)
        files.reconcile(now = 9)
        assertEquals(listOf(ChapterState.Failed, ChapterState.Failed), dao.chapters().map { it.state })
        assertEquals(ChapterError.MissingFile.name, dao.chapter(url(2))!!.error)
    }

    @Test // TC-C02-04
    fun changedContentDoesNotOpenAndIsNotVerifiedAgain() {
        files.save(row(1, ChapterState.Validating), chapter(1), now = 5)
        val file = saved().single()
        file.writeText(file.readText().replace("Eli", "Ela"))

        assertNull(files.open(url(1), now = 9))
        assertEquals(ChapterState.Failed, state(1))
        assertEquals(ChapterError.Corrupted.name, dao.chapter(url(1))!!.error)
        files.reconcile(now = 9)
        assertEquals(ChapterState.Failed, state(1))
        assertTrue(saved().isEmpty())
        assertEquals(1, quarantined().size)
    }

    @Test // TC-C02-05
    fun aFailedWriteVerifiesNothingAndLeavesEarlierChaptersAlone() {
        files.save(row(1, ChapterState.Validating), chapter(1), now = 5)
        val row = row(2, ChapterState.Validating)
        // Nothing can be written where the temporary file goes, as when storage is full.
        val hash = MessageDigest.getInstance("SHA-256").digest(url(2).toByteArray()).joinToString("") { "%02x".format(it) }
        folder.newFolder("$hash.txt.tmp")
        assertThrows(IOException::class.java) { files.save(row, chapter(2), now = 6) }

        assertEquals(ChapterState.Validating, state(2))
        assertEquals(1, saved().size)
        assertTrue(folder.root.listFiles()!!.none { it.name.endsWith(".tmp") })
        assertEquals(chapter(1), files.open(url(1)))
    }

    @Test
    fun aFileWithNoRowIsQuarantinedThenRemovedAfterAWeek() {
        folder.newFile("0123.txt").writeText(encodeChapter(chapter(7), 1))
        files.reconcile(now = 10 * day)
        assertTrue(saved().isEmpty())
        assertEquals(listOf("0123.txt"), quarantined().map { it.name })

        files.reconcile(now = 16 * day)
        assertEquals(1, quarantined().size)
        files.reconcile(now = 18 * day)
        assertTrue(quarantined().isEmpty())
    }

    @Test
    fun aFileLeftBesideAChapterThatIsNotVerifiedIsQuarantined() {
        val row = files.save(row(1, ChapterState.Validating), chapter(1), now = 5)
        dao.updateChapter(row.copy(state = ChapterState.Skipped))
        files.reconcile(now = 9)
        assertEquals(ChapterState.Skipped, state(1))
        assertTrue(saved().isEmpty())
    }

    @Test // TC-C01-03, TC-C02-06
    fun reconcilingAgainChangesNothing() {
        files.save(row(1, ChapterState.Validating), chapter(1), now = 5)
        row(2, ChapterState.Downloading, attempts = 1)
        val crashed = row(3, ChapterState.Validating)
        dao.failNextUpdate = true
        assertThrows(IOException::class.java) { files.save(crashed, chapter(3), now = 6) }
        row(4, ChapterState.Failed)
        folder.newFile("left.txt.tmp")
        folder.newFile("orphan.txt")

        files.reconcile(now = 9)
        val rows = dao.chapters()
        val kept = saved().map { it.name }.sorted()
        assertEquals(
            listOf(ChapterState.Verified, ChapterState.Pending, ChapterState.Verified, ChapterState.Failed),
            rows.map { it.state },
        )
        assertEquals(2, kept.size)

        files.reconcile(now = 10)
        files.reconcile(now = 11)
        assertEquals(rows, dao.chapters())
        assertEquals(kept, saved().map { it.name }.sorted())
        assertEquals(listOf("orphan.txt"), quarantined().map { it.name })
    }
}
