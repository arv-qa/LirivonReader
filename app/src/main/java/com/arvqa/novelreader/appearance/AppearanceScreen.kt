package com.arvqa.novelreader.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.settings.SettingsTitle
import com.arvqa.novelreader.settings.TitleAndText
import java.time.LocalDate
import java.time.LocalTime

/** Light or dark, the colours for each, and how dates and times are written. Incognito mode is always dark, so it has only the dark themes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceScreen(settings: Settings, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val incognito = LocalMode.current.incognito
    val mode = if (incognito) LightOrDark.Dark else settings.lightOrDark
    Surface(modifier.fillMaxSize()) {
        Column {
            SettingsTitle("Appearance", onBack)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                if (incognito) {
                    Note("Incognito mode is always dark.")
                } else {
                    Heading("Mode")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        LightOrDark.entries.forEachIndexed { i, it ->
                            SegmentedButton(mode == it, onClick = { settings.lightOrDark = it }, shape = SegmentedButtonDefaults.itemShape(i, LightOrDark.entries.size)) { Text(it.name) }
                        }
                    }
                    if (mode == LightOrDark.System) Note("Follows your phone: the light theme, or the dark one while its dark mode is on.")
                }
                if (mode != LightOrDark.Dark) {
                    Heading("Light theme")
                    Themes(ColorTheme.choices(dark = false), settings.lightTheme) { settings.lightTheme = it }
                }
                if (mode != LightOrDark.Light) {
                    Heading("Dark theme")
                    Themes(ColorTheme.choices(dark = true), settings.darkTheme) { settings.darkTheme = it }
                }
                Note("Web pages keep their site's own colours. Reader Mode and books have themes of their own, under Aa.")

                val formats = LocalDateTimeFormats.current
                val today = LocalDate.now()
                Heading("Date and time")
                Format("Date format", DateStyle.entries, settings.dateStyle, { settings.dateStyle = it }) { formats.copy(dateStyle = it).date(today) }
                Format("Time format", TimeStyle.entries, settings.timeStyle, { settings.timeStyle = it }) { formats.copy(timeStyle = it).time(EXAMPLE) }
            }
        }
    }
}

/** After noon, so the 12-hour and the 24-hour clock differ. */
private val EXAMPLE = LocalTime.of(21, 41)

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp))
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp))
}

/** The [themes] to pick from, three in a row. */
@Composable
private fun Themes(themes: List<ColorTheme>, selected: ColorTheme, onSelect: (ColorTheme) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        themes.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { ThemeTile(it, it == selected, Modifier.weight(1f)) { onSelect(it) } }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A small screen in the colours of [theme], over its name. */
@Composable
private fun ThemeTile(theme: ColorTheme, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = theme.colors()
    val shape = RoundedCornerShape(14.dp)
    val edge = if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    Column(modifier.clip(shape).selectable(selected, role = Role.RadioButton, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(92.dp).clip(shape).background(colors.surface).then(edge).padding(11.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Bar(56.dp, 7.dp, colors.onSurface)
                Bar(36.dp, 7.dp, colors.onSurfaceVariant)
                Box(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainerHighest))
                Bar(34.dp, 14.dp, colors.primary)
            }
            if (selected) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.align(Alignment.BottomEnd).size(20.dp).background(MaterialTheme.colorScheme.primary, CircleShape).padding(2.dp),
                )
            }
        }
        Text(theme.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
    }
}

@Composable
private fun Bar(width: Dp, height: Dp, color: Color) {
    Box(Modifier.width(width).height(height).background(color, CircleShape))
}

/** A line that opens a dialog with the [styles] to pick from, each shown by its [example]. The first is the phone's. */
@Composable
private fun <T> Format(title: String, styles: List<T>, selected: T, onSelect: (T) -> Unit, example: (T) -> String) {
    var open by remember { mutableStateOf(false) }
    fun name(style: T) = if (style == styles.first()) "Same as the phone (${example(style)})" else example(style)
    Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 20.dp, vertical = 14.dp)) { TitleAndText(title, name(selected)) }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                styles.forEach { style ->
                    Row(
                        Modifier.fillMaxWidth().selectable(style == selected, role = Role.RadioButton) {
                            onSelect(style)
                            open = false
                        }.padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(style == selected, onClick = null)
                        Text(name(style), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
    )
}
