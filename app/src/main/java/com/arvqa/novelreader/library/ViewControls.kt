package com.arvqa.novelreader.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R

/** The search box, in the place of the top bar. */
@Composable
internal fun SearchBar(query: String, hint: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(hint) },
        leadingIcon = {
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Close search") }
        },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear") }
        },
        singleLine = true,
        shape = RoundedCornerShape(50),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).focusRequester(focus),
    )
}

/** Buttons to show the library as a list or a grid. */
@Composable
internal fun ViewOptions(asList: Boolean, onChange: (asList: Boolean) -> Unit) {
    Text("View", style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(false to R.drawable.ic_grid_view, true to R.drawable.ic_view_list).forEachIndexed { i, (list, icon) ->
            SegmentedButton(
                selected = asList == list,
                onClick = { onChange(list) },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                icon = { Icon(painterResource(icon), contentDescription = null, Modifier.size(18.dp)) },
                label = { Text(if (list) "List" else "Grid") },
            )
        }
    }
}

/** Chips named [title] to pick one of [options], with a tick on the [picked] one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Options(title: String, options: List<T>, picked: T, onPick: (T) -> Unit, label: (T) -> String) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == picked,
                onClick = { onPick(option) },
                label = { Text(label(option)) },
                leadingIcon = if (option == picked) {
                    { Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp)) }
                } else {
                    null
                },
            )
        }
    }
}
