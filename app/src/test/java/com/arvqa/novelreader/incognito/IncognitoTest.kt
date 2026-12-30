package com.arvqa.novelreader.incognito

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.room.Room
import com.arvqa.novelreader.MainActivity
import com.arvqa.novelreader.backup.exportBackup
import com.arvqa.novelreader.backup.importBackup
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.Bookmark
import com.arvqa.novelreader.data.HistoryEntry
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.storage.AppFolder
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAppTask

/** What one mode keeps must never reach the other. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class IncognitoTest {
    private val normal: Context = RuntimeEnvironment.getApplication()
    private val incognito: Context = IncognitoStorage(normal)

    private fun open(context: Context) = Room.databaseBuilder(context, AppDatabase::class.java, NAME).allowMainThreadQueries().build()

    private fun fill(database: AppDatabase, name: String) = runBlocking {
        database.offline().insertNovel(OfflineNovel(title = name, siteDomain = "a.example", indexUrl = "https://a.example/$name", updatedAt = 1, onShelf = true))
        database.books().insert(Book(uri = "content://books/$name", fingerprint = "a".repeat(64), title = name, author = null, addedAt = 1))
        database.bookmarks().save(Bookmark(name, "https://a.example/$name", name, 1))
        database.history().record(HistoryEntry(url = "https://a.example/$name", title = name, visitedAt = System.currentTimeMillis(), mode = "Clean"))
    }

    private fun assertHasOnly(database: AppDatabase, name: String) = runBlocking {
        assertEquals(listOf(name), database.offline().shelved().map { it.title })
        assertEquals(listOf(name), database.books().all().first().map { it.title })
        assertEquals(listOf(name), database.bookmarks().all().first().map { it.title })
        assertEquals(listOf(name), database.history().all().first().map { it.title })
    }

    @Test
    fun eachModeHasALibraryOfItsOwn() {
        val here = open(normal)
        val there = open(incognito)
        fill(here, "normal")
        fill(there, "secret")
        assertHasOnly(here, "normal")
        assertHasOnly(there, "secret")
        here.close()
        there.close()
    }

    @Test
    fun settingsAndTheModeOfEachSiteAreApart() {
        val site = "https://a.example/1"
        Settings(incognito).apply {
            fontSizeSp = 25
            rememberMode(site, BrowseMode.Clean)
        }
        val untouched = Settings(normal)
        assertEquals(18, untouched.fontSizeSp)
        assertEquals(BrowseMode.Normal, untouched.modeFor(site))
        assertEquals(BrowseMode.Clean, Settings(incognito).modeFor(site))
    }

    @Test
    fun incognitoFilesAreInTheFolderLeftOutOfBackups() {
        val root = File(normal.dataDir, "incognito").path + "/"
        val folder = AppFolder(incognito, inPrivate = true)
        val files = listOf(folder.novels, folder.savedChapters, folder.keptBooks, folder.cachedBooks, folder.backups, incognito.filesDir, incognito.noBackupFilesDir, incognito.getDatabasePath(NAME))
        files.forEach { assertTrue("$it", it.path.startsWith(root)) }
        assertFalse(folder.ask)
        assertFalse(folder.lost)
        assertTrue(incognito.cacheDir != normal.cacheDir)
    }

    @Test
    fun everySettingsFileWithBooksIsLeftOutOfBackups() {
        val names = listOf("settings", "app_folder", "book_folders")
        for ((rules, copies) in listOf("data_extraction_rules" to 2, "full_backup_content" to 1)) {
            val text = File("src/main/res/xml/$rules.xml").readText()
            names.forEach { assertEquals("$rules: $it", copies, text.split("path=\"incognito_$it.xml\"").size - 1) }
        }
    }

    @Test
    fun aFileTheOtherModeReadsStaysAccessible() {
        val there = otherDatabase(normal, incognito = false, NAME)
        assertEquals(incognito.getDatabasePath(NAME), there)
        assertFalse(hasBookAt(there, "content://books/secret"))
        val database = open(incognito)
        fill(database, "secret")
        assertTrue(hasBookAt(there, "content://books/secret"))
        assertFalse(hasBookAt(there, "content://books/other"))
        database.close()
        assertEquals(normal.getDatabasePath(NAME), otherDatabase(normal, incognito = true, NAME))
        // One that can't be read may have the book, and is left as it is.
        there.writeText("damaged ".repeat(200))
        assertTrue(hasBookAt(there, "content://books/other"))
        assertTrue(there.exists())
    }

    @Test
    fun anIncognitoBackupIsRestoredOnlyInIncognitoMode() {
        val database = open(incognito)
        fill(database, "secret")
        val backup = runBlocking { exportBackup(database, Settings(incognito), incognito = true) }
        database.close()
        val here = open(normal)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { importBackup(here, Settings(normal), backup) } }
        assertTrue(runBlocking { here.bookmarks().all().first() }.isEmpty())
        here.close()
        incognito.getDatabasePath(NAME).delete()
        val again = open(incognito)
        runBlocking { importBackup(again, Settings(incognito), backup, incognito = true) }
        assertHasOnly(again, "secret")
        again.close()
    }

    @Test
    fun normalModeClosesIncognitoModeAndNotItself() {
        val tasks = listOf(IncognitoActivity::class.java, MainActivity::class.java).map { screen ->
            ShadowAppTask.newInstance().also { shadowOf(it).setTaskInfo(ActivityManager.RecentTaskInfo().apply { baseIntent = Intent(normal, screen) }) }
        }
        shadowOf(normal.getSystemService(ActivityManager::class.java)).setAppTasks(tasks)
        IncognitoActivity.close(normal)
        assertEquals(listOf(true, false), tasks.map { shadowOf(it).isFinishedAndRemoved })
    }

    private companion object {
        const val NAME = "novelreader.db"
    }
}
