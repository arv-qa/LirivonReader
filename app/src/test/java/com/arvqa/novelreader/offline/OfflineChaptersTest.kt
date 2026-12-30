package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.extract.Styled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineChaptersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun chapter(n: Int, novel: String? = "The Lantern Archive") = Chapter(
        url = "https://lantern.blogspot.com/2026/11/chapter-$n.html",
        novelTitle = novel,
        chapterTitle = "Chapter $n",
        blocks = listOf(ReaderBlock.Heading("Part one"), ReaderBlock.Paragraph("Eli walked on. The lanterns thinned.")),
        prevUrl = "https://lantern.blogspot.com/2026/11/chapter-${n - 1}.html",
        nextUrl = null,
    )

    @Test
    fun aChapterSurvivesEncodingAndDecoding() {
        val original = chapter(12, novel = null)
        assertEquals(original to 1234L, decodeChapter(encodeChapter(original, 1234L)))
    }

    @Test
    fun otherTextIsNotAChapter() {
        assertNull(decodeChapter(""))
        assertNull(decodeChapter("hello\nworld"))
    }

    @Test
    fun saveGetAndRemove() {
        val store = OfflineChapters { folder.root }
        store.save(chapter(12), now = 1)
        store.save(chapter(13), now = 2)
        // The same chapter reached by another address is one saved chapter.
        assertTrue(store.isSaved("http://lantern.blogspot.com/2026/11/chapter-12.html?m=1#top"))
        assertEquals(chapter(12), store.get("https://lantern.blogspot.com/2026/11/chapter-12.html?utm_source=x"))
        assertEquals(listOf("Chapter 13", "Chapter 12"), store.saved.value.map { it.chapterTitle })

        store.remove(listOf(chapter(12).url))
        assertFalse(store.isSaved(chapter(12).url))
        assertNull(store.get(chapter(12).url))

        // A new store reads what was saved before.
        val reopened = OfflineChapters { folder.root }.apply { load() }
        assertEquals(listOf(chapter(13).url), reopened.saved.value.map { it.url })
    }

    private val map = ReaderBlock.Picture("https://a.example/map.jpg", "The map")

    @Test
    fun stylesPicturesTablesAndBreaksSurviveToo() {
        val original = chapter(12).copy(
            blocks = listOf(
                ReaderBlock.Paragraph("He was very tired", listOf(Styled(0, 2, italic = false, bold = true), Styled(7, 11, italic = true, bold = true))),
                map, ReaderBlock.Break,
                ReaderBlock.Table(listOf(listOf("Name", "Eli"), listOf("Title", ""))), ReaderBlock.Table(listOf(listOf("a", "b"))),
            ),
        )
        assertEquals(original, decodeChapter(encodeChapter(original, 1))?.first)
        // A part outside the paragraph, as in a file changed by hand, is left out.
        assertEquals(listOf(ReaderBlock.Paragraph("Hi")), decodeChapter(encodeChapter(chapter(1).copy(blocks = listOf(ReaderBlock.Paragraph("Hi"))), 1) + "\nS i0-9,x,b2-1")?.first?.blocks)
    }

    @Test
    fun picturesAreSavedMovedAndRemovedWithTheirChapter() {
        val store = OfflineChapters(fetchPicture = { address, _ -> if (address == map.url) byteArrayOf(1, 2) else error("no connection") }) { folder.root }
        store.save(chapter(12).copy(blocks = chapter(12).blocks + map + ReaderBlock.Picture("https://a.example/gone.jpg", "")), now = 1)
        assertEquals(listOf<Byte>(1, 2), store.picture(chapter(12).url, map.url)?.toList())
        assertNull(store.picture(chapter(12).url, "https://a.example/gone.jpg"))

        store.load()
        assertEquals(1, store.saved.value.size)
        val to = "https://lanterns.example/chapter-12"
        store.move(mapOf(normalizeUrl(chapter(12).url) to to))
        assertNull(store.picture(chapter(12).url, map.url))
        assertEquals(2, store.picture(to, map.url)?.size)
        store.remove(listOf(to))
        assertNull(store.picture(to, map.url))
    }
}
