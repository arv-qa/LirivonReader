package com.arvqa.novelreader.appearance

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DateTimeFormatsTest {
    private val locale = Locale.getDefault()
    private val at = LocalDateTime.of(2026, 12, 9, 21, 5)

    private fun formats(date: DateStyle = DateStyle.Phone, time: TimeStyle = TimeStyle.Phone, phoneHas24: Boolean = false) = DateTimeFormats(date, time, phoneHas24)

    @Before
    fun english() = Locale.setDefault(Locale.US)

    @After
    fun restore() = Locale.setDefault(locale)

    @Test
    fun writesDatesInEveryStyle() {
        val written = DateStyle.entries.drop(1).map { formats(it).date(at.toLocalDate()) }
        assertEquals(listOf("9 Dec 2026", "Dec 9, 2026", "09/12/2026", "12/09/2026", "2026-12-09"), written)
        assertEquals("Wednesday, 9 Dec 2026", formats(DateStyle.DayMonthYear).fullDate(at.toLocalDate()))
        assertEquals("Dec 9", formats(DateStyle.MonthDayYear).shortDate.format(at))
        assertTrue("2026" in formats().date(at.toLocalDate()))
    }

    @Test
    fun theClockIsThePhonesUntilOneIsPicked() {
        val time = LocalTime.of(21, 5)
        assertEquals("9:05 PM", formats().time(time))
        assertEquals("21:05", formats(phoneHas24 = true).time(time))
        assertEquals("9:05 PM", formats(time = TimeStyle.Hours12, phoneHas24 = true).time(time))
        assertEquals("21:05", formats(time = TimeStyle.Hours24).time(time))
    }

    @Test
    fun namesTodayAndYesterday() {
        val formats = formats(DateStyle.YearFirst, TimeStyle.Hours24)
        assertEquals("Today, 21:05", formats.dateAndTime(at, LocalDate.of(2026, 12, 9)))
        assertEquals("Yesterday, 21:05", formats.dateAndTime(at, LocalDate.of(2026, 12, 10)))
        assertEquals("2026-12-09, 21:05", formats.dateAndTime(at, LocalDate.of(2026, 12, 11)))
    }
}
