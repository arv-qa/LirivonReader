package com.arvqa.novelreader.backup

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.Bookmark
import com.arvqa.novelreader.settings.Settings
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val CLOUD = "cloud.example"

/** A backup already in the cloud must never be lost to a new or empty library. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CloudBackupTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val cloud = CloudBackup(context, database, Settings(context))
    private val uri = Uri.parse("content://$CLOUD/backup")
    private val file = File(context.filesDir, "backup")

    @Before
    fun setUp() {
        Robolectric.setupContentProvider(Provider::class.java, CLOUD)
        file.writeText("")
    }

    @After
    fun tearDown() = database.close()

    private fun bookmark(name: String) = runBlocking { database.bookmarks().save(Bookmark(name, "https://a.example/$name", name, 1)) }

    private fun bookmarksIn(text: String): Set<String> = JSONObject(text).getJSONArray("bookmarks").objects().map { it.getString("title") }.toSet()

    @Test
    fun aNewFileGetsTheBackupAndEachOneAfterIt() = runBlocking {
        bookmark("one")
        assertFalse(cloud.connect(uri))
        assertEquals(setOf("one"), bookmarksIn(file.readText()))
        assertEquals("backup.json", cloud.file!!.name)
        // A shorter one leaves nothing of the longer one behind.
        cloud.save("{}")
        assertEquals("{}", file.readText())
        assertFalse(cloud.file!!.failed)
    }

    @Test
    fun aBackupAlreadyThereIsRestoredBeforeTheFileIsReplaced() = runBlocking {
        bookmark("old")
        file.writeText(exportBackup(database, Settings(context)))
        database.bookmarks().all().first().forEach { database.bookmarks().delete(it.key) }
        bookmark("new")
        assertTrue(cloud.connect(uri))
        assertEquals(setOf("old", "new"), database.bookmarks().all().first().map { it.title }.toSet())
        assertEquals(setOf("old", "new"), bookmarksIn(file.readText()))
    }

    @Test
    fun aFileThatIsNoBackupIsLeftAlone() {
        file.writeText("a letter")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { cloud.connect(uri) } }
        assertEquals("a letter", file.readText())
        assertNull(cloud.file)
        assertTrue(context.contentResolver.persistedUriPermissions.isEmpty())
    }

    @Test
    fun aFailureIsShownAndTurningOffLeavesTheFile() = runBlocking {
        cloud.connect(uri)
        val saved = cloud.file!!.savedAt
        file.delete()
        cloud.save("{}")
        assertTrue(cloud.file!!.failed)
        assertEquals(saved, cloud.file!!.savedAt)
        file.writeText("kept")
        cloud.turnOff()
        cloud.save("{}")
        assertEquals("kept", file.readText())
        assertNull(CloudBackup(context, database, Settings(context)).file)
    }

    @Test
    fun anAutomaticBackupWaitsAFewHoursUnlessTheLastOneFailed() = runBlocking {
        cloud.connect(uri)
        val first = file.readText()
        cloud.saveIfDue("{}")
        assertEquals(first, file.readText())

        context.getSharedPreferences("cloud_backup", Context.MODE_PRIVATE).edit().putLong("saved_at", System.currentTimeMillis() - 5 * 60 * 60 * 1000L).commit()
        val later = CloudBackup(context, database, Settings(context))
        later.saveIfDue("{}")
        assertEquals("{}", file.readText())

        file.delete()
        later.save("{}")
        assertTrue(later.file!!.failed)
        file.writeText("")
        later.saveIfDue("[]")
        assertEquals("[]", file.readText())
    }

    /** Keeps one file and refuses "wt", as Google Drive is reported to. */
    class Provider : ContentProvider() {
        override fun onCreate() = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val file = File(context!!.filesDir, "backup")
            if (mode == "wt" || !file.exists()) throw FileNotFoundException(mode)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        }

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor =
            MatrixCursor(projection!!).apply { addRow(arrayOf("backup.json")) }

        override fun getType(uri: Uri) = "application/json"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
    }
}
