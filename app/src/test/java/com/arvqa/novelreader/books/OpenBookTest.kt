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
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
        val result = runBlocking { openBook(app, Uri.fromFile(epub(app.cacheDir)), File(app.cacheDir, "converted.epub")) }
        assertTrue((result as? OpenResult.Failed)?.reason, result is OpenResult.Opened)
        val book = (result as OpenResult.Opened).book
        val settings = Settings(app)
        val activity = activity(app)
        activity.setContent { BookReaderScreen(1, book, null, library(app, settings), settings, onLink = {}, onClose = {}) }
        settle()
        assertNotNull(activity.supportFragmentManager.fragments.single().view)

        activity.setContent {}
        settle()
        assertTrue(activity.supportFragmentManager.fragments.isEmpty())
    }

    @Test
    fun aComicOpensAndCloses() {
        val app = RuntimeEnvironment.getApplication()
        val comic = zip(File(app.cacheDir, "comic.cbz"), listOf("p10.png", "p9.png", "info.xml").associateWith { PIXEL })
        val result = runBlocking { openBook(app, Uri.fromFile(comic), File(app.cacheDir, "converted.epub")) }
        assertTrue((result as? OpenResult.Failed)?.reason, result is OpenResult.Pages)
        val book = (result as OpenResult.Pages).book
        assertEquals(2, book.pageCount)
        assertNotNull(runBlocking { book.draw(1, 30, 40) })

        val settings = Settings(app)
        val activity = activity(app)
        activity.setContent { PagesReaderScreen(1, "A comic", book, pagePlace(1, 2), library(app, settings), settings, onClose = {}, direction = ComicDirection.RightToLeft) }
        settle()
        activity.setContent {}
        settle()
        book.close()
    }

    @Test
    fun aMobiBookOpensAsAnEpub() {
        val app = RuntimeEnvironment.getApplication()
        val file = File(app.cacheDir, "book.mobi").apply { writeBytes(mobi("<html><body><p>Once.</p></body></html>")) }
        val converted = File(app.cacheDir, "converted/1.epub")
        val refused = runBlocking { openBook(app, Uri.fromFile(file), converted, mayOpenProtected = { false }) }
        assertTrue(refused is OpenResult.Failed)
        val result = runBlocking { openBook(app, Uri.fromFile(file), converted) }
        assertTrue((result as? OpenResult.Failed)?.reason, result is OpenResult.Opened)
        assertEquals("A title", (result as OpenResult.Opened).book.metadata.title)
        result.book.close()
    }

    private fun activity(app: Application): FragmentActivity {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, FragmentActivity::class.java))
        return Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
    }

    private fun library(app: Application, settings: Settings): BookLibrary {
        val database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        return BookLibrary(app, database.books(), database.bookShelf(), settings, AppFolder(app))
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
        return zip(File(folder, "book.epub"), files.mapValues { it.value.toByteArray() })
    }

    private fun zip(file: File, files: Map<String, ByteArray>): File {
        ZipOutputStream(file.outputStream()).use { zip ->
            files.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
            }
        }
        return file
    }

    private companion object {
        /** A PNG picture of one pixel. */
        val PIXEL: ByteArray = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==")
    }
}
