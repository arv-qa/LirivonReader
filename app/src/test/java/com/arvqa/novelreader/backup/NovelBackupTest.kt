package com.arvqa.novelreader.backup

import android.app.Application
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.offline.FakeOfflineDao
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** On a simulated Android, for its JSON. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NovelBackupTest {
    private val dao = FakeOfflineDao()
    private val saved = OfflineNovel(
        title = "The Lantern Road", siteDomain = "a.example", indexUrl = "https://a.example/i", updatedAt = 1, onShelf = true, status = "Completed",
        placeUrl = "https://a.example/9", placeTitle = "Nine", placeMode = "Clean", placeText = "text", placePercent = 0.5f, readAt = 50,
        pageUrl = "https://a.example/n", siteStatus = "Hiatus",
    )

    @Test
    fun aNovelComesBackAsItWas() {
        assertEquals(saved, novelFrom(saved.toJson()))
        val unread = saved.copy(title = null, status = null, placeUrl = null, placeTitle = null, placeMode = null, placeText = null, placePercent = 0f, readAt = null, pageUrl = null, siteStatus = null)
        assertEquals(unread, novelFrom(unread.toJson()))
    }

    @Test
    fun aNovelHereKeepsTheNewestPlaceAndItsStatus() {
        dao.add(saved.copy(onShelf = false, status = "Reading", placeUrl = "https://a.example/2", readAt = 60))
        mergeNovel(dao, saved)
        assertTrue(dao.novels.getValue(1).onShelf)
        assertEquals("https://a.example/2", dao.novels.getValue(1).placeUrl)
        assertEquals("Reading", dao.novels.getValue(1).status)
        mergeNovel(dao, saved.copy(readAt = 70))
        assertEquals("https://a.example/9", dao.novels.getValue(1).placeUrl)
        assertEquals(1, dao.novels.size)
    }

    @Test
    fun aNovelTakesItsChaptersAlong() {
        fun chapter(n: Int) = "https://a.example/n/chapter-$n"
        val id = dao.insertNovel(saved)
        dao.insertChapters(listOf(5, 6).map { OfflineChapter(novelId = id, url = chapter(it), listOrder = it, title = "Chapter $it") })
        val json = JSONObject(savedNovels(dao).single().toString())
        val restored = FakeOfflineDao()
        // Twice, it stays one novel.
        repeat(2) { mergeNovel(restored, novelFrom(json), chaptersFrom(json)) }
        assertEquals(listOf("Chapter 5", "Chapter 6"), restored.rows.values.map { it.title })
        assertEquals(1, restored.novels.size)

        // On a phone that has the novel from another chapter, the lists become one.
        val other = FakeOfflineDao()
        other.insertNovel(saved.copy(indexUrl = chapter(4)))
        other.insertChapters(listOf(4, 6, 7).map { OfflineChapter(novelId = 1, url = chapter(it), listOrder = it, title = "Chapter $it") })
        mergeNovel(other, novelFrom(json), chaptersFrom(json))
        assertEquals(1, other.novels.size)
        assertEquals((4..7).map(::chapter), other.rows.values.sortedBy { it.listOrder }.map { it.url })
    }
}
