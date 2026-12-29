package com.arvqa.novelreader.reader

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.appearance.LocalDateTimeFormats
import com.arvqa.novelreader.settings.Settings
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

private val SPEEDS = 0.5f..3f

private val SLEEP_MINUTES = listOf(15, 30, 45, 60)

/** Shown with the title being read aloud: its speed and when it stops, the options, and a button that ends it. */
@Composable
fun AloudBar(settings: Settings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var showOptions by remember { mutableStateOf(false) }
    val stops = when {
        ReadAloud.sleepAtEnd -> "stops after this chapter"
        else -> ReadAloud.sleepAt?.let { at ->
            val time = LocalTime.now().plus(at - SystemClock.elapsedRealtime(), ChronoUnit.MILLIS)
            "stops at ${LocalDateTimeFormats.current.time(time)}"
        }
    }
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(listOfNotNull("Read aloud", speedText(settings.aloudSpeed), stops).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = { showOptions = true }) {
            Icon(painterResource(R.drawable.ic_tune), contentDescription = "Speed, voice and sleep timer")
        }
        IconButton(onClick = { ReadAloud.stop(context) }) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Stop reading aloud")
        }
    }
    if (showOptions) AloudSheet(settings, onDismiss = { showOptions = false })
}

/** How read aloud speaks, and when it stops. A new speed or voice is heard at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AloudSheet(settings: Settings, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Set once the phone's speech engine has started, for its voices.
    var speech by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        lateinit var starting: TextToSpeech
        starting = TextToSpeech(context.applicationContext) { if (it == TextToSpeech.SUCCESS) speech = starting }
        onDispose { starting.shutdown() }
    }
    var speed by remember { mutableFloatStateOf(settings.aloudSpeed) }
    var showVoices by remember { mutableStateOf(false) }
    fun hearIt() {
        if (ReadAloud.playing) ReadAloud.resume(context)
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Read aloud", style = MaterialTheme.typography.titleLarge)
            Text("Speed: ${speedText(speed)}", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = speed,
                // In tenths, which adding up steps would miss.
                onValueChange = { speed = (it * 10).roundToInt() / 10f },
                onValueChangeFinished = {
                    settings.aloudSpeed = speed
                    hearIt()
                },
                valueRange = SPEEDS,
                steps = 24,
            )
            speech?.let { engine ->
                val voices = remember(engine) { voicesOf(engine.voices.orEmpty(), Locale.getDefault()) }
                if (voices.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Voice", style = MaterialTheme.typography.titleSmall)
                            Text(voices.find { it.second.name == settings.aloudVoice }?.first ?: "The phone's voice", style = MaterialTheme.typography.bodyMedium)
                        }
                        OutlinedButton(onClick = { showVoices = true }) { Text("Change") }
                    }
                    if (showVoices) {
                        VoiceDialog(
                            voices,
                            settings.aloudVoice,
                            onPick = { voice ->
                                settings.aloudVoice = voice?.name
                                if (ReadAloud.playing) {
                                    hearIt()
                                } else {
                                    engine.voice = voice ?: engine.defaultVoice
                                    val words = ReadAloud.chapter?.blocks?.getOrNull(ReadAloud.paragraph)?.text.orEmpty()
                                    engine.speak(words.take(SAMPLE), TextToSpeech.QUEUE_FLUSH, null, "sample")
                                }
                            },
                            onDismiss = {
                                engine.stop()
                                showVoices = false
                            },
                        )
                    }
                }
            }
            val hasChapters = ReadAloud.title?.chapters != false
            if (hasChapters) Toggle("Go on to the next chapter", settings.aloudContinue) { settings.aloudContinue = it }
            Text("Sleep timer", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = ReadAloud.sleepAt == null && !ReadAloud.sleepAtEnd, onClick = { ReadAloud.sleep() }, label = { Text("Off") })
                SLEEP_MINUTES.forEach { minutes ->
                    FilterChip(selected = ReadAloud.sleepMinutes == minutes, onClick = { ReadAloud.sleep(minutes) }, label = { Text("$minutes min") })
                }
                if (hasChapters) FilterChip(selected = ReadAloud.sleepAtEnd, onClick = { ReadAloud.sleep(atEnd = true) }, label = { Text("End of chapter") })
            }
        }
    }
}

/** How much of the paragraph a voice picked while reading is paused says. */
private const val SAMPLE = 100

@Composable
private fun VoiceDialog(voices: List<Pair<String, Voice>>, picked: String?, onPick: (Voice?) -> Unit, onDismiss: () -> Unit) {
    @Composable
    fun Choice(label: String, voice: Voice?) {
        Row(Modifier.fillMaxWidth().clickable { onPick(voice) }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = picked == voice?.name, onClick = { onPick(voice) })
            Text(label)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Voice") },
        text = {
            LazyColumn {
                item { Choice("The phone's voice", null) }
                items(voices) { (label, voice) -> Choice(label, voice) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** "1×" or "1.5×". */
internal fun speedText(speed: Float): String = "${"%.1f".format(Locale.US, speed).removeSuffix(".0")}×"

/**
 * The [voices] on the phone that work without a connection, with a name to pick each by: its language, and a
 * number when there are several. Those in the [phone]'s language come first.
 */
internal fun voicesOf(voices: Collection<Voice>, phone: Locale): List<Pair<String, Voice>> = voices
    .filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
    .groupBy { it.locale }.entries
    .sortedWith(compareBy({ it.key.language != phone.language }, { it.key != phone }, { it.key.getDisplayName(phone) }))
    .flatMap { (locale, same) ->
        val name = locale.getDisplayName(phone)
        same.sortedBy { it.name }.mapIndexed { i, voice -> (if (same.size == 1) name else "$name ${i + 1}") to voice }
    }
