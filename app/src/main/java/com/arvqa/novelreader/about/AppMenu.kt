package com.arvqa.novelreader.about

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import com.arvqa.novelreader.R
import com.arvqa.novelreader.settings.Settings

/** The three-dot button of Web Novels and of Books, with Settings after [more]. */
@Composable
fun AppMenu(onSettings: () -> Unit, more: @Composable (close: () -> Unit) -> Unit = {}) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            more { open = false }
            DropdownMenuItem(
                text = { Text("Settings") },
                onClick = {
                    open = false
                    onSettings()
                },
            )
        }
    }
}

/** [AppMenu] with Full screen, after what [first] adds. */
@Composable
fun ShelfMenu(settings: Settings, onSettings: () -> Unit, first: @Composable (close: () -> Unit) -> Unit) {
    AppMenu(onSettings) { close ->
        first(close)
        DropdownMenuItem(
            text = { Text(if (settings.fullScreen) "Exit full screen" else "Full screen") },
            onClick = {
                close()
                settings.fullScreen = !settings.fullScreen
            },
        )
    }
}
