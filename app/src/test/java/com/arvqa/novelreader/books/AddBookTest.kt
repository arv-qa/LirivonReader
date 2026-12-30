package com.arvqa.novelreader.books

import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookDao
import com.arvqa.novelreader.data.BookType
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddBookTest {
    private val dao = FakeBookDao()
    private val readable = mutableSetOf<String>()

    private fun add(fingerprint: String, uri: String, lasting: Boolean = true, found: Inspected = Inspected.Readable("Title", "Author")): AddResult {
        readable += uri
        return runBlocking { addBook(dao, NewFile(fingerprint, uri, lasting), { it.uri in readable }, now = 5) { found } }
    }

    @Test
    fun addsAReadableBook() {
        add("a", "content://one")
        assertEquals(listOf(Book(1, "a", "content://one", "Title", "Author", addedAt = 5, type = "Book", series = "")), dao.books)
    }

    @Test
    fun aBookKeepsItsSeries() {
        add("a", "content://one", found = Inspected.Readable("Title", "Author", series = Series("Dune", 2.0)))
        assertEquals("Dune" to 2.0, dao.books.single().let { it.series to it.seriesNumber })
        assertEquals("Dune 2", seriesText(dao.books.single()))
        assertEquals("Dune 2.5", seriesText(dao.books.single().copy(seriesNumber = 2.5)))
        assertNull(seriesText(dao.books.single().copy(series = "")))
    }

    @Test
    fun aComicIsAddedAsOne() {
        val result = add("a", "content://one", found = Inspected.Readable("Title", null, BookType.ComicFolder)) as AddResult.Added
        assertTrue(result.isComic)
        assertTrue(dao.books.single().isComic)
    }

    @Test
    fun refusesABadFile() {
        assertEquals("not a book", (add("a", "content://one", found = Inspected.Refused("not a book")) as AddResult.Refused).reason)
        assertTrue(dao.books.isEmpty())
    }

    @Test
    fun theSameFileIsOneBookAndKeepsItsPlace() {
        add("a", "content://one")
        runBlocking { dao.savePlace(1, "{}", 0.5f, 9) }
        assertEquals(1, (add("a", "content://two") as AddResult.AlreadyHere).id)
        assertEquals("content://one", dao.books.single().uri)
        assertEquals(0.5f, dao.books.single().percent)
    }

    @Test
    fun aBookWhoseFileIsGoneMovesToTheNewOne() {
        add("a", "content://one")
        readable.clear()
        add("a", "content://two")
        assertEquals("content://two", dao.books.single().uri)
    }

    @Test
    fun aCopyGivesWayToTheRealFileButNotTheReverse() {
        add("a", "file:///cache/a.epub", lasting = false)
        add("a", "content://one")
        assertEquals("content://one", dao.books.single().uri)
        add("a", "file:///cache/a.epub", lasting = false)
        assertEquals("content://one", dao.books.single().uri)
    }

    @Test
    fun aLinkIsKeptUntilThePhoneHasTheFile() {
        val copy = "file:///cache/a.epub"
        readable += copy
        add("a", copy, lasting = false)
        runBlocking { addBook(dao, NewFile("a", copy, lasting = false, link = "https://a.com/a"), { it.uri in readable }, now = 6) { error("Known") } }
        assertEquals("https://a.com/a", dao.books.single().link)
        // Cleared, then shared from another app.
        readable.clear()
        add("a", copy, lasting = false)
        assertEquals("https://a.com/a", dao.books.single().link)
        add("a", "content://one")
        assertNull(dao.books.single().link)
    }

    @Test
    fun fingerprintsTellFilesApartAndRefuseLargeOnes() {
        val file = ByteArray(200_000) { it.toByte() }
        val copy = ByteArrayOutputStream()
        val print = fingerprint(file.inputStream(), copy)
        assertArrayEquals(file, copy.toByteArray())
        assertEquals(print, fingerprint(file.inputStream(), maxBytes = 200_000))
        assertNotEquals(print, fingerprint(file.copyOf(199_999).inputStream()))
        assertNull(fingerprint(file.inputStream(), maxBytes = 199_999))
    }

    @Test
    fun sumsUpWhatWasAdded() {
        assertEquals("Added 1 book.\n2 books already in the library.\nx.epub: too large.", addedMessage(1, 2, listOf("x.epub" to "too large")))
        assertEquals("Added 1 book.\nAdded 2 comics to Comics.", addedMessage(3, 0, emptyList(), comics = 2))
        assertEquals("Added 1 comic to Comics.", addedMessage(1, 0, emptyList(), comics = 1))
        assertEquals("No books found.", addedMessage(0, 0, emptyList()))
        assertEquals(6, addedMessage(0, 0, List(9) { "$it" to "bad" }).lines().size)
    }

    @Test
    fun sortsTheLibrary() {
        val a = Book(1, "a", "a", "beta", null, addedAt = 1, lastReadAt = 7)
        val b = Book(2, "b", "b", "Alpha", "Zed", addedAt = 2)
        val c = Book(3, "c", "c", "gamma", "ann", addedAt = 3)
        val books = listOf(a, b, c)
        assertEquals(listOf(a, c, b), sorted(books, BookSort.LastRead))
        assertEquals(listOf(b, a, c), sorted(books, BookSort.Title))
        assertEquals(listOf(c, b, a), sorted(books, BookSort.Author))
        assertEquals(listOf(c, b, a), sorted(books, BookSort.DateAdded))
    }

    @Test
    fun putsTheLibraryUnderHeadings() {
        val dune3 = Book(1, "a", "a", "Children of Dune", "Frank Herbert", addedAt = 1, series = "Dune", seriesNumber = 3.0)
        val alone = Book(2, "b", "b", "Emma", "Jane Austen", addedAt = 2, series = "")
        val dune1 = Book(3, "c", "c", "Dune", "frank herbert ", addedAt = 3, series = "dune", seriesNumber = 1.0)
        val unknown = Book(4, "d", "d", "Beowulf", null, addedAt = 4)
        val extra = Book(5, "e", "e", "Dune, an atlas", null, addedAt = 5, series = "Dune")
        val books = listOf(dune3, alone, dune1, unknown, extra)
        assertEquals(listOf(null to books), grouped(books, BookGroup.None))
        assertEquals(listOf("Dune" to listOf(dune1, dune3, extra), "Not in a series" to listOf(alone, unknown)), grouped(books, BookGroup.Series))
        assertEquals(listOf("Frank Herbert" to listOf(dune3, dune1), "Jane Austen" to listOf(alone), "No author" to listOf(unknown, extra)), grouped(books, BookGroup.Author))
        assertEquals(emptyList<Any>(), grouped(emptyList(), BookGroup.Series))
    }
}

