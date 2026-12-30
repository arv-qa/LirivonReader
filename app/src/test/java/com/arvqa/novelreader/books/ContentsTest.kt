package com.arvqa.novelreader.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Href
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.LocalizedString
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Manifest
import org.readium.r2.shared.publication.Metadata
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** On a simulated Android, for its addresses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ContentsTest {
    private fun link(address: String) = Link(Href(Url(address)!!), title = address)

    private fun book(files: List<String>, contents: List<String>) = Publication(
        Manifest(metadata = Metadata(localizedTitle = LocalizedString("A book")), readingOrder = files.map(::link), tableOfContents = contents.map(::link)),
    )

    private fun page(address: String) = Locator(Url(address)!!, MediaType.XHTML)

    @Test
    fun findsTheFileOfAnAddressHoweverItIsWritten() {
        val fileOf = filesOf(book(listOf("text/one.xhtml", "text/two%20b.xhtml", "text/one.xhtml"), emptyList()))
        assertEquals(0, fileOf(Url("text/one.xhtml#a")!!))
        assertEquals(0, fileOf(Url("text/../text/one.xhtml")!!))
        assertEquals(1, fileOf(Url("text/two%20b.xhtml#x")!!))
        assertEquals(-1, fileOf(Url("text/three.xhtml")!!))
    }

    @Test
    fun tellsTheChapterOfEachPage() {
        val book = book(listOf("cover", "a", "b", "notes"), listOf("a", "b#1", "b#2"))
        val contents = contentsOf(book)
        assertEquals(listOf(1, 2, 2), contents.map { it.file })
        assertEquals(listOf(-1, 0, 0, 1, 1), chaptersOf(book, contents, listOf("cover", "a", "a", "b", "notes").map(::page)))
    }

    @Test
    fun aBookOfThousandsOfChaptersIsQuick() {
        val files = List(3000) { "text/chapter$it.xhtml" }
        val book = book(files, files)
        val pages = files.flatMap { file -> List(5) { page(file) } }
        val start = System.nanoTime()
        val chapters = chaptersOf(book, contentsOf(book), pages)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals(List(15_000) { it / 5 }, chapters)
        // Looking each page up in the whole book took 20 seconds.
        assertTrue("$ms ms", ms < 4000)
    }
}
