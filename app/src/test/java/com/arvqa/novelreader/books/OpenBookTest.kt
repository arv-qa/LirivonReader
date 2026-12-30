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
import com.arvqa.novelreader.stats.ReadItem
import com.arvqa.novelreader.stats.ReadingKind
import com.arvqa.novelreader.stats.ReadingStats
import com.arvqa.novelreader.storage.AppFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.time.Duration
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
        activity.setContent { BookReaderScreen(1, ReadItem(ReadingKind.Book, "abc", "A book"), book, null, library(app, settings), settings, onLink = {}, onClose = {}) }
        settle()
        assertNotNull(activity.supportFragmentManager.fragments.single().view)

        activity.setContent {}
        settle()
        assertTrue(activity.supportFragmentManager.fragments.isEmpty())
    }

    @Test
    fun anOpenBookHasNoScripts() {
        val app = RuntimeEnvironment.getApplication()
        val file = epub(app.cacheDir, inside = """<script>steal()</script><p onclick="steal()">Once.</p>""")
        val book = (runBlocking { openBook(app, Uri.fromFile(file), File(app.cacheDir, "converted.epub")) } as OpenResult.Opened).book
        val page = runBlocking { book.get(book.readingOrder.single())!!.read() }.getOrNull()!!.decodeToString()
        assertFalse(page, page.contains("steal"))
        assertTrue(page, page.contains("Once."))
        assertEquals(page, 2, page.split("Content-Security-Policy").size)
        book.close()
    }

    @Test
    fun aBookWithContentsNestedWithoutEndIsDamaged() {
        val app = RuntimeEnvironment.getApplication()
        val contents = "<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"><body><nav epub:type=\"toc\">" +
            "<ol><li><a href=\"one.xhtml\">One</a>".repeat(5_000) + "</li></ol>".repeat(5_000) + "</nav></body></html>"
        val item = "<item id=\"nav\" properties=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\"/>"
        val file = epub(app.cacheDir, more = mapOf("nav.xhtml" to contents), items = item)
        val result = runBlocking { openBook(app, Uri.fromFile(file), File(app.cacheDir, "converted.epub")) }
        assertEquals("This book is damaged and can't be opened", (result as OpenResult.Failed).reason)
    }

    @Test
    fun aProtectedEpubOpensOnlyWhenTheReaderAgrees() {
        val app = RuntimeEnvironment.getApplication()
        val rights = """<rights xmlns="http://ns.adobe.com/adept"/>"""
        val file = epub(app.cacheDir, more = mapOf("META-INF/rights.xml" to rights))
        val converted = File(app.cacheDir, "converted.epub")
        assertTrue(runBlocking { openBook(app, Uri.fromFile(file), converted, mayOpenProtected = { false }) } is OpenResult.Failed)
        val result = runBlocking { openBook(app, Uri.fromFile(file), converted) }
        assertTrue((result as? OpenResult.Failed)?.reason, result is OpenResult.Opened)
        (result as OpenResult.Opened).book.close()
    }

    @Test
    fun anOpenBookHasTheReadersFonts() {
        val app = RuntimeEnvironment.getApplication()
        File(app.filesDir, "fonts").apply { mkdirs() }.resolve("A font.ttf").writeBytes(byteArrayOf(0, 1, 0, 0))
        val result = runBlocking { openBook(app, Uri.fromFile(epub(app.cacheDir)), File(app.cacheDir, "converted.epub")) }
        val book = (result as OpenResult.Opened).book
        assertEquals(4, runBlocking { book.get(addressOf("A font.ttf"))!!.read() }.getOrNull()?.size)
        assertNull(book.get(addressOf("Another.ttf")))
        assertNotNull(book.get(book.readingOrder.single()))
        book.close()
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
        activity.setContent { PagesReaderScreen(1, ReadItem(ReadingKind.Comic, "abc", "A comic"), book, pagePlace(1, 2), library(app, settings), settings, onClose = {}, direction = ComicDirection.RightToLeft) }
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
        val result = runBlocking { openBook(app, Uri.fromFile(file), converted, mayOpenProtected = { error("It isn't protected") }) }
        assertTrue((result as? OpenResult.Failed)?.reason, result is OpenResult.Opened)
        assertEquals("A title", (result as OpenResult.Opened).book.metadata.title)
        result.book.close()
    }

    @Test
    fun aProtectedMobiBookOpensOnlyWhenTheReaderAgrees() {
        val app = RuntimeEnvironment.getApplication()
        val file = File(app.cacheDir, "protected.mobi").apply { writeBytes(mobi("<html><body><p>Once.</p></body></html>", encryption = 2)) }
        val converted = File(app.cacheDir, "converted/2.epub")
        assertTrue(runBlocking { openBook(app, Uri.fromFile(file), converted, mayOpenProtected = { false }) } is OpenResult.Failed)
        val result = runBlocking { openBook(app, Uri.fromFile(file), converted, mayOpenProtected = { true }) }
        assertTrue((result as? OpenResult.Failed)?.reason, result is OpenResult.Opened)
        (result as OpenResult.Opened).book.close()
    }

    // The usual graphics of the tests take any bytes for a picture.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun aLargeComicOpensAndADamagedPageIsLeftOut() {
        val app = RuntimeEnvironment.getApplication()
        // The names count up to page 1500, which is 7,000 by 10,000 pixels.
        val pages = (1..1500).associate { "$it.png" to if (it == 1500) largePicture(7000, 10_000) else if (it == 2) byteArrayOf(1, 2, 3) else PIXEL }
        val comic = zip(File(app.cacheDir, "large.cbz"), pages)
        val book = (runBlocking { openBook(app, Uri.fromFile(comic), File(app.cacheDir, "converted.epub")) } as OpenResult.Pages).book
        assertEquals(1500, book.pageCount)
        assertNotNull(runBlocking { book.draw(0, 30, 40) })
        assertNull(runBlocking { book.draw(1, 30, 40) })
        assertNotNull(runBlocking { book.draw(1499, 30, 40) })
        book.close()
    }

    /** A black PNG picture, with one bit for each pixel. */
    private fun largePicture(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        fun part(type: String, content: ByteArray) {
            val named = type.toByteArray() + content
            val crc = CRC32().apply { update(named) }.value.toInt()
            out.write(ByteBuffer.allocate(4).putInt(content.size).array() + named + ByteBuffer.allocate(4).putInt(crc).array())
        }
        out.write(PIXEL.copyOf(8))
        part("IHDR", ByteBuffer.allocate(13).putInt(width).putInt(height).put(1).array())
        val rows = ByteArrayOutputStream()
        DeflaterOutputStream(rows).use { it.write(ByteArray((1 + (width + 7) / 8) * height)) }
        part("IDAT", rows.toByteArray())
        part("IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun activity(app: Application): FragmentActivity {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, FragmentActivity::class.java))
        return Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
    }

    private fun library(app: Application, settings: Settings): BookLibrary {
        val database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        return BookLibrary(app, database.books(), database.bookShelf(), settings, AppFolder(app), ReadingStats(database.stats(), settings))
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

    /** A book of one chapter, with [inside] as its text, and [more] files, listed as [items]. */
    private fun epub(folder: File, inside: String = "<p>Once.</p>", more: Map<String, String> = emptyMap(), items: String = ""): File {
        val files = mapOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """<?xml version="1.0"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                <rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "book.opf" to """<?xml version="1.0"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">1</dc:identifier>
                <dc:title>A book</dc:title><dc:language>en</dc:language></metadata>
                <manifest><item id="one" href="one.xhtml" media-type="application/xhtml+xml"/>$items</manifest>
                <spine><itemref idref="one"/></spine></package>""",
            "one.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>One</title></head><body>$inside</body></html>""",
        )
        return zip(File(folder, "book.epub"), (files + more).mapValues { it.value.toByteArray() })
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