internal class FakeBookDao : BookDao {
    val books = mutableListOf<Book>()

    override fun all(): Flow<List<Book>> = flowOf(books)
    override suspend fun get(id: Long) = books.firstOrNull { it.id == id }
    override suspend fun withFingerprint(fingerprint: String) = books.firstOrNull { it.fingerprint == fingerprint }
    override suspend fun at(uri: String) = books.firstOrNull { it.uri == uri }
    override suspend fun insert(book: Book): Long = (books.size + 1L).also { books += book.copy(id = it) }
    override suspend fun setFile(id: Long, uri: String, link: String?, keep: Boolean) =
        books.replaceAll { if (it.id == id) it.copy(uri = uri, link = link, keep = keep) else it }
    override suspend fun savePlace(id: Long, place: String, percent: Float, now: Long) =
        books.replaceAll { if (it.id == id) it.copy(place = place, percent = percent, lastReadAt = now) else it }
    override suspend fun setStatus(id: Long, status: String) = books.replaceAll { if (it.id == id) it.copy(status = status) else it }
    override suspend fun setNames(id: Long, title: String, author: String?) = books.replaceAll { if (it.id == id) it.copy(title = title, author = author) else it }
    override suspend fun setSeries(id: Long, series: String, number: Double?) = books.replaceAll { if (it.id == id) it.copy(series = series, seriesNumber = number) else it }
    override suspend fun setType(id: Long, type: String) = books.replaceAll { if (it.id == id) it.copy(type = type) else it }
    override suspend fun setDirection(id: Long, direction: String) = books.replaceAll { if (it.id == id) it.copy(direction = direction) else it }
    override suspend fun delete(id: Long) {
        books.removeAll { it.id == id }
    }
}
