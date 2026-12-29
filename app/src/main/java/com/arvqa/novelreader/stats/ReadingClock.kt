package com.arvqa.novelreader.stats

import com.arvqa.novelreader.data.ReadingSession
import java.time.LocalDate

/** What the stats are kept apart for. */
enum class ReadingKind(val label: String) { WebNovel("Web novels"), Book("Books"), Comic("Comics") }

/** A title being read. [item] names it as in [ReadingSession]. */
data class ReadItem(val kind: ReadingKind, val item: String, val title: String)

/** How long a page counts as being read after the reader last touched it. */
internal const val IDLE_MS = 5 * 60 * 1000L

/** A longer break than this from a title starts another session. */
internal const val BREAK_MS = 10 * 60 * 1000L

/** A session shorter than this isn't kept, as when a book is opened by mistake. */
internal const val LEAST_MS = 10 * 1000L

/**
 * Measures reading: the time with a title on the screen, until [IDLE_MS] after the reader last
 * [touched] it, and the time a title is read aloud, which comes first when both go on. [save] gets
 * each session as it grows. [elapsed] is the time since the phone started, which setting its clock
 * doesn't change; [now] and [today] are the clock's. Not safe to use from several threads.
 */
internal class ReadingClock(private val elapsed: () -> Long, private val now: () -> Long, private val today: () -> Long = { LocalDate.now().toEpochDay() }, private val save: (ReadingSession) -> Unit) {
    private var shown: ReadItem? = null
    private var heard: ReadItem? = null
    private var session: ReadingSession? = null

    /** Whether [session] changed since it was saved. */
    private var unsaved = false

    /** Up to when time has been counted, and when the reader last touched the page. */
    private var countedTo = 0L
    private var touchedAt = 0L

    /** Whether time is being counted, or may be again at the next touch. */
    val isRunning get() = shown != null || heard != null

    /** [item] is what the screen shows from now on, or null for nothing to read. */
    fun show(item: ReadItem?) = change {
        shown = item
        touchedAt = elapsed()
    }

    /** [item] is being read aloud from now on, or null for nothing. */
    fun hear(item: ReadItem?) = change {
        heard = item
        touchedAt = elapsed()
    }

    fun touched() {
        count()
        touchedAt = elapsed()
        countedTo = touchedAt
    }

    /** The reader read [amount] more of what is shown. */
    fun read(amount: Int) {
        count()
        val item = shown ?: return
        // Another title is being heard meanwhile, and has the session.
        if (heard != null && heard != item) return
        session = sessionOf(item).let { it.copy(amount = it.amount + amount) }
        unsaved = true
    }

    /** Counts the time up to now and saves it. */
    fun keep() {
        count()
        store()
    }

    private fun store() {
        session?.takeIf { unsaved && it.totalMs >= LEAST_MS }?.let(save)
        unsaved = false
    }

    /** Starts over, as when the stats are cleared. */
    fun forget() {
        session = null
        countedTo = elapsed()
    }

    private fun change(to: () -> Unit) {
        keep()
        to()
        countedTo = elapsed()
    }

    private fun count() {
        val time = elapsed()
        val item = heard ?: shown ?: return
        val until = if (heard != null) time else minOf(time, touchedAt + IDLE_MS)
        val passed = until - countedTo
        if (passed <= 0) return
        val at = sessionOf(item)
        // The time may have ended a while ago, when the reader stopped.
        val end = now() - (time - until)
        session = if (heard != null) at.copy(listenedMs = at.listenedMs + passed, endedAt = end) else at.copy(readMs = at.readMs + passed, endedAt = end)
        countedTo = until
        unsaved = true
    }

    /** The session that goes on with [item], or a new one after a break, with another title or on another day. */
    private fun sessionOf(item: ReadItem): ReadingSession {
        val last = session
        val started = now() - (elapsed() - countedTo)
        if (last != null && last.kind == item.kind && last.item == item.item && last.day == today() && started - last.endedAt <= BREAK_MS) return last
        store()
        return ReadingSession(startedAt = maxOf(started, (last?.startedAt ?: 0) + 1), endedAt = now(), day = today(), kind = item.kind, item = item.item, title = item.title)
    }
}
