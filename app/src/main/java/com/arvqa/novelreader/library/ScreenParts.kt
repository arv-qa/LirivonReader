package com.arvqa.novelreader.library

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R

/** Back, at the start of a screen's title. */
@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
    }
}

/** The name of a part of a screen. */
@Composable
internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

/** A rounded card in [color] around [content]. */
@Composable
internal fun Card(color: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = color) { Column(Modifier.padding(16.dp)) { content() } }
}

/** How far through something the reader is, from 0 to 1, as a whole percentage. */
internal fun percentText(part: Float) = "${(part * 100).toInt()}%"

/** The tick box over the corner of a cover while books or novels are being selected, ticked when [picked]. */
@Composable
internal fun BoxScope.SelectionTick(picked: Boolean) {
    Surface(Modifier.align(Alignment.TopEnd).padding(4.dp), shape = RoundedCornerShape(4.dp)) { Checkbox(picked, onCheckedChange = null, Modifier.padding(4.dp)) }
}

/** The switch that turns a history on and off, and the button that clears it, which is off while there is [nothing] in it. */
@Composable
internal fun HistoryControls(recording: Boolean, onRecording: (Boolean) -> Unit, nothing: Boolean, onClear: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
        Text("Record history", modifier = Modifier.padding(end = 12.dp))
        Switch(checked = recording, onCheckedChange = onRecording)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onClear, enabled = !nothing) { Text("Clear history") }
    }
}
