package com.arvqa.novelreader.books

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.room.Room
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ReadingStats
import com.arvqa.novelreader.storage.AppFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val FILES = "com.example.files"

/** Adds a folder on a simulated Android, and puts books into it later. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BookFoldersTest {
    private val app = RuntimeEnvironment.getApplication()
    private val dao = FakeBookDao()
    private val folder = File(app.cacheDir, "phone/Books").apply { mkdirs() }
    private val tree = DocumentsContract.buildTreeDocumentUri(FILES, "Books")

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(Files::class.java, FILES)
    }

    private fun library(): BookLibrary {
        val database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        val settings = Settings(app)
        return BookLibrary(app, dao, database.bookShelf(), settings, AppFolder(app, inPrivate = true), ReadingStats(database.stats(), settings))
    }

    /** Waits for what the library does in the background. */
    private fun settle(library: BookLibrary) {
        val end = System.currentTimeMillis() + 10_000
        var quiet = 0
        while (quiet < 10 && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            quiet = if (library.progress == null) quiet + 1 else 0
            Thread.sleep(20)
        }
    }

    private fun titles() = dao.books.map { it.title }.sorted()

    @Test
    fun onlyBooksThatAreNewInTheFolderAreAdded() {
        epub("One")
        epub("Two", series = "Dune", number = "2.0")
        val library = library()
        library.addFolder(tree)
        settle(library)
        assertEquals(listOf("One", "Two"), titles())
        assertEquals("Dune 2", seriesText(dao.books.first { it.title == "Two" }))

        // Removed by the reader, so it stays out.
        library.remove(dao.books.first { it.title == "One" })
        library.message = null
        epub("Three", inside = "More")
        File(folder, "bad.epub").writeText("nothing")
        library.findNew()
        settle(library)
        assertEquals(listOf("Three", "Two"), titles())
        assertNull(library.message)

        // Also after the app closed.
        val again = library()
        epub("Four")
        again.findNew()
        settle(again)
        assertEquals(listOf("Four", "Three", "Two"), titles())
        epub("Five")
        again.addFolder(tree)
        settle(again)
        assertEquals(listOf("Five", "Four", "One", "Three", "Two"), titles())
    }

    @Test
    fun aFolderAddedBeforeVersion10IsKeptFromThenOn() {
        epub("One")
        epub("Two")
        library().let {
            it.addFolder(tree)
            settle(it)
        }
        app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.getSharedPreferences("book_folders", 0).edit().clear().commit()
        dao.books.removeAll { it.title == "One" }
        dao.books.replaceAll { it.copy(series = null) }

        val library = library()
        library.findNew()
        settle(library)
        assertEquals(listOf("Two"), titles())
        assertEquals("", dao.books.single().series)
        epub("Three")
        library.findNew()
        settle(library)
        assertEquals(listOf("Three", "Two"), titles())
    }

    private fun epub(title: String, inside: String = "", series: String? = null, number: String? = null) {
        val about = if (series == null) "" else """<meta name="calibre:series" content="$series"/><meta name="calibre:series_index" content="$number"/>"""
        val files = mapOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                <rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "book.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="id">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">1</dc:identifier><dc:title>$title</dc:title><dc:language>en</dc:language>$about</metadata>
                <manifest><item id="one" href="one.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="one"/></spine></package>""",
            "one.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>One</title></head><body><p>Once.</p></body></html>""",
        )
        ZipOutputStream(File(File(folder, inside).apply { mkdirs() }, "$title.epub").outputStream()).use { zip ->
            files.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
            }
        }
    }

    /** Shows the files under the cache, as a file app does. A document's id is its path. */
    class Files : ContentProvider() {
        private fun file(uri: Uri) = File(context!!.cacheDir, "phone/" + DocumentsContract.getDocumentId(uri))

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): MatrixCursor {
            val file = file(uri)
            val shown = if (uri.lastPathSegment == "children") file.listFiles().orEmpty().toList() else listOf(file)
            return MatrixCursor(projection!!).apply {
                shown.forEach { one ->
                    addRow(
                        projection.map {
                            when (it) {
                                Document.COLUMN_DOCUMENT_ID -> DocumentsContract.getDocumentId(uri) + "/" + one.name
                                Document.COLUMN_MIME_TYPE -> if (one.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream"
                                Document.COLUMN_DISPLAY_NAME -> one.name
                                else -> null
                            }
                        },
                    )
                }
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
        override fun getType(uri: Uri) = "application/octet-stream"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
    }
}
