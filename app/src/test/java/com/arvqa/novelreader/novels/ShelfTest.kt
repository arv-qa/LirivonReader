package com.arvqa.novelreader.novels

import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.offline.FakeOfflineDao
import com.arvqa.novelreader.offline.FakeSite
import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import com.arvqa.novelreader.offline.FakeSite.Companion.indexHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTest {
    private val site = FakeSite()
    private val dao = FakeOfflineDao()
    private val shelf = Shelf(dao, site.load) { it() }
    private val index = "$SITE/lantern"

    private fun add(address: String = index, chapterUrl: String? = null) = shelf.add(address, chapterUrl = chapterUrl)

    @Test
    fun addingReadsTheTitleAndTheListButNoChapter() {
        site.put(index, indexHtml(1..40))
        assertEquals(Added.Novel(1, already = false, placed = true), add())
        val novel = dao.novels.values.single()
        assertEquals("The Lantern Archive", novel.title)
        assertTrue(novel.onShelf)
        assertNull(novel.placeUrl)
        assertEquals((1..40).map(::chapterUrl), dao.rows.values.map { it.url })
        assertTrue(dao.rows.values.all { it.state == ChapterState.Skipped })
        assertEquals(listOf(index), site.loads)
    }

    @Test
    fun theSameIndexAgainOpensTheNovelHere() {
        site.put(index, indexHtml(1..5))
        add()
        assertEquals(Added.Novel(1, already = true, placed = true), add("http://NOVELS.example/lantern?utm_source=x"))
        // The same chapters listed at another address are the same novel.
        site.put("$SITE/lantern/toc", indexHtml(1..6))
        assertEquals(Added.Novel(1, already = true, placed = true), add("$SITE/lantern/toc"))
        assertEquals(1, dao.novels.size)
        assertEquals(6, dao.rows.size)
    }

    @Test
    fun aNovelOnlyCheckedForADownloadGoesOnTheShelfWhenAdded() {
        site.put(index, indexHtml(1..5))
        add()
        dao.novels[1] = dao.novels.getValue(1).copy(onShelf = false)
        assertEquals(Added.Novel(1, already = false, placed = true), add())
        assertTrue(dao.novels.getValue(1).onShelf)
    }

    @Test
    fun aChapterLeadsToItsIndexAndBecomesThePlace() {
        site.chapter(chapterUrl(3), "Chapter 3", "<a href='/lantern/'>The Lantern Archive</a>")
        site.put("$SITE/lantern/", indexHtml(1..5))
        assertEquals(Added.Novel(1, already = false, placed = true), add(chapterUrl(3)))
        assertEquals(chapterUrl(3), dao.novels.getValue(1).placeUrl)
        assertEquals("$SITE/lantern/", dao.novels.getValue(1).indexUrl)
    }

    @Test
    fun aChapterWithoutALinkToItsIndexAsksForOne() {
        site.chapter(chapterUrl(3), "Chapter 3", "<a href='/lantern/chapter-4'>Next</a>")
        assertEquals(Added.NeedsIndex, add(chapterUrl(3)))
        site.put(index, indexHtml(1..5))
        assertEquals(Added.Novel(1, already = false, placed = true), add(chapterUrl = chapterUrl(3)))
        assertEquals(chapterUrl(3), dao.novels.getValue(1).placeUrl)
        assertEquals(false, (add(chapterUrl = "$SITE/other/chapter-1") as Added.Novel).placed)
        assertEquals(chapterUrl(3), dao.novels.getValue(1).placeUrl)
    }

    @Test
    fun pagesThatCantBeReadSayWhy() {
        assertTrue((add("$SITE/gone") as Added.Failed).reason.contains("doesn't exist"))
        site.put("$SITE/about", "<html><title>About</title><body>Hello</body></html>")
        assertTrue((add("$SITE/about") as Added.Failed).reason.contains("No chapter list"))
        assertTrue(dao.novels.isEmpty())
    }

    @Test
    fun onlyAListedChapterMovesThePlace() {
        site.put(index, indexHtml(1..5))
        add()
        shelf.savePlace(chapterUrl(2) + "?utm_source=x#top", "Two", BrowseMode.Clean, "The lanterns thinned", 0.34f, now = 9)
        val placed = dao.novels.getValue(1)
        assertEquals(chapterUrl(2), placed.placeUrl)
        assertEquals("Clean", placed.placeMode)
        assertEquals("The lanterns thinned", placed.placeText)
        assertEquals(0.34f, placed.placePercent)
        for (other in listOf("$SITE/", "$SITE/login", index, "$SITE/ashes/chapter-9")) shelf.savePlace(other, null, BrowseMode.Normal, null, 0.9f)
        assertEquals(placed, dao.novels.getValue(1))
    }

    @Test
    fun aPageSetAsThePlaceByHandKeepsIt() {
        site.put(index, indexHtml(1..5))
        add()
        dao.setPlace(1, "$SITE/lantern/extra", "Extra", "Normal", null, 0f, 1)
        assertEquals(0, shelf.find("$SITE/lantern/extra")!!.number)
        shelf.savePlace("$SITE/lantern/extra", "Extra", BrowseMode.Normal, null, 0.5f)
        assertEquals(0.5f, dao.novels.getValue(1).placePercent)
    }

    @Test
    fun refreshAddsNewChaptersAndKeepsSavedOnes() {
        site.put(index, indexHtml(1..5))
        add()
        dao.rows[1] = dao.rows.getValue(1).copy(state = ChapterState.Verified, sha256 = "x")
        site.put(index, indexHtml(1..7))
        assertEquals(2, shelf.refresh(1))
        assertEquals(7, dao.rows.size)
        assertEquals("x", dao.rows.getValue(1).sha256)
        assertEquals(7, shelf.find(chapterUrl(7))!!.number)
        site.put(index, "", status = 500)
        assertNull(shelf.refresh(1))
        assertEquals(7, dao.rows.size)
    }

    @Test
    fun aNovelFromBeforeVersion7TakesItsReaderPlaceAndStatus() {
        site.put(index, indexHtml(1..5))
        dao.progress += ChapterProgress(chapterUrl(2), "novels.example", "Site", "Chapter 2", 4, 0.2f, 10)
        dao.progress += ChapterProgress(chapterUrl(4), "novels.example", "Site", "Chapter 4", 4, 0.6f, 20)
        dao.statuses["novels.example" to "Site"] = "OnHold"
        add()
        val novel = dao.novels.getValue(1)
        assertEquals(chapterUrl(4), novel.placeUrl)
        assertEquals("Reader", novel.placeMode)
        assertEquals(0.6f, novel.placePercent)
        assertEquals("OnHold", novel.status)
        // Not again once it has a place.
        dao.setPlace(1, chapterUrl(5), null, "Clean", null, 0f, 30)
        dao.adoptProgress()
        assertEquals(chapterUrl(5), dao.novels.getValue(1).placeUrl)
    }

    @Test
    fun anIndexPageIsKnownByItsChapters() {
        site.put(index, indexHtml(1..5))
        add()
        assertEquals(1L, shelf.ownerOf((3..8).map(::chapterUrl).take(4))?.id)
        assertNull(shelf.ownerOf((5..12).map(::chapterUrl)))
    }
}
