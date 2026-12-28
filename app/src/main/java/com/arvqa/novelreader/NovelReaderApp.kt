package com.arvqa.novelreader

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.Room
import com.arvqa.novelreader.adblock.AdblockRustEngine
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.backup.AutoBackup
import com.arvqa.novelreader.books.BookLibrary
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.feedback.logDiagnostics
import com.arvqa.novelreader.novels.Shelf
import com.arvqa.novelreader.offline.Downloads
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.storage.AppFolder
import com.arvqa.novelreader.update.UpdateJob
import java.io.File
import kotlin.concurrent.thread

class NovelReaderApp : Application() {
    /** Null until [loadFilters] has been called and has loaded it on a background thread. */
    var filterEngine by mutableStateOf<FilterEngine?>(null)
        private set
    private var loadingFilters = false

    val database by lazy { Room.databaseBuilder(this, AppDatabase::class.java, "novelreader.db").build() }

    val settings by lazy { Settings(this) }

    val folder = AppFolder(this)

    val autoBackup by lazy { AutoBackup(this, database, settings, folder) }

    val downloads by lazy { Downloads(this) }

    val shelf by lazy { Shelf(database.offline(), downloads.load) { work -> database.runInTransaction(work) } }

    val books by lazy { BookLibrary(this, database.books(), database.bookShelf(), settings, folder) }

    override fun onCreate() {
        super.onCreate()
        SessionLog.keepIn { folder.logs }
        logDiagnostics(this)
        // Ahead of the first page, as compiling takes seconds after an install or update.
        thread(name = "filter-lists") { compiledFilters() }
        UpdateJob.schedule(this)
    }

    /** Loads the filter engine, once. Called on the main thread when a web page is about to open, as it takes memory. */
    fun loadFilters() {
        if (loadingFilters) return
        loadingFilters = true
        thread(name = "filter-engine") {
            val start = System.currentTimeMillis()
            filterEngine = checkNotNull(AdblockRustEngine.load(compiledFilters().readBytes())) { "Unreadable filter cache" }
            SessionLog.log("Filters: ready in ${System.currentTimeMillis() - start} ms")
        }
    }

    /** The file of the compiled engine, compiling the bundled lists first after an install or update. */
    @Synchronized
    private fun compiledFilters(): File {
        val cache = File(noBackupFilesDir, "filters.dat")
        val installed = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
        if (cache.lastModified() < installed) {
            val lists = assets.list("filterlists")!!.map { name ->
                assets.open("filterlists/$name").bufferedReader().use { it.readText() }
            }
            val tmp = File(noBackupFilesDir, "filters.tmp")
            tmp.writeBytes(AdblockRustEngine.compile(lists))
            tmp.renameTo(cache)
        }
        return cache
    }
}
