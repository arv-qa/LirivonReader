package com.arvqa.novelreader.books

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.data.isWebUrl
import org.readium.r2.shared.publication.Link

/** A footnote, as the [html] in it, and the [link] to where it is in the book. */
internal class Note(val html: String, val link: Link)

/** Shows [note] over the page. [onGo] goes to it in the book, and [onLink] opens a web link in it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteSheet(note: Note, onLink: (String) -> Unit, onGo: () -> Unit, onDismiss: () -> Unit) {
    val text = remember(note) {
        val all = AnnotatedString.fromHtml(note.html, linkInteractionListener = { link -> (link as? LinkAnnotation.Url)?.url?.takeIf(::isWebUrl)?.let(onLink) })
        all.subSequence(0, all.trimEnd().length)
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text(text)
            TextButton(onClick = onGo) { Text("Go to the note") }
        }
    }
}
