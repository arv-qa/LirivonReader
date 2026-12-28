package com.arvqa.novelreader.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arvqa.novelreader.R

/** A rounded square with the number of open tabs in it, which opens the tab list. */
@Composable
fun TabsButton(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier) {
        Box(
            Modifier.size(22.dp).border(2.dp, LocalContentColor.current, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (count > 99) "99+" else count.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The open tabs, newest last, with the selected one highlighted. */
@Composable
fun TabsScreen(
    tabs: List<Tab>,
    selected: Tab,
    onSelect: (Tab) -> Unit,
    onClose: (Tab) -> Unit,
    onNewTab: () -> Unit,
    onBack: () -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                }
                Text("Tabs", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onNewTab, modifier = Modifier.padding(end = 8.dp)) { Text("New tab") }
            }
            LazyColumn {
                items(tabs) { tab ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (tab === selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                            .clickable { onSelect(tab) }
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                tab.title?.takeIf { it.isNotBlank() } ?: tab.url.ifEmpty { "New tab" },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (tab.url.isNotEmpty()) {
                                Text(tab.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = { onClose(tab) }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Close tab")
                        }
                    }
                }
            }
        }
    }
}

/** A link pressed and held on a page ([fromPage]) or in a list of Web Novels, to open in Reader Mode when [read]. */
data class LinkMenu(val url: String, val fromPage: Boolean, val read: Boolean = false)

/** Where to open a link: a new tab, or a background tab for a link on a page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkSheet(url: String, canOpenInBackground: Boolean, onOpen: (inBackground: Boolean) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            url,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        (if (canOpenInBackground) listOf(false, true) else listOf(false)).forEach { inBackground ->
            Text(
                if (inBackground) "Open in background tab" else "Open in new tab",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.fillMaxWidth().clickable { onOpen(inBackground) }.padding(horizontal = 24.dp, vertical = 14.dp),
            )
        }
        Spacer(Modifier.padding(bottom = 24.dp))
    }
}
