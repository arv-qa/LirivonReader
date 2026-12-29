package com.arvqa.novelreader.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.incognito.LocalMode

/** A line of a side menu, with [count] at its end if there is one. */
@Composable
internal fun MenuItem(name: String, icon: Int, selected: Boolean, count: Int? = null, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(name) },
        badge = count?.let { { Text(it.toString()) } },
        selected = selected,
        onClick = onClick,
        icon = { Icon(painterResource(icon), contentDescription = null) },
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

/** The name of the section at the top of its side menu, and under it that this is incognito mode. */
@Composable
internal fun MenuTitle(section: String) {
    Column(Modifier.padding(horizontal = 28.dp, vertical = 20.dp)) {
        Text(section, style = MaterialTheme.typography.titleLarge)
        if (LocalMode.current.incognito) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IncognitoMark(Modifier.size(20.dp))
                Text("Incognito mode", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** The line of both side menus that goes to incognito mode, or back. */
@Composable
internal fun SwitchModeItem() {
    val mode = LocalMode.current
    if (mode.incognito) {
        MenuItem("Leave incognito mode", R.drawable.ic_arrow_back, selected = false, onClick = mode.onSwitch)
    } else {
        MenuItem("Go to incognito mode", R.drawable.ic_incognito, selected = false, onClick = mode.onSwitch)
    }
}
