package com.arvqa.novelreader.storage

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.arvqa.novelreader.feedback.SessionLog

internal const val LOST_ACCESS = "Your downloaded chapters and backups are still on your phone, but the app needs access to all files to open them."

/** Opens Android's own question about access to all files. The app restarts once it has it. */
@Composable
internal fun rememberAllowAccess(folder: AppFolder): () -> Unit {
    val context = LocalContext.current

    fun answered() {
        SessionLog.log("Storage: access to all files ${folder.hasAccess}")
        if (folder.hasAccess) restartApp(context)
    }

    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answered() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answered() }
    return {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                settings.launch(accessSettings(context))
            } catch (e: ActivityNotFoundException) {
                // Some phones have only the list of all apps.
                settings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}

/** Asks for access to all files, for the Lirivon folder. */
@Composable
fun FolderAccess(folder: AppFolder, onSkip: () -> Unit) {
    val allow = rememberAllowAccess(folder)
    fun skip() {
        folder.asked()
        onSkip()
    }
    AlertDialog(
        onDismissRequest = ::skip,
        title = { Text(if (folder.lost) "Lirivon can't reach its folder" else "Keep your files in one folder?") },
        text = {
            Text(
                if (folder.lost) {
                    LOST_ACCESS
                } else {
                    "Lirivon can keep its chapters, books, backups and logs in a Lirivon folder on your phone, which stays if you uninstall the app. " +
                        "Android calls this access to all files. The app uses it only for that folder.\n\n" +
                        "Without it, Android deletes these files when you uninstall the app."
                },
            )
        },
        confirmButton = { TextButton(onClick = allow) { Text("Allow access") } },
        dismissButton = { TextButton(onClick = ::skip) { Text("Not now") } },
    )
}

@RequiresApi(30)
private fun accessSettings(context: Context) =
    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))

/** Closes the app and opens it again, so nothing goes on using the files' old place while they move. */
private fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(launch.component))
    SessionLog.flush()
    Runtime.getRuntime().exit(0)
}
