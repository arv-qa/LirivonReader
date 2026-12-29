package com.arvqa.novelreader.novels

import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.library.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShelfItemTest {
    private fun counts(id: Long, title: String, total: Int, number: Int, verified: Int = 0, status: String? = null, readAt: Long? = null, onShelf: Boolean = true) =
        NovelCounts(
            OfflineNovel(
                id = id, title = title, siteDomain = "a.example", indexUrl = "https://a.example/$id", updatedAt = id, onShelf = onShelf, status = status,
                placeUrl = if (number > 0) "https://a.example/$id/$number" else null, placeTitle = "Chapter $number: The Ferryman", placePercent = 0.34f, readAt = readAt,
            ),
            total, verified, 0, 0, 0, number,
        )

    private val lantern = counts(1, "The Lantern Road", 1500, 20, verified = 40, readAt = 50)
    private val winter = counts(2, "Winter Court", 310, 0, status = "PlanToRead")
    private val read = ChapterProgress("https://b.example/3", "b.example", "A Quiet Cultivator", "Chapter 3", 1, 0.5f, 60)
    private val items = shelfItems(listOf(lantern, winter, counts(3, "Checked", 9, 0, onShelf = false)), listOf(read), mapOf(("b.example" to "A Quiet Cultivator") to ReadingStatus.OnHold))

    @Test
    fun linesSayWhereTheReaderIs() {
        assertEquals(
            listOf("Chapter 20 of 1,500 · 40 saved · Reading", "Not started · 310 chapters · Plan to Read", "Chapter 3 · On Hold"),
            items.map { it.line },
        )
        assertEquals("Chapter 20 · The Ferryman", items[0].chapter)
    }

    @Test
    fun theShelfIsFilteredAndSorted() {
        assertEquals(listOf("A Quiet Cultivator", "The Lantern Road", "Winter Court"), shown(items, "", null, NovelSort.LastRead).map { it.title })
        assertEquals(listOf("Winter Court", "The Lantern Road", "A Quiet Cultivator"), shown(items, "", null, NovelSort.Added).map { it.title })
        assertEquals(listOf("The Lantern Road"), shown(items, "ferryman lantern", null, NovelSort.Title).map { it.title })
        assertEquals(listOf("Winter Court"), shown(items, "", ReadingStatus.PlanToRead, NovelSort.Title).map { it.title })
    }

    @Test
    fun goesOnWithTheNovelReadLast() {
        assertEquals("A Quiet Cultivator", lastRead(items)?.title)
        assertNull(lastRead(shelfItems(listOf(winter), emptyList(), emptyMap())))
    }

    @Test
    fun rowsShowEachNumberOnce() {
        assertEquals("20. The Ferryman", rowTitle(21, "Chapter 20: The Ferryman", "u"))
        assertEquals("Chapter 20", rowTitle(20, "Chapter 20", "u"))
        assertEquals("1. Prologue", rowTitle(1, "Prologue", "u"))
        assertEquals("4. Chapter 4", rowTitle(4, null, "u"))
        assertNull(splitChapter("Chapters of iron"))
        // In a list of the chapters opened, a place isn't the chapter's number.
        assertEquals("Prologue", rowTitle(null, "Prologue", "u"))
        assertEquals("Chapter 57", rowTitle(null, "", "https://a.example/lantern/chapter-57"))
    }

    @Test
    fun aListOfTheChaptersOpenedHasNoTotal() {
        val item = shelfItems(listOf(lantern.copy(number = 3, followed = true)), emptyList(), emptyMap()).single()
        assertEquals("Chapter 20 · The Ferryman · 40 saved · Reading", item.line)
        val unnamed = lantern.copy(novel = lantern.novel.copy(placeTitle = "Prologue"), number = 3, followed = true)
        assertEquals("Prologue", shelfItems(listOf(unnamed), emptyList(), emptyMap()).single().chapter)
    }

    @Test
    fun chaptersAreSorted() {
        // Listed in the novel's order; added as 3, 1, 4, 2.
        val chapters = listOf(1 to 2L, 2 to 4L, 3 to 1L, 4 to 3L).map { (n, id) -> OfflineChapter(id = id, novelId = 1, url = "$n", listOrder = n, title = null) }
        fun order(sort: ChapterSort) = sorted(chapters, sort, mapOf("2" to 50L, "4" to 90L)) { it.url == "3" }.joinToString("") { it.url }
        assertEquals(listOf("1234", "4321", "4213", "2413", "3124"), ChapterSort.entries.map(::order))
    }

    @Test
    fun tilesPassOverArticles() {
        assertEquals(listOf("L", "Q", "A", "?"), listOf("The Lantern Road", "A Quiet Cultivator", "Ashes", "…").map(::initialOf))
    }
}
