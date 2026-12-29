package com.arvqa.novelreader.appearance

import androidx.compose.runtime.staticCompositionLocalOf
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** How dates are written: as [pattern] says, and without the year as [short] does. [Phone] goes by the phone's language and region. */
enum class DateStyle(val pattern: String?, val short: String) {
    Phone(null, "d MMM"),
    DayMonthYear("d MMM uuuu", "d MMM"),
    MonthDayYear("MMM d, uuuu", "MMM d"),
    DayFirst("dd/MM/uuuu", "dd/MM"),
    MonthFirst("MM/dd/uuuu", "MM/dd"),
    YearFirst("uuuu-MM-dd", "MM-dd"),
}

/** How times are written. [Phone] goes by the phone's 24-hour clock setting. */
enum class TimeStyle { Phone, Hours12, Hours24 }

/** Writes dates and times as picked in Appearance. [phoneHas24] is the phone's 24-hour clock setting. */
data class DateTimeFormats(val dateStyle: DateStyle, val timeStyle: TimeStyle, private val phoneHas24: Boolean) {
    /** Writes a day without its year, for a chart. */
    val shortDate: DateTimeFormatter get() = DateTimeFormatter.ofPattern(dateStyle.short)

    fun date(day: LocalDate): String =
        day.format(dateStyle.pattern?.let(DateTimeFormatter::ofPattern) ?: DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    /** The date with the day of the week. */
    fun fullDate(day: LocalDate): String =
        day.format(dateStyle.pattern?.let { DateTimeFormatter.ofPattern("EEEE, $it") } ?: DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))

    fun time(time: LocalTime): String {
        val has24 = if (timeStyle == TimeStyle.Phone) phoneHas24 else timeStyle == TimeStyle.Hours24
        return time.format(DateTimeFormatter.ofPattern(if (has24) "HH:mm" else "h:mm a"))
    }

    /** "Today, 9:41 AM", or with the date for a day before yesterday. */
    fun dateAndTime(at: LocalDateTime, today: LocalDate = LocalDate.now()): String {
        val day = when (at.toLocalDate()) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> date(at.toLocalDate())
        }
        return "$day, ${time(at.toLocalTime())}"
    }
}

val LocalDateTimeFormats = staticCompositionLocalOf { DateTimeFormats(DateStyle.Phone, TimeStyle.Phone, phoneHas24 = false) }
