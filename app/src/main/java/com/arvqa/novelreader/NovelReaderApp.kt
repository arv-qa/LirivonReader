package com.arvqa.novelreader

import android.app.Application
import android.content.Context
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.Room
import com.arvqa.novelreader.adblock.AdblockRustEngine
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.backup.AutoBackup
import com.arvqa.novelreader.backup.CloudBackup
import com.arvqa.novelreader.books.BookLibrary
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.feedback.logDiagnostics
import com.arvqa.novelreader.incognito.INCOGNITO_PROCESS
import com.arvqa.novelreader.incognito.IncognitoStorage
import com.arvqa.novelreader.incognito.hasBookAt
import com.arvqa.novelreader.incognito.otherDatabase
import com.arvqa.novelreader.novels.NovelCovers
import com.arvqa.novelreader.novels.Shelf
import com.arvqa.novelreader.offline.Downloads
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ReadingStats
import com.arvqa.novelreader.storage.AppFolder
import com.arvqa.novelreader.update.UpdateJob
import java.io.File
import kotlin.concurrent.thread

class NovelReaderApp : Application() {
    /** Whether this process is the one of incognito mode, which has all of the below for itself. */
    val incognito = getProcessName().endsWith(INCOGNITO_PROCESS)

    /** Null until [loadFilters] has been called and has loaded it on a background thread. */
    var filterEngine by mutableStateOf<FilterEngine?>(null)
        private set
    private var loadingFilters = false

    val database by lazy { Room.databaseBuilder(this, AppDatabase::class.java, DATABASE).build() }

    val settings by lazy { Settings(this) }

    val folder = AppFolder(this, inPrivate = incognito)

    val cloudBackup by lazy { CloudBackup(this, database, settings) }

    val autoBackup by lazy { AutoBackup(this, database, settings, folder, cloudBackup) }

    val downloads by lazy { Downloads(this) }

    val shelf by lazy { Shelf(database.offline(), downloads.load, NovelCovers(this)::save, downloads::move) { work -> database.runInTransaction(work) } }

    val stats by lazy { ReadingStats(database.stats(), settings) }

    val books by lazy { BookLibrary(this, database.books(), database.bookShelf(), settings, folder, stats, ::usedInOtherMode) }

    /** The context from before incognito mode's storage took its place. */
    private lateinit var plain: Context

    override fun attachBaseContext(base: Context) {
        plain = base
        super.attachBaseContext(if (incognito) IncognitoStorage(base) else base)
    }

    override fun onCreate() {
        super.onCreate()
        if (incognito) {
            // Ahead of the first web page. Two processes can't share cookies and website data anyway.
            WebView.setDataDirectorySuffix("incognito")
        } else {
            // Incognito mode keeps no log.
            SessionLog.keepIn { folder.logs }
            logDiagnostics(this)
            UpdateJob.schedule(this)
        }
        // Ahead of the first page, as compiling takes seconds after an install or update.
        thread(name = "filter-lists") { compiledFilters() }
    }

    private fun usedInOtherMode(uri: String) = hasBookAt(otherDatabase(plain, incognito, DATABASE), uri)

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

    /**
     * The file of the compiled engine, compiling the bundled lists first after an install or update.
     * Both modes use the same one, as it says nothing about the reader.
     */
    @Synchronized
    private fun compiledFilters(): File {
        val folder = plain.noBackupFilesDir
        // Incognito mode had a copy of its own in version 8.1.0.
        if (incognito) File(noBackupFilesDir, "filters.dat").delete()
        val cache = File(folder, "filters.dat")
        val installed = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
        if (cache.lastModified() < installed) {
            val lists = assets.list("filterlists")!!.map { name ->
                assets.open("filterlists/$name").bufferedReader().use { it.readText() }
            }
            // The other mode may be compiling too.
            val tmp = File(folder, if (incognito) "filters-incognito.tmp" else "filters.tmp")
            tmp.writeBytes(AdblockRustEngine.compile(lists))
            tmp.renameTo(cache)
        }
        return cache
    }
}

private const val DATABASE = "novelreader.db"
