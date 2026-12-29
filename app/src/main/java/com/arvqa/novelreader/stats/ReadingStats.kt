package com.arvqa.novelreader.stats

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.Finished
import com.arvqa.novelreader.data.OfflineNovel
import com.arvqa.novelreader.data.StatsDao
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.settings.Settings
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Records what is read, unless [settings] says not to. The screens say what they show and how far
 * the reader got; time runs while the app is on the screen, or while a title is read aloud. One
 * for the whole app, used on the main thread.
 */
class ReadingStats(val dao: StatsDao, private val settings: Settings) {
    private val scope = MainScope()

    /** Keeps the changes in the order they were made. */
    private val writing = Mutex()
    private val clock = ReadingClock(SystemClock::elapsedRealtime, System::currentTimeMillis) { session -> write { save(session) } }
    private var item: ReadItem? = null
    private var saving: Job? = null

    /** Whether the app is on the screen. */
    var onScreen = false
        set(value) {
            field = value
            showItem()
        }

    /** [item] shows from now on. */
    fun show(item: ReadItem) {
        this.item = item
        showItem()
        // It may have been read before it was on the shelf.
        if (item.kind == ReadingKind.WebNovel) write {
            adoptSessions(item.item)
            adoptFinished(item.item)
        }
    }

    /** [item] no longer shows. Another one may show already. */
    fun hide(item: ReadItem) {
        if (this.item != item) return
        this.item = null
        showItem()
    }

    /** [item] is read aloud from now on, or nothing when null. */
    fun hear(item: ReadItem?) {
        clock.hear(item.takeIf { settings.recordStats })
        run()
    }

    /** The reader touched the screen or pressed a key. */
    fun touched() = clock.touched()

    /** The reader read [amount] more: characters of a web novel, or pages. */
    fun read(amount: Int) {
        if (amount > 0) clock.read(amount)
    }

    /** The reader got to the end of [part] of [item], or with [whole] of the book. */
    fun finish(item: ReadItem, part: String, whole: Boolean = false) {
        if (!settings.recordStats) return
        write { finish(Finished(part, item.kind, item.item, whole, LocalDate.now().toEpochDay(), System.currentTimeMillis())) }
    }

    /** Starts or stops recording, as [settings] now says. */
    fun recordingChanged() = showItem()

    fun clear() {
        clock.forget()
        write {
            clearSessions()
            clearFinished()
        }
    }

    private fun showItem() {
        clock.show(item.takeIf { onScreen && settings.recordStats })
        run()
    }

    /** Saves the session now and then while it grows. */
    private fun run() {
        saving?.cancel()
        if (!clock.isRunning) return
        saving = scope.launch {
            while (true) {
                delay(SAVE_EVERY_MS)
                clock.keep()
            }
        }
    }

    private fun write(change: suspend StatsDao.() -> Unit) {
        scope.launch { writing.withLock { dao.change() } }
    }
}

private const val SAVE_EVERY_MS = 60 * 1000L

/** How long a page has to show to count as read. */
internal const val PAGE_MS = 2000L

/** Counts the time that [item] shows, for as long as this is in the composition. */
@Composable
fun ReadingNow(stats: ReadingStats, item: ReadItem?) {
    DisposableEffect(stats, item) {
        if (item != null) stats.show(item)
        onDispose { if (item != null) stats.hide(item) }
    }
}

/** How long the reader takes for one unit of [item] in milliseconds, or null until enough was read; see [paceOf]. */
@Composable
fun rememberPace(stats: ReadingStats, item: ReadItem?): Double? {
    if (item == null) return null
    val pace by remember(stats, item) { stats.dao.readingOf(item.kind).map { paceOf(it, item.item) } }.collectAsState(null)
    return pace
}

fun OfflineNovel.readItem() = ReadItem(ReadingKind.WebNovel, indexUrl, title ?: siteDomain)

/** What names a chapter's novel when it is not on the shelf. */
fun Chapter.readItem(): ReadItem {
    val site = Uri.parse(url).host.orEmpty()
    return ReadItem(ReadingKind.WebNovel, "$site/${novelTitle.orEmpty()}", novelTitle ?: site)
}

/** The name of a chapter in the list of what was finished. */
val Chapter.readPart: String get() = normalizeUrl(url)

fun Book.readItem() = ReadItem(if (isComic) ReadingKind.Comic else ReadingKind.Book, fingerprint, title)
