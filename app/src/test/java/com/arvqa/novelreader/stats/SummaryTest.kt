package com.arvqa.novelreader.stats

import com.arvqa.novelreader.data.Finished
import com.arvqa.novelreader.data.ReadingSession
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SummaryTest {
    private val today = LocalDate.of(2026, 3, 10)

    private fun session(day: LocalDate, minutes: Int, kind: ReadingKind = ReadingKind.Book, hour: Int = 9) = ReadingSession(
        startedAt = day.atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), endedAt = 0, day = day.toEpochDay(), kind = kind, item = "a", title = "A", readMs = minutes * 60_000L, amount = 2,
    )

    private fun streak(vararg minutes: Pair<Long, Int>) = streakOf(minutes.associate { (day, m) -> day to m * 60_000L }, today = 100).run { now to longest }

    @Test
    fun aStreakLastsUntilADayIsOver() {
        assertEquals(0 to 0, streak())
        assertEquals(2 to 2, streak(98L to 5, 99L to 30))
        assertEquals(3 to 3, streak(98L to 5, 99L to 30, 100L to 5))
        assertEquals(2 to 2, streak(98L to 5, 99L to 30, 100L to 4))
        assertEquals(0 to 3, streak(90L to 9, 91L to 9, 92L to 9, 98L to 9))
    }

    @Test
    fun barsEndToday() {
        val sessions = listOf(session(today, 10), session(today.minusDays(6), 20, ReadingKind.Comic), session(today.minusDays(7), 40))
        val week = barsOf(sessions, Period.Week, today)
        assertEquals(7, week.size)
        assertEquals(listOf(0f, 0f, 20f), week.first().minutes)
        assertEquals(listOf(0f, 10f, 0f), week.last().minutes)
        val month = barsOf(sessions, Period.Month, today)
        assertEquals(30, month.size)
        assertEquals(5, month.count { it.name != null })
        assertEquals(70f, month.sumOf { it.minutes.sum().toDouble() }.toFloat())
        val year = barsOf(sessions, Period.Year, today)
        assertEquals(12, year.size)
        assertEquals(LocalDate.of(2025, 4, 1).toEpochDay(), year.first().from)
        assertEquals(70f, year.last().minutes.sum())
        assertEquals(12, barsOf(sessions, Period.All, today).size)
        assertEquals(12, barsOf(emptyList(), Period.All, today).size)
        assertEquals(listOf("2024", "2025", "2026"), barsOf(sessions + session(LocalDate.of(2024, 5, 1), 1), Period.All, today).map { it.name })
    }

    @Test
    fun theGridHoldsTheHighestBar() {
        assertEquals(listOf(0, 5, 10, 15), gridOf(0f))
        assertEquals(listOf(0, 30, 60, 90), gridOf(80f))
        assertEquals(listOf(0, 600, 1200, 1800), gridOf(1800f))
        assertEquals(listOf(0, 1200, 2400, 3600), gridOf(1801f))
    }

    @Test
    fun whatWasReadInWords() {
        fun finished(kind: ReadingKind, whole: Boolean) = Finished("$kind$whole", kind, "a", whole, 0, 0)
        assertEquals("4 pages · 1 book finished", readText(ReadingKind.Book, listOf(session(today, 1), session(today, 1)), listOf(finished(ReadingKind.Book, true))))
        assertEquals("1 chapter, 1 comic finished", readText(ReadingKind.Comic, emptyList(), listOf(finished(ReadingKind.Comic, true), finished(ReadingKind.Comic, false))))
        // Characters mean nothing to the reader.
        assertNull(readText(ReadingKind.WebNovel, listOf(session(today, 1, ReadingKind.WebNovel)), emptyList()))
    }

    @Test
    fun theUsualHoursGoOverMidnight() {
        assertNull(usualHour(emptyList(), ZoneOffset.UTC))
        val sessions = listOf(session(today, 30, hour = 23), session(today, 30, hour = 0), session(today, 40, hour = 12))
        assertEquals(23, usualHour(sessions, ZoneOffset.UTC))
    }
}
