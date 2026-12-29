package com.arvqa.novelreader.incognito

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.res.painterResource
import com.arvqa.novelreader.R
import java.io.File

/*
 * Incognito mode is the same app in a second process, which the manifest gives its activities and
 * services. All that process keeps goes through [IncognitoStorage], so neither mode can reach the
 * other's library by accident. Its web pages' cookies and storage are apart too, and only the
 * compiled ad filters are shared (see NovelReaderApp).
 */

/** Ends the name of the process that incognito mode runs in. */
const val INCOGNITO_PROCESS = ":incognito"

/** The one folder with all that incognito mode keeps, besides its settings and website data. The rules in res/xml leave it out of Android's backup. */
private const val FOLDER = "incognito"

/** Gives the app folders, databases and settings of its own, inside its private storage. */
class IncognitoStorage(base: Context) : ContextWrapper(base) {
    private fun folder(parent: File, name: String) = File(parent, name).apply { mkdirs() }

    private val root get() = folder(baseContext.dataDir, FOLDER)

    override fun getFilesDir(): File = folder(root, "files")

    override fun getNoBackupFilesDir(): File = folder(root, "no_backup")

    /** In the phone's cache, so Android can clear it. */
    override fun getCacheDir(): File = folder(baseContext.cacheDir, FOLDER)

    override fun getDatabasePath(name: String): File = File(folder(root, "databases"), name)

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = super.getSharedPreferences("incognito_$name", mode)

    override fun deleteSharedPreferences(name: String): Boolean = super.deleteSharedPreferences("incognito_$name")
}

/** The database file [name] of the mode that isn't running here. [context] is the plain one, from before [IncognitoStorage]. */
internal fun otherDatabase(context: Context, incognito: Boolean, name: String): File =
    if (incognito) context.getDatabasePath(name) else IncognitoStorage(context).getDatabasePath(name)

/**
 * Whether a book in the library at [database] is read from [uri]. Android gives the app, not each
 * mode, access to a file, so it is given back only when neither mode needs it. When in doubt, it is needed.
 */
internal fun hasBookAt(database: File, uri: String): Boolean {
    if (!database.exists()) return false
    return try {
        // Without a handler, Android deletes a database it takes for damaged.
        SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READONLY, DatabaseErrorHandler {}).use { db ->
            db.rawQuery("SELECT 1 FROM book WHERE uri = ?", arrayOf(uri)).use { it.moveToFirst() }
        }
    } catch (e: SQLiteException) {
        true
    }
}

/** Which mode the screens are in, and how to go to the other one. */
class Mode(val incognito: Boolean, val onSwitch: () -> Unit)

val LocalMode = staticCompositionLocalOf { Mode(incognito = false, onSwitch = {}) }

/** Whether the screens are dark: always in incognito mode, and otherwise when the phone is. */
@Composable
fun Mode.isDark() = incognito || isSystemInDarkTheme()

private fun EditorInfo.dontLearn() {
    imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
}

/** Asks the keyboard not to learn from what is typed in the text fields of [content], in incognito mode only. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PrivateTyping(content: @Composable () -> Unit) {
    if (!LocalMode.current.incognito) return content()
    InterceptPlatformTextInput(
        interceptor = { request, next ->
            next.startInputMethod(PlatformTextInputMethodRequest { info -> request.createInputConnection(info).also { info.dontLearn() } })
        },
        content = content,
    )
}

/** Shows incognito mode's web pages, and asks the keyboard not to learn from what is typed in them. */
class IncognitoWebView(context: Context) : WebView(context) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? = super.onCreateInputConnection(outAttrs).also { outAttrs.dontLearn() }
}

/** The hat and glasses beside a title, in incognito mode only. */
@Composable
fun IncognitoMark(modifier: Modifier = Modifier) {
    if (LocalMode.current.incognito) {
        Icon(painterResource(R.drawable.ic_incognito), contentDescription = "Incognito mode", tint = MaterialTheme.colorScheme.primary, modifier = modifier)
    }
}
