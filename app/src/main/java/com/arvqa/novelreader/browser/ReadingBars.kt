package com.arvqa.novelreader.browser

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.NovelCounts
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.library.MenuOption
import com.arvqa.novelreader.library.OptionsMenu
import com.arvqa.novelreader.library.percentText
import com.arvqa.novelreader.stats.timeFor
import java.util.Locale

/** The top of the reading view: Back to the shelf, the novel's name, its page with the chapters, the open tabs and [menu]. */
@Composable
fun ReadingTopBar(title: String, openTabs: Int, onBack: () -> Unit, onIndex: (() -> Unit)?, onTabs: () -> Unit, menu: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to your novels") }
        IncognitoMark(Modifier.padding(horizontal = 4.dp).size(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
        if (onIndex != null) {
            IconButton(onClick = onIndex) { Icon(painterResource(R.drawable.ic_view_list), contentDescription = "Chapters") }
        }
        TabsButton(openTabs, onClick = onTabs)
        menu()
    }
}

/** The top of a page opened for Books, such as a link in a book or a cloud drive's sign-in: just Close and its name. */
@Composable
fun PlainTopBar(title: String, onClose: () -> Unit, menu: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Close and go back to Books") }
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
        menu()
    }
}

/**
 * The download arrow, the same in all three modes. [onSave] saves the chapter to read offline or,
 * when it is [saved], removes it. [onNovel] opens the download of its novel's chapters, and is
 * null when the novel isn't on the shelf.
 */
@Composable
fun DownloadButton(saved: Boolean, canSave: Boolean, onSave: () -> Unit, onNovel: (() -> Unit)?) {
    OptionsMenu(
        listOf(
            MenuOption(if (saved) "Remove the saved chapter" else "Save this chapter", enabled = saved || canSave, onClick = onSave),
            MenuOption(if (onNovel != null) "Download the novel" else "Download the novel (add it first)", enabled = onNovel != null) { onNovel?.invoke() },
        ),
        icon = if (saved) R.drawable.ic_offline_pin else R.drawable.ic_download,
        description = "Download",
    )
}

/** Says that the page belongs to a novel other than the one being read, with a button to add it, or to open it when it is on the shelf. */
@Composable
fun OtherNovelStrip(other: OtherNovel, busy: Boolean, onAdd: () -> Unit, onOpen: (Long) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(if (other.shelfId == null) R.drawable.ic_bookmark_border else R.drawable.ic_bookmark), contentDescription = null)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(other.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (other.shelfId == null) "Not on your shelf" else "On your shelf", style = MaterialTheme.typography.bodySmall)
            }
            if (other.shelfId != null) {
                Button(onClick = { onOpen(other.shelfId) }) { Text("Open novel") }
            } else {
                Button(onClick = onAdd, enabled = !busy) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.padding(end = 4.dp))
                    Text(if (busy) "Adding…" else "Add novel")
                }
            }
        }
    }
}

/**
 * Previous and Next through the novel's chapter list, with where the reader is between them:
 * [title] over [line], and a bar of [percent] when the page is a chapter. Either button is off when null.
 */
@Composable
fun ChapterBar(title: String, line: String, percent: Float?, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onPrevious?.invoke() }, enabled = onPrevious != null) {
                Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = null)
                Text("Previous")
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (percent != null) {
                    LinearProgressIndicator(progress = { percent }, drawStopIndicator = {}, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp))
                }
            }
            TextButton(onClick = { onNext?.invoke() }, enabled = onNext != null) {
                Text("Next")
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
            }
        }
    }
}

/** The [ChapterBar] of the [novel] read in [tab]. At its [pace], the reader is told how long the chapter still takes. [onStep] goes to the next chapter or the one before. */
@Composable
fun NovelBar(novel: NovelCounts, tab: Tab, pace: Double?, onStep: (forward: Boolean) -> Unit) {
    val listed = tab.listed
    val chapterName = if (novel.number > 0 && !novel.followed) "chapter ${novel.number}" else novel.novel.placeTitle
    val total = "%,d".format(Locale.US, novel.total)
    ChapterBar(
        title = when {
            listed == null -> if (novel.novel.placeUrl == null) "Not started" else "Your place is kept"
            novel.followed -> listed.title?.ifEmpty { null } ?: "Your current chapter"
            listed.number > 0 -> "Chapter ${listed.number} of $total"
            else -> "Your current chapter"
        },
        line = if (listed != null) {
            listOfNotNull("${percentText(tab.percent)}", pace?.let { tab.left?.let { left -> "about ${timeFor(left, it)} left" } }).joinToString(" · ")
        } else {
            listOfNotNull(novel.novel.title ?: novel.novel.siteDomain, chapterName).joinToString(", ")
        },
        percent = if (listed != null) tab.percent else null,
        onPrevious = { onStep(false) }.takeIf { listed != null && (listed.number > 1 && !novel.followed || tab.beforeList != null) },
        onNext = { onStep(true) }.takeIf { listed != null && (listed.number in 1 until novel.total && !novel.followed || tab.afterList != null) },
    )
}
