package com.arvqa.novelreader.stats

import com.arvqa.novelreader.data.Finished
import com.arvqa.novelreader.data.ReadingSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** A day with this much reading counts for the streak. */
internal const val STREAK_MS = 5 * 60 * 1000L

/** How long was read on each day. */
internal fun msByDay(sessions: List<ReadingSession>): Map<Long, Long> = sessions.groupingBy { it.day }.fold(0L) { sum, it -> sum + it.totalMs }

/** The days read in a row up to [today], which doesn't end them before it is over, and the most there ever were. */
internal class Streak(val now: Int, val longest: Int)

internal fun streakOf(days: Map<Long, Long>, today: Long): Streak {
    val read = days.filterValues { it >= STREAK_MS }.keys
    fun upTo(day: Long) = generateSequence(day) { it - 1 }.takeWhile { it in read }.count()
    // Only the last day of each row, so none is counted again and again.
    return Streak(now = if (today in read) upTo(today) else upTo(today - 1), longest = read.filter { it + 1 !in read }.maxOfOrNull(::upTo) ?: 0)
}

/** What the chart of the stats shows. */
internal enum class Period(val label: String, val words: String) {
    Week("Week", "In the last 7 days"),
    Month("Month", "In the last 30 days"),
    Year("Year", "In the last 12 months"),
    All("All", "Since you began"),
}

/** One bar of the chart, for the days [from] up to [to], with its short [name] or null for none, and in minutes the reading of each [ReadingKind]. */
internal class Bar(val from: Long, val to: Long, val name: String?, val minutes: List<Float>)

/** The bars of [period], the last of which has [today], with days named by [dayName]. */
internal fun barsOf(sessions: List<ReadingSession>, period: Period, today: LocalDate, dayName: DateTimeFormatter = DAY_AND_MONTH): List<Bar> {
    val first = sessions.minOfOrNull { it.day }?.let(LocalDate::ofEpochDay) ?: today
    fun days(count: Long, name: (LocalDate) -> String?) = (count - 1 downTo 0).map { today.minusDays(it) }.map { Triple(it, it, name(it)) }
    val spans = when {
        period == Period.Week -> days(7) { it.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
        // A name every week, counted back from today.
        period == Period.Month -> days(30) { day -> day.format(dayName).takeIf { (today.toEpochDay() - day.toEpochDay()) % 7 == 0L } }
        period == Period.Year || first > today.minusMonths(11).withDayOfMonth(1).minusDays(1) -> (11L downTo 0).map { today.withDayOfMonth(1).minusMonths(it) }
            .map { Triple(it, it.plusMonths(1).minusDays(1), it.month.getDisplayName(TextStyle.NARROW, Locale.getDefault())) }
        else -> (first.year..today.year).map { Triple(LocalDate.of(it, 1, 1), LocalDate.of(it, 12, 31), it.toString()) }
    }
    val byDay = sessions.groupBy { it.day }
    return spans.map { (from, to, name) ->
        val within = (from.toEpochDay()..to.toEpochDay()).flatMap { byDay[it].orEmpty() }
        Bar(from.toEpochDay(), to.toEpochDay(), name, ReadingKind.entries.map { kind -> within.filter { it.kind == kind }.sumOf { it.totalMs } / 60_000f })
    }
}

private val DAY_AND_MONTH = DateTimeFormatter.ofPattern("d MMM")

/** The lines across a chart whose highest bar has [most] minutes: up to four, at round numbers of minutes, or of hours above two. */
internal fun gridOf(most: Float): List<Int> {
    val steps = listOf(5, 10, 15, 30, 60, 120, 180, 300, 600)
    val step = steps.firstOrNull { it * 3 >= most } ?: ((most / 3 / 600).toInt() + 1) * 600
    return (0..3).map { it * step }
}

/** "1 book", "2 books". */
internal fun counted(count: Int, one: String) = "%,d %s".format(Locale.US, count, if (count == 1) one else "${one}s")

/** What was read and finished of [kind], as in "60 pages · 1 book finished", or null for nothing. */
internal fun readText(kind: ReadingKind, sessions: List<ReadingSession>, finished: List<Finished>): String? {
    val pages = if (kind == ReadingKind.WebNovel) 0 else sessions.filter { it.kind == kind }.sumOf { it.amount }
    val (wholes, chapters) = finished.filter { it.kind == kind }.partition { it.whole }
    val done = listOfNotNull(
        chapters.size.takeIf { it > 0 }?.let { counted(it, "chapter") },
        wholes.size.takeIf { it > 0 }?.let { counted(it, if (kind == ReadingKind.Comic) "comic" else "book") },
    )
    return listOfNotNull(
        pages.takeIf { it > 0 }?.let { counted(it, "page") },
        done.takeIf { it.isNotEmpty() }?.let { it.joinToString(", ") + " finished" },
    ).joinToString(" · ").ifEmpty { null }
}

/** The two hours of the day in which most was read, by the first of them, or null without any reading. */
internal fun usualHour(sessions: List<ReadingSession>, zone: ZoneId = ZoneId.systemDefault()): Int? {
    if (sessions.isEmpty()) return null
    val hours = LongArray(24)
    sessions.forEach { hours[Instant.ofEpochMilli(it.startedAt).atZone(zone).hour] += it.totalMs }
    return hours.indices.maxBy { hours[it] + hours[(it + 1) % 24] }
}
