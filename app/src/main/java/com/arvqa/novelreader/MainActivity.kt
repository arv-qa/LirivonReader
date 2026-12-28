package com.arvqa.novelreader

import android.Manifest
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import com.arvqa.novelreader.about.AboutScreen
import com.arvqa.novelreader.backup.RestoreBackup
import com.arvqa.novelreader.books.BooksScreen
import com.arvqa.novelreader.books.dropRestoredBookPages
import com.arvqa.novelreader.browser.BrowserScreen
import com.arvqa.novelreader.home.WelcomeScreen
import com.arvqa.novelreader.novels.indexAddress
import com.arvqa.novelreader.storage.FolderAccess
import com.arvqa.novelreader.update.WhatsNewDialog

class MainActivity : FragmentActivity() {
    /** The welcome screen is up, asking for Web Novels or Books. */
    private var welcome by mutableStateOf(false)

    /** The index address another app shared, until the Add a novel dialog shows it. */
    private var sharedIndex by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        dropRestoredBookPages(supportFragmentManager) { super.onCreate(savedInstanceState) }
        enableEdgeToEdge()
        val app = application as NovelReaderApp
        // Update notifications need this on Android 13+. Android stops asking after two refusals.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Here, not when the app's process starts, because only an app on screen may start a download.
        app.downloads.resumeOnOpen()
        // Not when Android brings a closed app back as it was, or when it opens for a book or a novel.
        if (savedInstanceState == null) welcome = !openFrom(intent)
        setContent {
            // Full screen hides the phone's bars; a swipe from the edge shows them for a moment.
            LaunchedEffect(app.settings.fullScreen) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (app.settings.fullScreen) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            }
            MaterialTheme {
                // The camera cutout counts too, so the page stays clear of it when the status bar is hidden.
                Scaffold(modifier = Modifier.fillMaxSize().then(if (welcome) BEHIND_WELCOME else Modifier), contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)) { padding ->
                    var link by rememberSaveable { mutableStateOf<String?>(null) }
                    var about by rememberSaveable { mutableStateOf(false) }
                    // Web Novels stays underneath Books, so its tabs are as they were on return.
                    BrowserScreen(
                        app.filterEngine, app::loadFilters, app.database, app.settings, app.downloads, app.shelf,
                        shown = !app.settings.inBooks,
                        onBooks = { app.settings.inBooks = true },
                        link = link,
                        onLinkOpened = { link = null },
                        shared = sharedIndex,
                        onSharedOpened = { sharedIndex = null },
                        onAddBook = {
                            app.settings.inBooks = true
                            // The address behind a Download button often works only for a while.
                            app.books.addLink(it, keep = true)
                        },
                        onAbout = { about = true },
                        modifier = Modifier.padding(padding),
                    )
                    if (app.settings.inBooks) {
                        BooksScreen(
                            app.books,
                            app.settings,
                            onWebNovels = { app.settings.inBooks = false },
                            onLink = {
                                link = it
                                app.settings.inBooks = false
                            },
                            onAbout = { about = true },
                            modifier = Modifier.padding(padding),
                        )
                    }
                    if (about) {
                        BackHandler { about = false }
                        AboutScreen(onBack = { about = false }, modifier = Modifier.padding(padding))
                    }
                }
                if (welcome) {
                    val open = { books: Boolean ->
                        app.settings.inBooks = books
                        welcome = false
                    }
                    WelcomeScreen(
                        blurred = CAN_BLUR,
                        onWebNovels = { open(false) },
                        onBooks = { open(true) },
                        onLeave = { moveTaskToBack(true) },
                    )
                } else {
                    WhatsNewDialog()
                }
                var askForFolder by remember { mutableStateOf(app.folder.ask) }
                // A backup is looked for once it is known which folder the app has.
                if (askForFolder) FolderAccess(app.folder, onSkip = { askForFolder = false }) else RestoreBackup(app.autoBackup)
            }
        }
    }

    /** Leaving the app saves a backup, so a recent one is there when it is needed. */
    override fun onStop() {
        super.onStop()
        (application as NovelReaderApp).autoBackup.save()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (openFrom(intent)) welcome = false
    }

    /** Opens what another app opened or shared with this one, if [intent] is about something, and says whether it was: a book for Books, or a novel's index as a link. */
    private fun openFrom(intent: Intent): Boolean {
        // Reopening the app from the recent apps repeats the intent that first started it.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        val app = application as NovelReaderApp
        val file = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (file?.scheme == ContentResolver.SCHEME_CONTENT) {
            app.settings.inBooks = true
            app.books.add(listOf(file), open = true)
            return true
        }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (intent.action != Intent.ACTION_SEND || text == null) return false
        // Text without an address shows as it is, for the reader to put right.
        sharedIndex = indexAddress(text) ?: text.trim()
        app.settings.inBooks = false
        return true
    }
}

/** Compose blurs only on Android 12 and later; before that the welcome screen fades the app more. */
private val CAN_BLUR = Build.VERSION.SDK_INT >= 31

/** The app behind the welcome screen: blurred, and skipped by screen readers. */
private val BEHIND_WELCOME = Modifier.blur(9.dp).clearAndSetSemantics {}
