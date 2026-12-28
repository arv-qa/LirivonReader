package com.arvqa.novelreader.novels

import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.NovelCounts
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
    fun rowsShowEachNumberOnce() {
        assertEquals("20. The Ferryman", rowTitle(21, "Chapter 20: The Ferryman"))
        assertEquals("Chapter 20", rowTitle(20, "Chapter 20"))
        assertEquals("1. Prologue", rowTitle(1, "Prologue"))
        assertEquals("4. Chapter 4", rowTitle(4, null))
        assertNull(splitChapter("Chapters of iron"))
    }

    @Test
    fun tilesPassOverArticles() {
        assertEquals(listOf("L", "Q", "A", "?"), listOf("The Lantern Road", "A Quiet Cultivator", "Ashes", "…").map(::initialOf))
    }
}
