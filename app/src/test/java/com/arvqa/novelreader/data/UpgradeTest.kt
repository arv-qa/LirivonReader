package com.arvqa.novelreader.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.arvqa.novelreader.novels.adoptProgress
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Opens a database made by version 6.3.0 of the app, whose novels have to reach the shelf. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpgradeTest {
    @Test
    fun novelsFromVersion6ReachTheShelf() {
        val app = RuntimeEnvironment.getApplication()
        val file = app.getDatabasePath("old.db")
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            createVersion5(old)
            old.execSQL("INSERT INTO offline_novel (id, title, site_domain, index_url, intent, updated_at) VALUES (1, 'Lantern', 'a.example', 'https://a.example/i', 'Running', 1), (2, 'Only checked', 'a.example', 'https://a.example/j', 'None', 1)")
            old.execSQL("INSERT INTO offline_chapter (novel_id, url, list_order, discovery, sample, state, attempts) VALUES (1, 'https://a.example/1', 0, 'Discovered', 'NotTested', 'Verified', 1), (2, 'https://a.example/9', 0, 'Discovered', 'NotTested', 'Skipped', 0)")
            old.execSQL("INSERT INTO chapter_progress (chapter_url, site_domain, novel_title, paragraph_index, percent, updated_at) VALUES ('https://a.example/1', 'a.example', 'Lantern', 4, 0.5, 9), ('https://b.example/3', 'b.example', 'Salt', 2, 0.1, 8)")
        }

        val database = Room.databaseBuilder(app, AppDatabase::class.java, "old.db").allowMainThreadQueries().build()
        val dao = database.offline()
        dao.adoptProgress()
        val novel = dao.shelved().single()
        assertEquals("Lantern", novel.title)
        assertEquals("https://a.example/1", novel.placeUrl)
        assertEquals(0.5f, novel.placePercent)
        assertEquals(listOf("Salt"), runBlocking { database.chapterProgress().unlisted().first() }.map { it.novelTitle })
        database.close()
    }

    /** Makes the tables as Room's exported schema of version 5 has them. */
    private fun createVersion5(db: SQLiteDatabase) {
        val schema = JSONObject(File("schemas/com.arvqa.novelreader.data.AppDatabase/5.json").readText()).getJSONObject("database")
        for (table in objects(schema.getJSONArray("entities"))) {
            fun run(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", table.getString("tableName")))
            run(table.getString("createSql"))
            table.optJSONArray("indices")?.let(::objects)?.forEach { run(it.getString("createSql")) }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        db.version = 5
    }

    private fun objects(array: JSONArray) = List(array.length()) { array.getJSONObject(it) }
}
