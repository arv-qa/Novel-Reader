package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineDao
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The download queue, with the crash cases of the version 5 requirement REQ-C01. */
class DownloaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val site = FakeSite()
    private val dao = FakeOfflineDao()
    private val files by lazy { ChapterFiles(folder.root, dao) }
    private val sleeps = ArrayList<Long>()
    private var free = 10L * 1024 * 1024 * 1024
    private var clock = 0L

    /** A downloader as a newly started app would make it. */
    private fun downloader() = Downloader(dao, files, site.fetcher, freeBytes = { free }, sleep = { sleeps += it }, now = { ++clock })

    /** A novel with chapters 1 to [count] chosen for download, all on the site but for [missing]. */
    private fun novel(count: Int, missing: Set<Int> = emptySet()): Long {
        val novel = dao.add(OfflineNovel(title = "The Lantern Archive", siteDomain = "novels.example", indexUrl = "$SITE/lantern", intent = DownloadIntent.Running, updatedAt = 0))
        for (n in 1..count) {
            dao.add(OfflineChapter(novelId = novel.id, url = chapterUrl(n), listOrder = n, title = "Chapter $n", state = ChapterState.Pending))
            if (n !in missing) site.chapter(chapterUrl(n), "Chapter $n")
        }
        return novel.id
    }

    private fun states() = dao.chapters().groupingBy { it.state }.eachCount()

    private fun row(n: Int) = dao.chapter(chapterUrl(n))!!

    private fun savedFiles() = folder.root.listFiles()!!.count { it.isFile && it.name.endsWith(".txt") }

    @Test
    fun aJobOf1500ChaptersDownloadsEachOnceInOrder() {
        val id = novel(1500)
        downloader().run(id)
        assertEquals(mapOf(ChapterState.Verified to 1500), states())
        assertEquals((1..1500).map(::chapterUrl), site.loads)
        assertEquals(1500, savedFiles())
        assertEquals(DownloadIntent.None, dao.novel(id)!!.intent)
        assertNotNull(files.open(chapterUrl(1500)))
    }

    @Test
    fun aJobOf3000ChaptersCompletes() {
        val id = novel(3000)
        downloader().run(id)
        assertEquals(mapOf(ChapterState.Verified to 3000), states())
        assertEquals(3000, site.loads.size)
    }

    @Test // TC-C01-01, TC-C01-03
    fun beingStoppedAtChapter500LosesNothingAndRepeatsNothing() {
        val id = novel(1500)
        val load = site.load
        var kill = true
        val dying = ChapterFetcher({ url -> if (kill && url == chapterUrl(500)) throw Killed() else load(url) }) { null }
        assertThrows(Killed::class.java) { Downloader(dao, files, dying, { free }, { sleeps += it }, { ++clock }).run(id) }
        assertEquals(ChapterState.Downloading, row(500).state)
        assertEquals(499, states()[ChapterState.Verified])

        // The app starts again: reconcile first, twice for good measure, then resume.
        kill = false
        files.reconcile(now = ++clock)
        files.reconcile(now = ++clock)
        assertEquals(ChapterState.Pending, row(500).state)
        assertEquals(DownloadIntent.Running, dao.novel(id)!!.intent)
        downloader().run(id)

        assertEquals(mapOf(ChapterState.Verified to 1500), states())
        assertEquals(1500, dao.chapters().size)
        assertEquals(1500, savedFiles())
        // Chapters 1 to 499 were loaded once; only chapter 500 was loaded again.
        assertEquals((1..1500).map(::chapterUrl), site.loads)
    }

    @Test // TC-C01-02
    fun beingStoppedWhileSavingAChapterRecoversIt() {
        val id = novel(10)
        dao.updateChapter(row(1).copy(state = ChapterState.Verified))
        (2..10).forEach { dao.updateChapter(row(it).copy(state = ChapterState.Skipped)) }
        dao.updateChapter(row(4).copy(state = ChapterState.Pending))
        // Chapter 4 goes Downloading, Validating, then the app stops before the third update, which marks it Verified.
        var updates = 0
        val counting = CountingDao(dao) { if (++updates == 3) throw Killed() }
        assertThrows(Killed::class.java) {
            Downloader(counting, ChapterFiles(folder.root, counting), site.fetcher, { free }, { sleeps += it }, { ++clock }).run(id)
        }
        assertEquals(ChapterState.Validating, row(4).state)
        assertNull(files.open(chapterUrl(4)))

        files.reconcile(now = ++clock)
        assertEquals(ChapterState.Verified, row(4).state)
        assertNotNull(files.open(chapterUrl(4)))
        downloader().run(id)
        assertEquals(listOf(chapterUrl(4)), site.loads)
    }

    @Test // TC-C01-04
    fun aPausedOrCancelledJobStaysThatWayAfterARestart() {
        val id = novel(20)
        for (intent in listOf(DownloadIntent.Paused, DownloadIntent.Cancelled, DownloadIntent.None)) {
            dao.setIntent(id, intent, null, 0)
            files.reconcile(now = ++clock)
            downloader().run(id)
            assertEquals(intent, dao.novel(id)!!.intent)
        }
        assertTrue(site.loads.isEmpty())
        assertEquals(mapOf(ChapterState.Pending to 20), states())
    }

    @Test
    fun pausingStopsAfterTheChapterInHandAndResumingCarriesOn() {
        val id = novel(20)
        val load = site.load
        val pausing = ChapterFetcher({ url -> if (url == chapterUrl(8)) dao.setIntent(id, DownloadIntent.Paused, null, 0); load(url) }) { null }
        Downloader(dao, files, pausing, { free }, { sleeps += it }, { ++clock }).run(id)
        assertEquals(mapOf(ChapterState.Verified to 8, ChapterState.Pending to 12), states())
        assertEquals(DownloadIntent.Paused, dao.novel(id)!!.intent)

        dao.setIntent(id, DownloadIntent.Running, null, 0)
        downloader().run(id)
        assertEquals(mapOf(ChapterState.Verified to 20), states())
        assertEquals(20, site.loads.size)
    }

    @Test // TC-C03-05
    fun aChapterThatFailsIsFailedNotVerifiedAndTheRestGoOn() {
        val id = novel(10, missing = setOf(4))
        site.put(chapterUrl(7), "<html><body><h1>Chapter 7</h1><p>Locked.</p></body></html>")
        downloader().run(id)
        assertEquals(mapOf(ChapterState.Verified to 8, ChapterState.Failed to 2), states())
        assertEquals(ChapterError.NotFound.name, row(4).error)
        assertEquals(ChapterError.Short.name, row(7).error)
        assertNull(files.open(chapterUrl(4)))
        // A missing page is not tried again by itself.
        assertEquals(1, site.loads.count { it == chapterUrl(4) })
        assertEquals(DownloadIntent.None, dao.novel(id)!!.intent)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun aServerErrorIsTriedThreeTimesWithLongerWaits() {
        val id = novel(5)
        site.put(chapterUrl(2), "Busy", status = 503)
        downloader().run(id)
        assertEquals(3, site.loads.count { it == chapterUrl(2) })
        assertEquals(listOf(5_000L, 10_000L), sleeps)
        assertEquals(ChapterState.Failed, row(2).state)
        assertEquals(ChapterError.Server.name, row(2).error)
        assertEquals(4, states()[ChapterState.Verified])
    }

    @Test
    fun aServerErrorThatPassesIsDownloaded() {
        val id = novel(3)
        val good = site.pages.getValue(chapterUrl(2))
        site.put(chapterUrl(2), "Busy", status = 502)
        val load = site.load
        val recovering = ChapterFetcher({ url -> load(url).also { if (url == chapterUrl(2)) site.pages[url] = good } }) { null }
        Downloader(dao, files, recovering, { free }, { sleeps += it }, { ++clock }).run(id)
        assertEquals(mapOf(ChapterState.Verified to 3), states())
        assertEquals(2, row(2).attempts)
    }

    @Test
    fun retryAfterIsHonouredThenTheJobPausesAsSiteLimited() {
        val id = novel(5)
        site.pages[chapterUrl(3)] = Page(chapterUrl(3), "Slow down", status = 429, retryAfter = 120)
        downloader().run(id)
        assertEquals(listOf(120_000L, 120_000L), sleeps)
        assertEquals(DownloadIntent.Paused, dao.novel(id)!!.intent)
        assertEquals(PauseReason.RateLimited.name, dao.novel(id)!!.pauseReason)
        // Chapter 3 waits, untried, for the reader to resume; 4 and 5 were not hammered.
        assertEquals(ChapterState.Pending, row(3).state)
        assertEquals(0, row(3).attempts)
        assertEquals(mapOf(ChapterState.Verified to 2, ChapterState.Pending to 3), states())
    }

    @Test
    fun losingTheNetworkAtChapter500PausesAndResumingFinishes() {
        val id = novel(1500)
        val good = (500..1500).associate { chapterUrl(it) to site.pages.getValue(chapterUrl(it)) }
        good.keys.forEach { site.put(it, "", status = 0) }
        downloader().run(id)
        assertEquals(DownloadIntent.Paused, dao.novel(id)!!.intent)
        assertEquals(PauseReason.Network.name, dao.novel(id)!!.pauseReason)
        assertEquals(mapOf(ChapterState.Verified to 499, ChapterState.Pending to 1001), states())

        site.pages.putAll(good)
        dao.setIntent(id, DownloadIntent.Running, null, 0)
        downloader().run(id)
        assertEquals(mapOf(ChapterState.Verified to 1500), states())
    }

    @Test
    fun aSignInOrCaptchaPagePausesForTheReaderAndIsNotRetried() {
        val id = novel(5)
        site.put(chapterUrl(3), "<html><body><h1>Sign in</h1><form><input type='password'></form></body></html>")
        downloader().run(id)
        assertEquals(DownloadIntent.Paused, dao.novel(id)!!.intent)
        assertEquals(PauseReason.SignIn.name, dao.novel(id)!!.pauseReason)
        assertEquals(1, site.loads.count { it == chapterUrl(3) })
        assertEquals(ChapterState.Pending, row(3).state)
        assertEquals(0, row(3).attempts)
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun fiveFailuresInARowPauseTheJob() {
        val id = novel(30, missing = (11..30).toSet())
        downloader().run(id)
        assertEquals(DownloadIntent.Paused, dao.novel(id)!!.intent)
        assertEquals(PauseReason.Failures.name, dao.novel(id)!!.pauseReason)
        assertEquals(mapOf(ChapterState.Verified to 10, ChapterState.Failed to 5, ChapterState.Pending to 15), states())
    }

    @Test
    fun lowStoragePausesBeforeLoadingAnything() {
        val id = novel(5)
        free = MIN_FREE_BYTES - 1
        downloader().run(id)
        assertEquals(PauseReason.Storage.name, dao.novel(id)!!.pauseReason)
        assertTrue(site.loads.isEmpty())
        assertEquals(mapOf(ChapterState.Pending to 5), states())
    }

    @Test
    fun leavingWifiPausesBeforeTheNextChapterAndResumesWhereItStopped() {
        val id = novel(4)
        Downloader(dao, files, site.fetcher, freeBytes = { free }, wifiNeeded = { chapterUrl(2) in site.loads }, sleep = { sleeps += it }, now = { ++clock }).run(id)
        assertEquals(PauseReason.Wifi.name, dao.novel(id)!!.pauseReason)
        assertEquals(mapOf(ChapterState.Verified to 2, ChapterState.Pending to 2), states())

        dao.setIntent(id, DownloadIntent.Running, null, 0)
        downloader().run(id)
        assertEquals(mapOf(ChapterState.Verified to 4), states())
    }

    @Test
    fun aChapterTheAppKeepsDyingOnIsGivenUpAfterThreeTries() {
        val id = novel(3)
        dao.updateChapter(row(1).copy(attempts = MAX_ATTEMPTS))
        downloader().run(id)
        assertEquals(ChapterState.Failed, row(1).state)
        assertEquals(2, states()[ChapterState.Verified])
        assertEquals(listOf(chapterUrl(2), chapterUrl(3)), site.loads)
    }

    @Test
    fun loadsAreAtLeastTwoSecondsApart() {
        var time = 0L
        val waits = ArrayList<Long>()
        val paced = PacedLoader({ url -> time += 700; Page(url, "") }, sleep = { waits += it; time += it }, now = { time })
        repeat(3) { paced("$SITE/a") }
        assertEquals(listOf(2_000L, 2_000L), waits)
        time += 5_000
        paced("$SITE/a")
        assertEquals(listOf(2_000L, 2_000L, 0L), waits)
    }
}

/** [dao], calling [beforeUpdate] ahead of each chapter row update. */
private class CountingDao(private val dao: FakeOfflineDao, private val beforeUpdate: () -> Unit) : OfflineDao by dao {
    override fun updateChapter(chapter: OfflineChapter) {
        beforeUpdate()
        dao.updateChapter(chapter)
    }
}
