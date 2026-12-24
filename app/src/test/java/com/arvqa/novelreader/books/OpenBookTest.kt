package com.arvqa.novelreader.books

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import androidx.room.Room
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.storage.AppFolder
import java.io.File
import java.time.Duration
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Runs the book screen on a simulated Android, as Readium's page view fails when it is used too early. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OpenBookTest {
    @Test
    fun aBookOpensAndCloses() {
        val app = RuntimeEnvironment.getApplication()
        val result = runBlocking { openBook(app, Uri.fromFile(epub(app.cacheDir))) }
        assertTrue((result as? OpenResult.Failed)?.reason, result is OpenResult.Opened)
        val book = (result as OpenResult.Opened).book
        val database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        val settings = Settings(app)
        val library = BookLibrary(app, database.books(), database.bookShelf(), settings, AppFolder(app))

        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, FragmentActivity::class.java))
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setContent { BookReaderScreen(1, book, null, library, settings, onLink = {}, onClose = {}) }
        settle()
        assertNotNull(activity.supportFragmentManager.fragments.single().view)

        activity.setContent {}
        settle()
        assertTrue(activity.supportFragmentManager.fragments.isEmpty())
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

    /** A book of one chapter. */
    private fun epub(folder: File): File {
        val files = mapOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """<?xml version="1.0"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                <rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "book.opf" to """<?xml version="1.0"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">1</dc:identifier>
                <dc:title>A book</dc:title><dc:language>en</dc:language></metadata>
                <manifest><item id="one" href="one.xhtml" media-type="application/xhtml+xml"/></manifest>
                <spine><itemref idref="one"/></spine></package>""",
            "one.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>One</title></head><body><p>Once.</p></body></html>""",
        )
        return File(folder, "book.epub").also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                files.forEach { (name, text) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.toByteArray())
                }
            }
        }
    }
}
