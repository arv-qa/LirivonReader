package com.arvqa.novelreader.library

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R

/** A line of an [OptionsMenu]. [checked] shows a check box when not null. */
class MenuOption(val label: String, val enabled: Boolean = true, val checked: Boolean? = null, val onClick: () -> Unit)

/** One of the round buttons side by side at the top of an [OptionsMenu], as in Chrome's menu. [label] is read out by screen readers. */
class MenuButton(val label: String, @DrawableRes val icon: Int, val enabled: Boolean = true, val onClick: () -> Unit)

/** A three-dot button, or one with another [icon], for a menu of [options] under a row of [buttons]. */
@Composable
fun OptionsMenu(
    options: List<MenuOption>,
    @DrawableRes icon: Int = R.drawable.ic_more_vert,
    description: String = "More options",
    buttons: List<MenuButton> = emptyList(),
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(icon), contentDescription = description) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (buttons.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    buttons.forEach { button ->
                        FilledTonalIconButton(
                            onClick = {
                                open = false
                                button.onClick()
                            },
                            enabled = button.enabled,
                        ) { Icon(painterResource(button.icon), contentDescription = button.label) }
                    }
                }
                HorizontalDivider(Modifier.padding(bottom = 8.dp))
            }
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
