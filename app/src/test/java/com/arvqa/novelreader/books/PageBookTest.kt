package com.arvqa.novelreader.books

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class PageBookTest {
    @Test
    fun picturesAreInReadingOrder() {
        val names = listOf("c/10.jpg", "c/9.jpg", "b/2.jpg", "c/09b.jpg", "C/1.jpg")
        assertEquals(listOf("b/2.jpg", "C/1.jpg", "c/9.jpg", "c/09b.jpg", "c/10.jpg"), names.sortedWith(::compareNames))
    }

    @Test
    fun linesOfAPageBecomeParagraphs() {
        val page = "He walked along the har-\nbour and\nsat down.\nThen he left. \n\nThe end\n"
        assertEquals(listOf("He walked along the harbour and sat down.", "Then he left.", "The end"), paragraphs(page))
        assertEquals(emptyList<String>(), paragraphs(" \n "))
    }

    @Test
    fun findsWordsAcrossLines() {
        val found = matchesIn("The old\nman and the OLD  MAN.", "old man")
        assertEquals(listOf("old man", "OLD MAN"), found.map { it.highlight })
        assertEquals("The ", found[0].before)
        assertEquals(".", found[1].after)
        assertEquals(emptyList<Any>(), matchesIn("a.b", "a b"))
    }

    @Test
    fun zoomKeepsThePointUnderTheFingers() {
        val size = IntSize(100, 200)
        val twice = zoomed(Zoom(), 2f, Offset(50f, 100f), Offset.Zero, size)
        assertEquals(Zoom(2f, -50f, -100f), twice)
        // Never past the edges, nor smaller than the screen.
        assertEquals(Zoom(2f, 0f, -200f), zoomed(twice, 1f, Offset(50f, 100f), Offset(500f, -500f), size))
        assertEquals(1f, zoomed(twice, 0.1f, Offset(50f, 100f), Offset.Zero, size).scale)
    }
}
