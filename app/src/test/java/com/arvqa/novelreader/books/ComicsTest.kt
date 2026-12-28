package com.arvqa.novelreader.books

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Places need Android's Uri.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ComicsTest {
    private val chapters = List(4) { ComicChapter("Chapter ${it + 1}", it, 4) }

    @Test
    fun aFolderOfComicFilesIsOneComic() {
        val files = listOf("a/Ch 10.cbz", "a/Ch 9.CBZ", "a/notes.pdf", "b/One shot.cbz", "c/Novel.epub", "c/Sequel.epub")
        val comics = comicFolders(files, { it.substringAfter('/') }, { it.substringBefore('/') })
        assertEquals(listOf(listOf("a/Ch 9.CBZ", "a/Ch 10.cbz")), comics)
    }

    @Test
    fun aPlaceIsFoundInItsChapter() {
        val place = pagePlace(4, 10, chapter = chapters[2], within = 0.25)
        assertEquals(2, chapterAt(place, chapters))
        assertEquals(4, pageAt(place))
        assertEquals(0.25, place.locations.progression!!, 1e-9)
        assertEquals(2.5 / 4, place.locations.totalProgression!!, 1e-9)
        assertEquals(1.0, pagePlace(9, 10, chapter = chapters[3]).locations.totalProgression!!, 1e-9)
        // Its file was renamed.
        assertEquals(2, chapterAt(place.copy(title = "Old name"), chapters))
        assertEquals(3, chapterAt(pagePlace(9, 10, chapter = chapters[3]).copy(title = "Old name"), chapters))
    }

    @Test
    fun aComicAddedByItselfKeepsItsPlaceAsAChapter() {
        val place = inChapter(pagePlace(5, 11), chapters[1])
        assertEquals(1, chapterAt(place, chapters))
        assertEquals(5, pageAt(place))
        assertEquals(1.5 / 4, place.locations.totalProgression!!, 1e-9)
    }

    @Test
    fun tallPagesAreCutIntoPiecesThatFitTogether() {
        val strips = strips(listOf(800 to 10_003, null, 1600 to 800), width = 1080, screen = 2000)
        assertEquals(10_003, strips.filter { it.page == 0 }.sumOf { it.rows })
        assertEquals((10_003 * 1080 / 800f).toInt(), strips.filter { it.page == 0 }.sumOf { it.height })
        assertTrue(strips.all { it.height <= 2000 })
        assertEquals(0, strips.single { it.page == 1 }.rows)
        assertEquals(540, strips.single { it.page == 2 }.height)
    }

    @Test
    fun aPageThatIsNoMoreThanALineIsNotCut() {
        assertEquals(1, strips(listOf(1 to 1_000_000), width = 1080, screen = 2000).size)
    }

    @Test
    fun aPlaceInATallPageIsFoundAgain() {
        val strips = strips(listOf(800 to 900, 800 to 10_000), width = 1080, screen = 2000)
        val (page, within) = placeAt(strips, index = 3, offset = 700)
        assertEquals(1, page)
        val (index, offset) = stripAt(strips, page, within)
        assertEquals(3, index)
        assertEquals(700.0, offset.toDouble(), 1.0)
        assertEquals(1 to 0, stripAt(strips, 1, 0.0))
    }
}
