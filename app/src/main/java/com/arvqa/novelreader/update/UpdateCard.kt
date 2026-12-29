package com.arvqa.novelreader.update

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** On the welcome screen, a newer version to download or ignore. Nothing shows when there is none, or it was ignored. */
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val release = UpdateJob.available ?: return
    Surface(Modifier.padding(top = 18.dp).fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Lirivon ${release.tag} is available", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.align(Alignment.End).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { UpdateJob.ignore(context, release) }) { Text("Ignore") }
                Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl))) }) { Text("Download") }
            }
        }
    }
}
