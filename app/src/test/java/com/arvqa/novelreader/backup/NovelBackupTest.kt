package com.arvqa.novelreader.backup

import android.app.Application
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.isFollowed
import com.arvqa.novelreader.offline.ChapterLink
import com.arvqa.novelreader.offline.FakeOfflineDao
import com.arvqa.novelreader.offline.mergeChapters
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
    )

    @Test
    fun aNovelComesBackAsItWas() {
        assertEquals(saved, novelFrom(saved.toJson()))
        val unread = saved.copy(title = null, status = null, placeUrl = null, placeTitle = null, placeMode = null, placeText = null, placePercent = 0f, readAt = null)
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
    fun aNovelWithoutAnIndexTakesItsChaptersAlong() {
        val chapter = "https://a.example/n/chapter-5"
        val id = dao.insertNovel(saved.copy(indexUrl = chapter))
        dao.insertChapters(mergeChapters(id, emptyList(), listOf(ChapterLink(chapter, "Five"), ChapterLink("https://a.example/n/chapter-6", "Six"))))
        val json = JSONObject(savedNovels(dao).single().toString())
        val restored = FakeOfflineDao()
        mergeNovel(restored, novelFrom(json), chaptersFrom(json))
        assertTrue(restored.isFollowed(restored.novels.getValue(1)))
        assertEquals(listOf("Five", "Six"), restored.rows.values.map { it.title })
        // Again, or on a phone that has the novel with its index, it stays one novel.
        mergeNovel(restored, novelFrom(json), chaptersFrom(json))
        assertEquals(1, restored.novels.size)
        assertTrue(!savedNovels(FakeOfflineDao().apply { insertNovel(saved) }).single().has("chapters"))
    }
}
