package com.arvqa.novelreader.library

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Checkbox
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

/** A line of an [OptionsMenu]. [checked] shows a check box when not null. */
class MenuOption(val label: String, val enabled: Boolean = true, val checked: Boolean? = null, val onClick: () -> Unit)

/** A three-dot button, or one with another [icon], for a menu of [options]. */
@Composable
fun OptionsMenu(options: List<MenuOption>, @DrawableRes icon: Int = R.drawable.ic_more_vert, description: String = "More options") {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(icon), contentDescription = description) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    enabled = option.enabled,
                    trailingIcon = option.checked?.let { { Checkbox(checked = it, onCheckedChange = null) } },
                    onClick = {
                        open = false
                        option.onClick()
                    },
                )
            }
        }
    }
}
