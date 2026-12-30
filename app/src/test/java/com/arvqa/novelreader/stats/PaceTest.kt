package com.arvqa.novelreader.stats

import com.arvqa.novelreader.data.ReadingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaceTest {
    private fun session(item: String, minutes: Int, amount: Int) =
        ReadingSession(startedAt = 0, endedAt = 0, day = 0, kind = ReadingKind.Book, item = item, title = item, readMs = minutes * 60_000L, amount = amount)

    @Test
    fun theTitlesOwnPaceComesFirst() {
        assertNull(paceOf(emptyList(), "a"))
        assertNull(paceOf(listOf(session("a", 9, 9)), "a"))
        assertEquals(60_000.0, paceOf(listOf(session("a", 4, 4), session("b", 6, 6)), "a")!!, 0.1)
        assertEquals(120_000.0, paceOf(listOf(session("a", 10, 5), session("b", 60, 600)), "a")!!, 0.1)
    }

    @Test
    fun timesAreInWords() {
        assertEquals("1 min", durationText(0))
        assertEquals("59 min", durationText(59 * 60_000L))
        assertEquals("1 h", durationText(60 * 60_000L))
        assertEquals("4 h 40 min", durationText(280 * 60_000L))
    }

    @Test
    fun theRestOfAChapterAndOfTheBook() {
        val chapters = listOf(0, 0, 0, 1, 1, 2)
        assertEquals("About 2 min left in the chapter, 5 min in the book", leftInBook(chapters, 1, 60_000.0))
        assertEquals("About 1 min left", leftInBook(chapters, 5, 60_000.0))
        assertNull(leftInBook(emptyList(), 0, 60_000.0))
        assertEquals("2 min left", leftInChapter(chapters, 1, 60_000.0))
        assertEquals("1 min left", leftInChapter(chapters, 5, 60_000.0))
        assertNull(leftInChapter(emptyList(), 0, 60_000.0))
        assertEquals("About 8 min left", leftInPages(10, 2, null, 60_000.0))
        assertEquals("About 8 min left in the chapter, 28 min in the comic", leftInPages(10, 2, 2, 60_000.0))
        assertEquals("About 8 min left in the chapter", leftInPages(10, 2, 0, 60_000.0))
    }

    @Test
    fun pagesCountOnceAndJumpsDoNot() {
        val seen = PagesSeen()
        assertEquals(1, seen.at(10))
        assertEquals(1, seen.at(11))
        assertEquals(0, seen.at(10))
        assertEquals(0, seen.at(11))
        // A page passed over by a small step was read too, but not those of a jump.
        assertEquals(2, seen.at(13))
        assertEquals(1, seen.at(200))
        assertEquals(1, seen.at(14))
    }

    @Test
    fun textScrolledPastIsNotRead() {
        val text = ChapterText(List(10) { "x".repeat(600) })
        assertEquals(6000, text.left(0))
        assertEquals(600, text.left(9))
        assertEquals(0, text.read(0, 1, 0))
        // Two paragraphs in a minute, then to the end in a second.
        assertEquals(1200, text.read(1, 1, 60_000))
        assertEquals(2460, text.read(8, 9, 61_000))
        assertEquals(0, text.read(0, 1, 61_000))
        assertEquals(2340, text.read(8, 9, 600_000))
        assertEquals(0, text.read(8, 9, 900_000))
    }
}
