package com.arvqa.novelreader.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.books.BookLibrary
import com.arvqa.novelreader.books.Cover
import com.arvqa.novelreader.data.Finished
import com.arvqa.novelreader.data.ReadingSession
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.incognito.isDark
import com.arvqa.novelreader.novels.NovelTile
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.storage.timeText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

/** How long, how much and what was read, with the reader's goals. [library] has the covers of the books. */
@Composable
fun StatsScreen(stats: ReadingStats, settings: Settings, library: BookLibrary, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val sessions by remember { stats.dao.sessions() }.collectAsState(null)
    val finished by remember { stats.dao.finished() }.collectAsState(null)
    var goals by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    Surface(modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                }
                IncognitoMark(Modifier.padding(end = 8.dp))
                Text("Reading stats", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                StatsMenu(stats, settings, onGoals = { goals = true }, onClear = { clearing = true })
            }
            val all = sessions
            val done = finished
            if (all != null && done != null) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                    if (!settings.recordStats) {
                        Text("Recording is off. Turn it on in the menu above.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp))
                    }
                    Summary(all, done, settings, library)
                }
            }
        }
    }
    if (goals) GoalsDialog(settings, onDismiss = { goals = false })
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Clear reading stats?") },
            text = { Text("All reading time, streaks and what you finished are deleted. Your library, places and goals stay as they are.") },
            confirmButton = {
                TextButton(onClick = {
                    stats.clear()
                    clearing = false
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StatsMenu(stats: ReadingStats, settings: Settings, onGoals: () -> Unit, onClear: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun change() {
        settings.recordStats = !settings.recordStats
        stats.recordingChanged()
    }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Reading goals") },
                onClick = {
                    open = false
                    onGoals()
                },
            )
            DropdownMenuItem(
                text = { Text("Record reading stats") },
                trailingIcon = { Switch(settings.recordStats, onCheckedChange = { change() }) },
                onClick = ::change,
            )
            DropdownMenuItem(
                text = { Text("Clear stats") },
                onClick = {
                    open = false
                    onClear()
                },
            )
        }
    }
}

@Composable
private fun Summary(sessions: List<ReadingSession>, finished: List<Finished>, settings: Settings, library: BookLibrary) {
    val today = LocalDate.now()
    var period by rememberSaveable { mutableStateOf(Period.Week) }
    Card { Today(msByDay(sessions), finished, settings, today) }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Period.entries.forEachIndexed { i, each ->
            SegmentedButton(
                selected = each == period,
                onClick = { period = each },
                shape = SegmentedButtonDefaults.itemShape(i, Period.entries.size),
                icon = {},
            ) { Text(each.label) }
        }
    }
    val bars = remember(sessions, period, today) { barsOf(sessions, period, today) }
    val days = bars.first().from..today.toEpochDay()
    val within = sessions.filter { it.day in days }
    val finishedWithin = finished.filter { it.day in days }
    Card {
        val total = within.sumOf { it.totalMs }
        Text(if (total == 0L) "Nothing yet" else durationText(total), style = MaterialTheme.typography.titleLarge)
        // Days before the first ever recorded say nothing about the reader.
        val counted = today.toEpochDay() - maxOf(days.first, sessions.minOfOrNull { it.day } ?: days.first).coerceAtMost(today.toEpochDay()) + 1
        Quiet(listOfNotNull(period.words, "${durationText(total / counted)} a day".takeIf { total > 0 }).joinToString(" · "))
        Chart(bars, Modifier.padding(top = 16.dp, bottom = 4.dp))
        ReadingKind.entries.forEach { kind ->
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(colorOf(kind)))
                Column(Modifier.weight(1f)) {
                    Text(kind.label, style = MaterialTheme.typography.titleMedium)
                    Quiet(readText(kind, within, finishedWithin) ?: "Nothing finished")
                }
                val ms = within.filter { it.kind == kind }.sumOf { it.totalMs }
                Text(if (ms == 0L) "0 min" else durationText(ms), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    if (sessions.isEmpty()) {
        Quiet("Reading time is recorded from now on, as you read web novels, books and comics.", Modifier.padding(top = 16.dp))
        return
    }

    Heading("How you read")
    usualHour(sessions)?.let { Fact("Usual reading time", "${hourText(it)} to ${hourText((it + 2) % 24)}") }
    Fact("Average session", durationText(sessions.sumOf { it.totalMs } / sessions.size))
    sessions.maxBy { it.totalMs }.let { Fact("Longest session", "${durationText(it.totalMs)}, ${LocalDate.ofEpochDay(it.day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))}") }
    val chapters = finished.count { it.kind == ReadingKind.WebNovel }
    if (chapters >= ENOUGH_CHAPTERS) Fact("A web novel chapter", "About ${durationText(sessions.filter { it.kind == ReadingKind.WebNovel }.sumOf { it.totalMs } / chapters)}")

    val books by remember { library.dao.all() }.collectAsState(emptyList())

    @Composable
    fun TitleRow(session: ReadingSession, line: String, ms: Long) {
        val book = books.find { it.fingerprint == session.item }
        val title = book?.title ?: session.title
        Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (book != null) Cover(book, library, Modifier.width(44.dp).clip(RoundedCornerShape(4.dp))) else NovelTile(title)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Quiet(durationText(ms))
        }
    }

    if (within.isNotEmpty()) Heading("Read most")
    within.groupBy { it.item }.values.sortedByDescending { all -> all.sumOf { it.totalMs } }.take(3).forEach { all ->
        val last = all.last()
        val what = when (last.kind) {
            ReadingKind.WebNovel -> "Web novel"
            ReadingKind.Book -> "Book"
            ReadingKind.Comic -> "Comic"
        }
        TitleRow(last, listOfNotNull(what, readText(last.kind, all, finishedWithin.filter { it.item == last.item })).joinToString(" · "), all.sumOf { it.totalMs })
    }
    Heading("Last sessions")
    sessions.takeLast(5).asReversed().forEach { session ->
        val read = readText(session.kind, listOf(session), finished.filter { it.item == session.item && it.finishedAt in session.startedAt..session.endedAt })
        val at = timeText(LocalDateTime.ofInstant(Instant.ofEpochMilli(session.startedAt), ZoneId.systemDefault()))
        TitleRow(session, listOfNotNull(at, read).joinToString(" · "), session.totalMs)
    }
}

