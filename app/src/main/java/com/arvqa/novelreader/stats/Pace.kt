package com.arvqa.novelreader.stats

import com.arvqa.novelreader.data.ReadingSession
import com.arvqa.novelreader.reader.blockAt
import kotlin.math.roundToInt

/** Less reading than this says too little about how fast the reader is. */
private const val ENOUGH_MS = 10 * 60 * 1000L

/** The fastest anyone reads, in characters a second. More than this was scrolled past. */
private const val FASTEST = 60

/**
 * Milliseconds for a character or a page, from [sessions] of one kind: those with [item] if they
 * are long enough, or else all of them, or null when those aren't either.
 */
internal fun paceOf(sessions: List<ReadingSession>, item: String): Double? =
    listOf(sessions.filter { it.item == item }, sessions).firstOrNull { all -> all.sumOf { it.readMs } >= ENOUGH_MS }
        ?.let { all -> all.sumOf { it.readMs }.toDouble() / all.sumOf { it.amount } }

/** [ms] in words, as in "4 h 40 min". Never less than a minute. */
internal fun durationText(ms: Long): String {
    val minutes = (ms / 60_000.0).roundToInt().coerceAtLeast(1)
    val hours = minutes / 60
    return listOfNotNull("$hours h".takeIf { hours > 0 }, "${minutes % 60} min".takeIf { minutes % 60 > 0 }).joinToString(" ")
}

/** How long [amount] takes at [pace], in words. */
internal fun timeFor(amount: Int, pace: Double): String = durationText((amount * pace).toLong())

/** How long a book takes from the page with index [at] on, given the [chapters] its pages are in. */
internal fun leftInBook(chapters: List<Int>, at: Int, pace: Double): String? {
    val here = chapters.getOrNull(at) ?: return null
    val book = chapters.size - at
    val chapter = (at until chapters.size).firstOrNull { chapters[it] != here }?.let { it - at } ?: return "About ${timeFor(book, pace)} left"
    return "About ${timeFor(chapter, pace)} left in the chapter, ${timeFor(book, pace)} in the book"
}

/** How long the chapter takes from the page with index [at] on, given the [chapters] the pages of the book are in. */
internal fun leftInChapter(chapters: List<Int>, at: Int, pace: Double): String? {
    val here = chapters.getOrNull(at) ?: return null
    return "${timeFor(chapters.drop(at).takeWhile { it == here }.size, pace)} left"
}

/**
 * How long a book of [pages] takes from the one with index [at] on. A comic with a file for each
 * chapter has [chaptersAfter] this one, which are taken to be as long.
 */
internal fun leftInPages(pages: Int, at: Int, chaptersAfter: Int?, pace: Double): String {
    val here = "About ${timeFor(pages - at, pace)} left"
    return if (chaptersAfter == null) here else "$here in the chapter" + if (chaptersAfter == 0) "" else ", ${timeFor(pages - at + chaptersAfter * pages, pace)} in the comic"
}

/** The [paragraphs] of an open chapter, to know how much of it is read and how much is left. */
class ChapterText(private val paragraphs: List<String>) {
    private val starts = paragraphs.runningFold(0) { at, text -> at + text.length }
    private var from: Int? = null
    private var since = 0L
    private var counted = 0

    /** The last paragraph, for a page to look for, or the last with enough text to be found. */
    val end = paragraphs.lastOrNull { it.trim().length >= 10 }

    /** The index of the last paragraph. */
    val last = paragraphs.lastIndex

    /** The paragraph that holds [pageText], the text at the top of a web page. */
    fun blockAt(pageText: String): Int? = blockAt(paragraphs, pageText)

    /** How many characters there are from the paragraph [index] on. */
    fun left(index: Int): Int = starts.last() - starts[index.coerceIn(starts.indices)]

    /**
     * How many characters were read since the last call, with the paragraphs from [first] up to
     * [last] on the screen at [time]. Text passed faster than anyone reads isn't counted.
     */
    fun read(first: Int, last: Int, time: Long): Int {
        val start = from ?: starts[first.coerceIn(starts.indices)].also {
            from = it
            since = time
        }
        val passed = starts[(last + 1).coerceIn(starts.indices)] - start
        val possible = (time - since) / 1000 * FASTEST
        val more = minOf(passed.toLong(), possible).toInt() - counted
        if (more <= 0) return 0
        counted += more
        return more
    }
}

/** Counts the pages of an open book as they show, each one once. */
class PagesSeen {
    private val seen = mutableSetOf<Int>()
    private var last: Int? = null

    /** How many pages the reader read by getting to [page]. The ones a small step passed over count too, but not those of a jump. */
    fun at(page: Int): Int {
        val before = last
        last = page
        val from = if (before != null && page - before in 1..SMALL_STEP) before + 1 else page
        return (from..page).count(seen::add)
    }
}

private const val SMALL_STEP = 3
