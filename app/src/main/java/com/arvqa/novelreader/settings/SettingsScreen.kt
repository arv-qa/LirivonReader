package com.arvqa.novelreader.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.feedback.feedbackUrl
import com.arvqa.novelreader.incognito.IncognitoMark
import com.arvqa.novelreader.incognito.LocalMode

/** What belongs to the whole app, opened from the menus of both Web Novels and Books. */
@Composable
fun SettingsScreen(onAppearance: () -> Unit, onStats: () -> Unit, onStorage: () -> Unit, onAbout: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val incognito = LocalMode.current.incognito
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    Surface(modifier.fillMaxSize()) {
        Column {
            SettingsTitle("Settings", onBack)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                Item(R.drawable.ic_palette, "Appearance", if (incognito) "Theme, date and time" else "Themes, dark mode, date and time", onAppearance)
                Item(R.drawable.ic_bar_chart, "Reading stats", "Time read, streaks and goals", onStats)
                Item(R.drawable.ic_folder, "Storage and backups", if (incognito) "Your files and backups" else "Your files, automatic and cloud backups", onStorage)
                // Feedback is public, and carries the log.
                if (!incognito) {
                    Item(R.drawable.ic_feedback, "Send feedback", "Report a problem or share an idea") {
                        val url = feedbackUrl(version, Build.VERSION.RELEASE, "${Build.MANUFACTURER} ${Build.MODEL}", "", SessionLog.lines())
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                }
                Item(R.drawable.ic_info, "About and updates", "Version $version", onAbout)
            }
        }
    }
}

/** The top of Settings and of Appearance, with a Back button. */
@Composable
internal fun SettingsTitle(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
        }
        IncognitoMark(Modifier.padding(end = 8.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun Item(icon: Int, title: String, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        TitleAndText(title, text)
    }
}

/** A line of the settings: its [title], and under it what it holds or is set to. */
@Composable
internal fun TitleAndText(title: String, text: String) {
    Column {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