/** Today's minutes against the goal, the streak and the last seven days. [days] has the reading of each day. */
@Composable
private fun Today(days: Map<Long, Long>, finished: List<Finished>, settings: Settings, today: LocalDate) {
    val now = today.toEpochDay()
    val minutes = minutesOn(days, now)
    val goal = settings.minutesGoal
    val streak = streakOf(days, now)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { if (goal == 0) 0f else (minutes / goal.toFloat()).coerceAtMost(1f) },
                trackColor = MaterialTheme.colorScheme.secondaryContainer,
                strokeWidth = 10.dp,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                modifier = Modifier.fillMaxSize(),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$minutes", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                Text(if (goal == 0) "min today" else "of $goal min", style = MaterialTheme.typography.bodySmall)
            }
        }
        Column {
            Text(streakText(streak.now), style = MaterialTheme.typography.titleLarge)
            if (streak.longest > 0) Quiet("Your longest is ${streak.longest}")
            val books = finished.count { it.kind == ReadingKind.Book && it.whole && LocalDate.ofEpochDay(it.day).year == today.year }
            Column(Modifier.padding(top = 8.dp)) {
                if (goal > 0) Text(if (minutes >= goal) "Today's goal is met" else "${goal - minutes} min to go today", style = MaterialTheme.typography.bodyMedium)
                if (settings.booksGoal > 0) Text("$books of ${counted(settings.booksGoal, "book")} this year", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        (now - 6..now).forEach { day ->
            val name = LocalDate.ofEpochDay(day).dayOfWeek
            val read = days[day] ?: 0
            // Without a goal, a day counts when it does for the streak.
            val met = if (goal > 0) minutesOn(days, day) >= goal else read >= STREAK_MS
            val state = if (met) (if (goal > 0) "goal met" else "read") else if (read > 0) "read a little" else "not read"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = state },
            ) {
                val color = if (met) MaterialTheme.colorScheme.primary else if (read > 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surfaceContainerHighest
                Box(Modifier.size(28.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                    if (met) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                }
                Text(name.getDisplayName(TextStyle.SHORT, LocalConfiguration.current.locales[0]), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

private fun minutesOn(days: Map<Long, Long>, day: Long): Int = ((days[day] ?: 0) / 60_000).toInt()

private fun streakText(days: Int) = if (days == 0) "No streak yet" else "${counted(days, "day")} in a row"

/** The bars, with each kind of reading in its colour. The rows under it say the same in words. */
@Composable
private fun Chart(bars: List<Bar>, modifier: Modifier) {
    val lines = gridOf(bars.maxOf { it.minutes.sum() })
    val hours = lines[1] >= 60
    val colors = ReadingKind.entries.map { colorOf(it) }
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    Canvas(modifier.fillMaxWidth().height(148.dp).semantics { contentDescription = "Chart of the time read" }) {
        val right = 36.dp.toPx()
        val top = 8.dp.toPx()
        val base = size.height - 24.dp.toPx()
        val high = base - top
        val most = lines.last().toFloat()
        lines.forEach { line ->
            val y = base - line / most * high
            drawLine(gridColor, Offset(0f, y), Offset(size.width - right, y), 1.dp.toPx())
            val text = measurer.measure(if (hours && line > 0) "${line / 60} h" else "$line", label)
            drawText(text, topLeft = Offset(size.width - text.size.width, y - text.size.height / 2f))
        }
        val room = (size.width - right) / bars.size
        val width = minOf(22.dp.toPx(), room * 0.7f)
        bars.forEachIndexed { i, bar ->
            val left = room * i + (room - width) / 2
            drawBar(bar, colors, left, width, base, high / most)
            bar.name?.let { name ->
                val text = measurer.measure(name, label)
                val x = (left + width / 2 - text.size.width / 2f).coerceIn(0f, size.width - right - text.size.width)
                drawText(text, topLeft = Offset(x, base + 4.dp.toPx()))
            }
        }
    }
}

/** One bar standing on [base], its kinds with a gap between them, round at the top. [scale] is the height of a minute. */
private fun DrawScope.drawBar(bar: Bar, colors: List<Color>, left: Float, width: Float, base: Float, scale: Float) {
    val gap = 2.dp.toPx()
    val round = CornerRadius(minOf(4.dp.toPx(), width / 2))
    val last = bar.minutes.indexOfLast { it > 0 }
    var bottom = base
    bar.minutes.forEachIndexed { i, minutes ->
        if (minutes == 0f) return@forEachIndexed
        val end = bottom - minutes * scale
        val start = if (bottom == base) bottom else bottom - gap
        val piece = Rect(left, minOf(end, start - 1), left + width, start)
        if (i == last) {
            drawPath(Path().apply { addRoundRect(RoundRect(piece, topLeft = round, topRight = round)) }, colors[i])
        } else {
            drawRect(colors[i], piece.topLeft, Size(piece.width, piece.height))
        }
        bottom = end
    }
}

/** The colour of [kind], which people who confuse colours can tell from the others, on light and dark. */
@Composable
private fun colorOf(kind: ReadingKind): Color {
    val dark = LocalMode.current.isDark()
    return when (kind) {
        ReadingKind.WebNovel -> if (dark) Color(0xFF9A82DB) else Color(0xFF6750A4)
        ReadingKind.Book -> if (dark) Color(0xFF26A69A) else Color(0xFF00897B)
        ReadingKind.Comic -> if (dark) Color(0xFFD97F1F) else Color(0xFFC46A00)
    }
}

/** Sets the goals: minutes a day and books a year, each of which can be off. */
@Composable
private fun GoalsDialog(settings: Settings, onDismiss: () -> Unit) {
    var minutes by remember { mutableIntStateOf(settings.minutesGoal) }
    var books by remember { mutableIntStateOf(settings.booksGoal) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reading goals") },
        text = {
            Column {
                Stepper("Each day", if (minutes == 0) "Off" else "$minutes min", minutes > 0, onLess = { minutes -= 5 }, onMore = { minutes = minOf(minutes + 5, MOST_MINUTES) })
                Stepper("Books this year", if (books == 0) "Off" else "$books", books > 0, onLess = { books-- }, onMore = { books = minOf(books + 1, MOST_BOOKS) })
                Text(
                    "Take a goal down to Off to stop using it. Your streak counts every day with 5 minutes of reading, with or without a goal.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                settings.minutesGoal = minutes
                settings.booksGoal = books
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Stepper(name: String, value: String, canLower: Boolean, onLess: () -> Unit, onMore: () -> Unit) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        OutlinedIconButton(onClick = onLess, enabled = canLower) { Text("−", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { contentDescription = "Less" }) }
        Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, modifier = Modifier.width(72.dp))
        OutlinedIconButton(onClick = onMore) { Text("+", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { contentDescription = "More" }) }
    }
}

/** Today's reading and the streak on the welcome screen, which opens the stats. Nothing shows before the first reading. */
@Composable
fun TodayLine(stats: ReadingStats, settings: Settings, onClick: () -> Unit) {
    val sessions by remember { stats.dao.sessions() }.collectAsState(emptyList())
    if (sessions.isEmpty()) return
    val today = LocalDate.now().toEpochDay()
    val days = msByDay(sessions)
    val minutes = minutesOn(days, today)
    val goal = settings.minutesGoal
    val streak = streakOf(days, today).now
    Surface(onClick, Modifier.padding(top = 18.dp).fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (goal > 0) "$minutes of $goal min today" else "$minutes min today", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (streak > 0) Quiet(streakText(streak))
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, Modifier.size(22.dp))
            }
            if (goal > 0) {
                LinearProgressIndicator(progress = { (minutes / goal.toFloat()).coerceAtMost(1f) }, drawStopIndicator = {}, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
private fun Fact(name: String, value: String) {
    Row(Modifier.padding(vertical = 7.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun hourText(hour: Int): String = LocalTime.of(hour, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** Fewer chapters than this give no useful average. */
private const val ENOUGH_CHAPTERS = 3

private const val MOST_MINUTES = 600
private const val MOST_BOOKS = 365
