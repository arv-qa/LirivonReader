package com.arvqa.novelreader.novels

import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.DownloadIntent
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.OpenedPage
import com.arvqa.novelreader.offline.FakeOfflineDao
import com.arvqa.novelreader.offline.FakeSite
import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import com.arvqa.novelreader.offline.FakeSite.Companion.indexHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTest {
    private val site = FakeSite()
    private val dao = FakeOfflineDao()
    private val covers = ArrayList<List<String>>()
    private val shelf = Shelf(dao, site.load, { _, addresses, _ -> covers += addresses; addresses.isNotEmpty() }) { it() }
    private val index = "$SITE/lantern"

    private fun add(n: Int) = shelf.add(chapterUrl(n))

    private fun kind(n: Int) = pageKind(site.pages.getValue(chapterUrl(n)).html, chapterUrl(n)) as PageKind.Chapter

    /** Opens chapter [n], as a tab reading novel [reading] does, and returns the novel it joined. */
    private fun open(n: Int, reading: Long? = 1): Long? = shelf.novelOf(chapterUrl(n), kind(n), reading)?.id?.also { shelf.grow(chapterUrl(n), kind(n), it) }

    private fun urls() = dao.rows.values.sortedBy { it.listOrder }.map { it.url }

    private fun chapters(vararg numbers: Int) = numbers.map(::chapterUrl)

    /** A novel from before lists were made of the chapters opened, with chapters [numbers] from its index. */
    private fun indexed(numbers: IntRange) {
        dao.add(OfflineNovel(title = "The Lantern Archive", siteDomain = "novels.example", indexUrl = index, updatedAt = 0, onShelf = true))
        numbers.forEach { dao.add(OfflineChapter(novelId = 1, url = chapterUrl(it), listOrder = it, title = "Chapter $it")) }
    }

    @Test
    fun aNovelStartsWithTheChapterItIsAddedFrom() {
        site.linked(1..9)
        assertEquals(Added.Novel(1, already = false), add(3))
        val novel = dao.novels.getValue(1)
        assertTrue(novel.onShelf)
        assertEquals(chapterUrl(3), novel.placeUrl)
        assertEquals(chapters(3), urls())
        // Its index isn't read, nor any other chapter.
        assertEquals(chapters(3), site.loads)
        assertEquals(Added.Novel(1, already = true), shelf.add("http://NOVELS.example/lantern/chapter-3?utm_source=x"))
        assertEquals(1, dao.novels.size)
    }

    @Test
    fun theChaptersOpenedBeforeAreListedToo() {
        site.linked(1..9)
        dao.openedPages += OpenedPage(chapterUrl(5) + "?utm_source=x", "Chapter 5: Low Tide | The Lantern Archive", 30)
        dao.openedPages += OpenedPage(chapterUrl(2), null, 10)
        dao.openedPages += OpenedPage(chapterUrl(5), "Chapter 5", 20)
        dao.openedPages += OpenedPage(chapterUrl(5) + "/2", "Chapter 5: Low Tide", 40)
        for (other in listOf(index, "$SITE/", "$SITE/lantern/reviews", "$SITE/salt/chapter-4", "https://other.example/lantern/chapter-4")) dao.openedPages += OpenedPage(other, "Lantern", 50)
        add(3)
        assertEquals(chapters(2, 3, 5), urls())
        assertEquals("Chapter 5", dao.chapter(chapterUrl(5))!!.title)
    }

    @Test
    fun aPageThatIsNotAChapterAddsNothing() {
        site.put(index, indexHtml(1..40))
        assertEquals(Added.NotAChapter, shelf.add(index))
        assertTrue((shelf.add("$SITE/gone") as Added.Failed).reason.contains("doesn't exist"))
        assertTrue(dao.novels.isEmpty())
    }

    @Test
    fun chaptersStayInOrderHoweverTheyAreOpened() {
        site.linked(1..40)
        add(20)
        for (n in listOf(21, 35, 3, 34, 4, 22, 1)) assertEquals(1L, open(n))
        assertEquals(chapters(1, 3, 4, 20, 21, 22, 34, 35), urls())
        // Again, it stays where it is.
        assertFalse(shelf.grow(chapterUrl(3), kind(3), 1))
        assertEquals(2, shelf.find(chapterUrl(3))!!.number)
    }

    @Test
    fun chaptersWithoutNumbersGoBesideTheOnesTheyLinkTo() {
        fun page(name: String, prev: String?, next: String?) = PageKind.Chapter("Lantern", name, prev?.let { "$SITE/lantern/$it" }, next?.let { "$SITE/lantern/$it" })
        dao.add(OfflineNovel(title = "Lantern", siteDomain = "novels.example", indexUrl = "$SITE/lantern/b", updatedAt = 0, onShelf = true))
        shelf.grow("$SITE/lantern/b", page("The Ferryman", "a", "c"), 1)
        shelf.grow("$SITE/lantern/d", page("Low Tide", "c", null), 1)
        shelf.grow("$SITE/lantern/a", page("Prologue", null, "b"), 1)
        shelf.grow("$SITE/lantern/c", page("Salt", "b", "d"), 1)
        assertEquals("abcd".map { "$SITE/lantern/$it" }, urls())
    }

    @Test
    fun aChapterJoinsItsOwnNovelOnly() {
        site.linked(1..9)
        add(1)
        assertEquals(1L, open(7, reading = null))
        site.chapter("$SITE/salt/chapter-2", "Chapter 2")
        assertEquals(Added.Novel(2, already = false), shelf.add("$SITE/salt/chapter-2"))
        assertEquals(1L, open(8, reading = 2))
        site.chapter("$SITE/ashes/chapter-9", "Chapter 9")
        assertNull(shelf.novelOf("$SITE/ashes/chapter-9", pageKind(site.pages.getValue("$SITE/ashes/chapter-9").html, "$SITE/ashes/chapter-9") as PageKind.Chapter, 1))
    }

    @Test
    fun aFurtherPageOfAChapterIsNotListed() {
        val second = chapterUrl(1) + "/2"
        site.chapter(chapterUrl(1), "Chapter 1", "<a href='/lantern/chapter-1/2'>Next</a>")
        site.chapter(second, "Chapter 1", "<a href='/lantern/chapter-2'>Next</a>")
        site.chapter(chapterUrl(2), "Chapter 2", "<a href='/lantern/chapter-1/2'>Previous</a>")
        add(1)
        val page = pageKind(site.pages.getValue(second).html, second) as PageKind.Chapter
        assertEquals(1L, shelf.novelOf(second, page, 1)?.id)
        assertFalse(shelf.grow(second, page, 1))
        assertEquals(second, shelf.beside(chapterUrl(1), kind(1)).second)
        assertEquals(true, shelf.hasNext(1))
        open(2)
        assertEquals(chapters(1, 2), urls())
    }

    @Test
    fun nextFollowsThePageAcrossAGapInTheList() {
        site.linked(1..9)
        add(3)
        open(9)
        assertTrue(shelf.leadsOn(chapterUrl(3)))
        assertEquals(chapterUrl(2) to chapterUrl(4), shelf.beside(chapterUrl(3), kind(3)))
        // Without a link on the page, Next doesn't jump to chapter 9 either.
        assertEquals(null to null, shelf.beside(chapterUrl(3), null))
        open(4)
        assertEquals(chapterUrl(4), shelf.beside(chapterUrl(3), null).second)
    }

    @Test
    fun aNovelWithAListFromItsIndexKeepsItAndGrows() {
        indexed(1..5)
        site.linked(1..8)
        assertFalse(shelf.leadsOn(chapterUrl(3)))
        assertEquals(chapterUrl(4) to chapterUrl(6), shelf.beside(chapterUrl(5), kind(5)))
        assertEquals(1L, open(6, reading = null))
        assertEquals(chapters(1, 2, 3, 4, 5, 6), urls())
        assertEquals(Added.Novel(1, already = true), shelf.add(index))
        assertEquals(Added.Novel(1, already = true), add(7))
        assertEquals(chapters(1, 2, 3, 4, 5, 6, 7), urls())
        assertEquals(1, dao.novels.size)
    }

    @Test
    fun aNovelFromAnOldBackupTakesTheFirstChapterOpenedInIt() {
        dao.add(OfflineNovel(title = "Lantern", siteDomain = "novels.example", indexUrl = index, updatedAt = 0, onShelf = true))
        site.linked(1..5)
        assertNull(open(3, reading = null))
        assertEquals(1L, open(3))
        assertEquals(chapters(3), urls())
    }

    @Test
    fun checkingForNewTellsButListsNothing() {
        site.linked(1..5)
        add(4)
        assertEquals(true, shelf.hasNext(1))
        open(5)
        assertEquals(false, shelf.hasNext(1))
        assertEquals(chapters(4, 5), urls())
        // The last chapter's Next leads to a page without a chapter.
        site.chapter(chapterUrl(5), "Chapter 5", "<a href='/lantern/chapter-6'>Next</a>")
        site.put(chapterUrl(6), "<html><body><h1>Coming soon</h1></body></html>")
        assertEquals(false, shelf.hasNext(1))
        site.put(chapterUrl(6), "", status = 500)
        assertNull(shelf.hasNext(1))
        assertNull(shelf.refreshing)
    }

    @Test
    fun onlyAListedChapterMovesThePlace() {
        indexed(1..5)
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
        indexed(1..5)
        dao.setPlace(1, "$SITE/lantern/extra", "Extra", "Normal", null, 0f, 1)
        assertEquals(0, shelf.find("$SITE/lantern/extra")!!.number)
        shelf.savePlace("$SITE/lantern/extra", "Extra", BrowseMode.Normal, null, 0.5f)
        assertEquals(0.5f, dao.novels.getValue(1).placePercent)
    }

    @Test
    fun aNovelFromBeforeVersion7TakesItsReaderPlaceAndStatus() {
        indexed(1..5)
        dao.progress += ChapterProgress(chapterUrl(2), "novels.example", "Site", "Chapter 2", 4, 0.2f, 10)
        dao.progress += ChapterProgress(chapterUrl(4), "novels.example", "Site", "Chapter 4", 4, 0.6f, 20)
        dao.statuses["novels.example" to "Site"] = "OnHold"
        dao.adoptProgress()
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

    private val novelPage = "<html><head><meta property='og:image' content='/lantern.jpg'></head><body><p>Status: Hiatus</p><div class='desc-text'>A boy lights the lanterns of a road that nobody walks.</div></body></html>"

    @Test
    fun theNovelsOwnPageGivesItsCoverAndStatus() {
        site.linked(1..2, extra = "<a href='/lantern'>The Lantern Archive</a>")
        site.put(index, novelPage)
        add(1)
        shelf.readDetails(1, now = 7)
        assertEquals(listOf(listOf("$SITE/lantern.jpg")), covers)
        with(dao.novels.getValue(1)) {
            assertEquals(index, pageUrl)
            assertEquals("Hiatus", siteStatus)
            assertEquals("A boy lights the lanterns of a road that nobody walks.", summary)
            assertEquals(7L, coverAt)
        }
        // What was known stays when the page can't be read or says nothing.
        site.put(index, "<html><body>Back soon</body></html>", status = 503)
        shelf.readDetails(1, now = 9)
        site.put(index, "<html><body>New look</body></html>")
        shelf.readDetails(1, now = 9)
        assertEquals("Hiatus", dao.novels.getValue(1).siteStatus)
        assertEquals(7L, dao.novels.getValue(1).coverAt)
    }

    @Test
    fun aNovelFromBeforeGetsItsPageWhenCheckedForNewChapters() {
        site.linked(1..2)
        add(2)
        shelf.readDetails(1)
        assertNull(dao.novels.getValue(1).pageUrl)
        assertEquals(chapters(2), site.loads)
        site.linked(1..2, extra = "<a href='/lantern'>The Lantern Archive</a>")
        assertEquals(false, shelf.hasNext(1))
        assertEquals(index, dao.novels.getValue(1).pageUrl)
    }

    @Test
    fun aNovelWithAnIndexGetsItsDetailsFromThere() {
        indexed(1..3)
        site.put(index, novelPage)
        shelf.readDetails(1)
        assertEquals("Hiatus", dao.novels.getValue(1).siteStatus)
    }

    @Test
    fun aChapterIsNewOnceACheckFoundNoneThereBefore() {
        fun isNew() = dao.novels.getValue(1).let { it.endUrl != null && it.endUrl == it.ledOnUrl }
        site.linked(1..3)
        add(2)
        // The reader hasn't come to the end, so another chapter is no news.
        shelf.hasNext(1)
        assertFalse(isNew())
        open(3)
        shelf.hasNext(1)
        assertFalse(isNew())
        site.linked(1..4)
        shelf.hasNext(1)
        assertTrue(isNew())
        // Still so when checked again.
        shelf.hasNext(1)
        assertTrue(isNew())
    }

    @Test
    fun refreshingAllReadsEveryNovelAgain() {
        val link = "<a href='/lantern'>The Lantern Archive</a>"
        site.linked(1..2, extra = link)
        site.put(index, novelPage)
        add(2)
        dao.add(OfflineNovel(title = "Gone", siteDomain = "novels.example", indexUrl = "$SITE/gone", updatedAt = 0, onShelf = true))
        assertEquals("Refreshed 1 novel · 1 couldn't be read", shelf.refreshEach())
        assertEquals("Hiatus", dao.novels.getValue(1).siteStatus)
        site.linked(1..3, extra = link)
        assertEquals("Refreshed 1 novel · 1 with a new chapter · 1 couldn't be read", shelf.refreshEach())
        // The chapter is known to lead on now, so only the novel's own page is loaded.
        site.loads.clear()
        shelf.refreshEach()
        assertEquals(listOf(index, "$SITE/gone"), site.loads)
    }

    private val moved = "https://lanterns.example"

    /** Reads chapter 2 of a list of 1, 2 and 5. */
    private fun reading() {
        site.linked(1..5, extra = "<a href='/lantern'>The Lantern Archive</a>")
        add(1)
        open(2)
        open(5)
        shelf.savePlace(chapterUrl(2), null, BrowseMode.Clean, "The lanterns thinned", 0.34f)
        dao.setPage(1, index)
        site.loads.clear()
    }

    @Test
    fun aSiteThatMovedTakesTheWholeNovelAlong() {
        reading()
        dao.rows[3] = dao.rows.getValue(3).copy(state = ChapterState.Verified, sha256 = "x")
        for (n in 1..5) site.chapter("$moved/lantern/chapter-$n", "Chapter $n", "<a href='/lantern'>The Lantern Archive</a>")
        site.put("$moved/lantern", novelPage)
        assertTrue(shelf.changeAddress(1, "$moved/lantern") is Readdressed.Done)
        assertEquals(listOf(1, 2, 5).map { "$moved/lantern/chapter-$it" }, urls())
        with(dao.novels.getValue(1)) {
            assertEquals("lanterns.example", siteDomain)
            assertEquals("$moved/lantern/chapter-1", indexUrl)
            assertEquals("$moved/lantern", pageUrl)
            assertEquals("$moved/lantern/chapter-2", placeUrl)
            assertEquals("The lanterns thinned", placeText)
            assertEquals(0.34f, placePercent)
        }
        assertEquals(ChapterState.Verified, dao.rows.getValue(3).state)
        assertEquals("$moved/lantern/chapter-5", dao.moved[chapterUrl(5)])
        // Only the page given and the reader's chapter are looked at.
        assertEquals(listOf("$moved/lantern", "$moved/lantern/chapter-2"), site.loads)
    }

    @Test
    fun aChapterUnderTheNovelsNewNameMovesThemAllToo() {
        reading()
        for (n in 1..5) site.chapter("$SITE/lantern-archive/chapter-$n", "Chapter $n")
        assertTrue(shelf.changeAddress(1, "$SITE/lantern-archive/chapter-4") is Readdressed.Done)
        assertEquals(listOf(1, 2, 5).map { "$SITE/lantern-archive/chapter-$it" }, urls())
        assertEquals("$SITE/lantern-archive/chapter-2", dao.novels.getValue(1).placeUrl)
    }

    @Test
    fun onAnotherSiteTheReaderGoesOnFromTheChapterGiven() {
        reading()
        val other = "https://other.example/b/77"
        site.chapter("$other/ch-2-salt", "Chapter 2: Salt", "<a href='/b/77/ch-3-low-tide'>Next</a>")
        site.chapter("$other/ch-3-low-tide", "Chapter 3: Low Tide", "<a href='/b/77/ch-2-salt'>Previous</a>")
        assertTrue(shelf.changeAddress(1, "$other/ch-2-salt") is Readdressed.Done)
        // The same chapter keeps the place in it.
        assertEquals(listOf(chapterUrl(1), "$other/ch-2-salt", chapterUrl(5)), urls())
        assertEquals("$other/ch-2-salt", dao.novels.getValue(1).placeUrl)
        assertEquals(0.34f, dao.novels.getValue(1).placePercent)
        assertEquals("other.example", dao.novels.getValue(1).siteDomain)
        val next = pageKind(site.pages.getValue("$other/ch-3-low-tide").html, "$other/ch-3-low-tide") as PageKind.Chapter
        assertEquals(1L, shelf.novelOf("$other/ch-3-low-tide", next, null)?.id)
        // One the list doesn't have starts at its top.
        site.chapter("https://third.example/x/chapter-4", "Chapter 4")
        assertTrue(shelf.changeAddress(1, "https://third.example/x/chapter-4") is Readdressed.Done)
        assertEquals(listOf(chapterUrl(1), "$other/ch-2-salt", "https://third.example/x/chapter-4", chapterUrl(5)), urls())
        assertEquals(0f, dao.novels.getValue(1).placePercent)
    }

    @Test
    fun anAddressThatCannotBeUsedChangesNothing() {
        reading()
        val before = dao.novels.getValue(1)
        site.put("https://other.example/lantern", novelPage)
        assertTrue((shelf.changeAddress(1, "https://other.example/lantern") as Readdressed.Failed).reason.contains("weren't found"))
        assertTrue((shelf.changeAddress(1, "$SITE/gone") as Readdressed.Failed).reason.contains("doesn't exist"))
        site.chapter("$SITE/salt/chapter-2", "Chapter 2")
        shelf.add("$SITE/salt/chapter-2")
        assertTrue(shelf.changeAddress(1, "$SITE/salt/chapter-2") is Readdressed.Failed)
        assertEquals(before, dao.novels.getValue(1))
        dao.setIntent(1, DownloadIntent.Running, null, 0)
        assertTrue((shelf.changeAddress(1, chapterUrl(1)) as Readdressed.Failed).reason.contains("downloading"))
    }

    @Test
    fun theSameSitesPageOnlyChangesWhereTheDetailsComeFrom() {
        reading()
        site.put("$SITE/novel/lantern", novelPage)
        assertTrue(shelf.changeAddress(1, "$SITE/novel/lantern") is Readdressed.Done)
        assertEquals("$SITE/novel/lantern", dao.novels.getValue(1).pageUrl)
        assertEquals(chapters(1, 2, 5), urls())
    }

    @Test
    fun aNovelOnWebNovelIsAddedFromItsOwnPage() {
        val novel = "https://m.webnovel.com/book/2236"
        fun chapter(n: Int) = "<html><head><title>Lantern Chapter $n - Name - WebNovel</title></head><body><h1>Name</h1><div id='content-6$n'>" +
            (1..6).joinToString("") { "<p>Line $it. ${"The lanterns thinned. ".repeat(6)}</p>" } + "</div><a href='/book/2236/6${n + 1}'>Next chapter</a></body></html>"
        val reviews = (1..6).joinToString("") { "<p>Review $it. ${"I like this novel. ".repeat(9)}</p>" }
        site.put(novel, """<html><head><title>Lantern - Eli - WebNovel</title><script type="application/ld+json">{"urlTemplate":"$novel/61"}</script></head><body>$reviews</body></html>""")
        site.put("$novel/61", chapter(1))
        site.put("$novel/62", chapter(2))
        assertEquals(Added.Novel(1, already = false), shelf.add(novel))
        val added = dao.novels.getValue(1)
        assertEquals("Lantern", added.title)
        assertEquals("$novel/61", added.placeUrl)
        assertEquals("Chapter 1: Name", dao.chapter("$novel/61")!!.title)
        assertEquals(novel, added.pageUrl)

        // The next chapter, at its address with names, joins it, and adding the novel again leaves the place alone.
        val next = "https://m.webnovel.com/book/lantern_2236/name_62"
        val kind = pageKind(chapter(2), next) as PageKind.Chapter
        assertEquals(1L, shelf.novelOf(next, kind, 1)?.id)
        shelf.grow(next, kind, 1)
        shelf.savePlace(next, null, BrowseMode.Normal, null, 0.5f)
        assertEquals(Added.Novel(1, already = true), shelf.add(novel))
        assertEquals("$novel/62", dao.novels.getValue(1).placeUrl)
    }
}
