package com.arvqa.novelreader.stats

import com.arvqa.novelreader.data.ReadingSession
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingClockTest {
    private var time = 1_000_000L
    private var today = 100L
    private val saved = linkedMapOf<Long, ReadingSession>()
    private val clock = ReadingClock({ time }, { time + 500 }, { today }) { saved[it.startedAt] = it }
    private val novel = ReadItem(ReadingKind.WebNovel, "https://a.example/1", "Lantern")
    private val book = ReadItem(ReadingKind.Book, "abc", "Archive")

    /** Lets [minutes] pass, with the screen touched every minute when [reading]. */
    private fun pass(minutes: Int, reading: Boolean = true) = repeat(minutes) {
        time += MINUTE
        if (reading) clock.touched()
        clock.keep()
    }

    private fun minutes() = saved.values.map { (it.readMs / MINUTE).toInt() to (it.listenedMs / MINUTE).toInt() }

    @Test
    fun timeStopsFiveMinutesAfterTheLastTouch() {
        clock.show(novel)
        pass(3)
        pass(60, reading = false)
        assertEquals(listOf(8 to 0), minutes())
        // Coming back is another session, and the hour away counts for nothing.
        pass(1)
        pass(2)
        assertEquals(listOf(8 to 0, 2 to 0), minutes())
    }

    @Test
    fun aPhoneThatSleptCountsTheSame() {
        clock.show(novel)
        time += 60 * MINUTE
        clock.touched()
        time += 2 * MINUTE
        clock.show(null)
        assertEquals(listOf(5 to 0, 2 to 0), minutes())
        val (first, second) = saved.values.toList()
        assertEquals(5 * MINUTE, first.endedAt - first.startedAt)
        assertEquals(2 * MINUTE, second.endedAt - second.startedAt)
    }

    @Test
    fun aCoveredPageDoesNotCount() {
        clock.show(novel)
        pass(2)
        clock.show(null)
        pass(9)
        clock.show(novel)
        pass(1)
        // A short break leaves it one session.
        assertEquals(listOf(3 to 0), minutes())
        clock.show(null)
        pass(11)
        clock.show(novel)
        pass(1)
        assertEquals(listOf(3 to 0, 1 to 0), minutes())
    }

    @Test
    fun anotherTitleOrDayStartsASession() {
        clock.show(novel)
        pass(2)
        clock.show(book)
        pass(3)
        today++
        pass(4)
        assertEquals(listOf(2 to 0, 3 to 0, 4 to 0), minutes())
        assertEquals(listOf(100L, 100L, 101L), saved.values.map { it.day })
        assertEquals(listOf("Lantern", "Archive", "Archive"), saved.values.map { it.title })
    }

    @Test
    fun readAloudGoesOnByItselfAndApart() {
        clock.show(book)
        pass(1)
        clock.hear(book)
        clock.show(null)
        pass(30, reading = false)
        clock.hear(null)
        pass(30, reading = false)
        assertEquals(listOf(1 to 30), minutes())
    }

    @Test
    fun whatIsReadJoinsTheSession() {
        clock.show(book)
        clock.read(1)
        pass(1)
        clock.read(2)
        clock.show(null)
        clock.read(9)
        assertEquals(3, saved.values.single().amount)
        // Another title is on the screen while this one is heard.
        clock.hear(novel)
        clock.show(book)
        clock.read(9)
        pass(1)
        assertEquals(listOf(3, 0), saved.values.map { it.amount })
    }

    @Test
    fun aGlanceIsNotKept() {
        clock.show(book)
        time += 5_000
        clock.show(novel)
        time += 5_000
        clock.show(null)
        assertEquals(0, saved.size)
    }

    @Test
    fun clearedStatsStayCleared() {
        clock.show(book)
        pass(5)
        saved.clear()
        clock.forget()
        clock.keep()
        assertEquals(0, saved.size)
        pass(1)
        assertEquals(listOf(1 to 0), minutes())
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
