package com.arvqa.novelreader.backup

import android.app.Application
import androidx.room.Room
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.Finished
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.ReadingSession
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ReadingKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The reading stats in a backup, with a real database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StatsBackupTest {
    private val app = RuntimeEnvironment.getApplication()
    private val database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
    private val settings = Settings(app)
    private val session = ReadingSession(1000, 61_000, 20_000, ReadingKind.Comic, "abc", "Tide", readMs = 40_000, listenedMs = 20_000, amount = 7)
    private val finished = Finished("abc/One", ReadingKind.Comic, "abc", whole = false, day = 20_000, finishedAt = 60_000)

    @Test
    fun restoringTwiceCountsNothingTwice() = runBlocking {
        val stats = database.stats()
        stats.save(session)
        stats.finish(finished)
        settings.minutesGoal = 30
        val backup = exportBackup(database, settings)

        settings.minutesGoal = 0
        // The session went on, and the chapter was finished again.
        stats.save(session.copy(endedAt = 91_000, readMs = 70_000))
        stats.finish(finished.copy(finishedAt = 90_000))
        repeat(2) { importBackup(database, settings, backup) }
        assertEquals(70_000L, stats.sessions().first().single().readMs)
        assertEquals(listOf(finished), stats.finished().first())
        assertEquals(30, settings.minutesGoal)

        stats.clearSessions()
        stats.clearFinished()
        repeat(2) { importBackup(database, settings, backup) }
        assertEquals(listOf(session), stats.sessions().first())
        assertEquals(listOf(finished), stats.finished().first())
    }

    @Test
    fun aBackupWithoutStatsKeepsThem() = runBlocking {
        database.stats().save(session)
        val old = JSONObject(exportBackup(database, settings)).apply {
            remove("reading_sessions")
            remove("finished")
        }
        importBackup(database, settings, old.toString())
        assertEquals(listOf(session), database.stats().sessions().first())
    }

    @Test
    fun aNovelKeepsTheStatsFromBeforeItWasAdded() = runBlocking {
        val index = "https://a.example/1"
        val stats = database.stats()
        stats.save(session.copy(kind = ReadingKind.WebNovel, item = "a.example/Lantern"))
        stats.save(session.copy(startedAt = 2000, kind = ReadingKind.WebNovel, item = "a.example/Other"))
        stats.finish(finished.copy(part = index, kind = ReadingKind.WebNovel, item = "a.example/Lantern"))
        database.chapterProgress().save(ChapterProgress(index, "a.example", "Lantern", null, 3, 0.5f, 9))
        val id = database.offline().insertNovel(OfflineNovel(title = "Lantern", siteDomain = "a.example", indexUrl = index, updatedAt = 1, onShelf = true))
        database.offline().insertChapters(listOf(OfflineChapter(novelId = id, url = index, listOrder = 0, title = "One")))
        stats.adoptSessions(index)
        stats.adoptFinished(index)
        assertEquals(listOf(index, "a.example/Other"), stats.sessions().first().map { it.item })
        assertEquals(index, stats.finished().first().single().item)
    }
}
