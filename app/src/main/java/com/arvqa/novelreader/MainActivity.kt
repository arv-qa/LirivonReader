package com.arvqa.novelreader

import android.Manifest
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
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
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import com.arvqa.novelreader.home.ContinueReading
import com.arvqa.novelreader.home.WelcomeScreen
import com.arvqa.novelreader.incognito.IncognitoActivity
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.incognito.Mode
import com.arvqa.novelreader.incognito.PrivateTyping
import com.arvqa.novelreader.incognito.isDark
import com.arvqa.novelreader.novels.ShelfItem
import com.arvqa.novelreader.novels.pageAddress
import com.arvqa.novelreader.reader.ReadAloud
import com.arvqa.novelreader.stats.StatsScreen
import com.arvqa.novelreader.stats.TodayLine
import com.arvqa.novelreader.storage.FolderAccess
import com.arvqa.novelreader.storage.StorageScreen
import com.arvqa.novelreader.update.UpdateJob
import com.arvqa.novelreader.update.WhatsNewDialog

/** The whole app. [IncognitoActivity] is the same with incognito mode's library. */
open class MainActivity : FragmentActivity() {
    /** The welcome screen is up, asking for Web Novels or Books. */
    private var welcome by mutableStateOf(false)

    /** The address another app shared, until the Add a novel dialog shows it. */
    private var sharedAddress by mutableStateOf<String?>(null)

    /** The novel picked on the welcome screen, until it opens. */
    private var novelToResume by mutableStateOf<ShelfItem?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        dropRestoredBookPages(supportFragmentManager) { super.onCreate(savedInstanceState) }
        val app = application as NovelReaderApp
        if (app.incognito) SystemBarStyle.dark(Color.TRANSPARENT).let { enableEdgeToEdge(it, it) } else enableEdgeToEdge()
        // Update notifications need this on Android 13+. Android stops asking after two refusals.
        if (!app.incognito && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Here, not when the app's process starts, because only an app on screen may start a download.
        app.downloads.resumeOnOpen()
        // Not when Android brings a closed app back as it was, or when it opens for a book or a novel.
        if (savedInstanceState == null && !app.incognito) {
            welcome = !openFrom(intent)
            UpdateJob.checkInBackground(app)
        }
        setContent {
            // Full screen hides the phone's bars; a swipe from the edge shows them for a moment.
            LaunchedEffect(app.settings.fullScreen) {
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (app.settings.fullScreen) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            }
            val mode = Mode(app.incognito, ::switchMode)
            val dark = mode.isDark()
            // The bars' icons and the window behind the screens turn with the colours, as the phone's change doesn't restart this.
            LaunchedEffect(dark) {
                if (app.incognito) return@LaunchedEffect
                enableEdgeToEdge()
                window.setBackgroundDrawableResource(R.color.window)
            }
            AppTheme(mode, dark) {
                var stats by rememberSaveable { mutableStateOf(false) }
                // Under all others: Back from incognito mode goes to normal mode, not out of the app.
                if (app.incognito) BackHandler { switchMode() }
                // The camera cutout counts too, so the page stays clear of it when the status bar is hidden.
                Scaffold(modifier = Modifier.fillMaxSize().then(if (welcome) BEHIND_WELCOME else Modifier), contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)) { padding ->
                    var link by rememberSaveable { mutableStateOf<String?>(null) }
                    var storage by rememberSaveable { mutableStateOf(false) }
                    var about by rememberSaveable { mutableStateOf(false) }
                    // Web Novels stays underneath Books, so its tabs are as they were on return.
                    BrowserScreen(
                        app.filterEngine, app::loadFilters, app.database, app.settings, app.downloads, app.shelf, app.stats,
                        shown = !app.settings.inBooks,
                        onBooks = { app.settings.inBooks = true },
                        link = link,
                        onLinkOpened = { link = null },
                        shared = sharedAddress,
                        onSharedOpened = { sharedAddress = null },
                        resume = novelToResume,
                        onResumed = { novelToResume = null },
                        onAddBook = {
                            app.settings.inBooks = true
                            // The address behind a Download button often works only for a while.
                            app.books.addLink(it, keep = true)
                        },
                        onStats = { stats = true },
                        onStorage = { storage = true },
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
                            onStats = { stats = true },
                            onStorage = { storage = true },
                            onAbout = { about = true },
                            modifier = Modifier.padding(padding),
                        )
                    }
                    if (stats) {
                        BackHandler { stats = false }
                        StatsScreen(app.stats, app.settings, app.books, onBack = { stats = false }, modifier = Modifier.padding(padding))
                    }
                    if (storage) {
                        BackHandler { storage = false }
                        StorageScreen(app.folder, app.autoBackup, app.cloudBackup, app.database, app.settings, app.books, onBack = { storage = false }, modifier = Modifier.padding(padding))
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
                    ) {
                        TodayLine(app.stats, app.settings) {
                            stats = true
                            welcome = false
                        }
                        ContinueReading(
                            app.database,
                            app.books,
                            onNovel = {
                                novelToResume = it
                                open(false)
                            },
                            onBook = {
                                app.books.toOpen = it.id
                                open(true)
                            },
                        )
                    }
                } else if (!app.incognito) {
                    WhatsNewDialog()
                }
                var askForFolder by remember { mutableStateOf(app.folder.ask) }
                // A backup is looked for once it is known which folder the app has.
                if (askForFolder) FolderAccess(app.folder, onSkip = { askForFolder = false }) else if (!app.incognito) RestoreBackup(app.autoBackup)
            }
        }
    }

    /** Incognito mode closes once normal mode is on screen, so Back and the recent apps can't return to it. */
    override fun onResume() {
        super.onResume()
        val app = application as NovelReaderApp
        app.stats.onScreen = true
        if (!app.incognito) IncognitoActivity.close(this)
    }

    override fun onPause() {
        super.onPause()
        (application as NovelReaderApp).stats.onScreen = false
    }

    /** Every touch and key press comes by here, so the reading stats know the reader is there. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        (application as NovelReaderApp).stats.touched()
    }

    /** Leaving the app saves a backup, so a recent one is there when it is needed. The backups' folder is open to other apps, so not in incognito mode. */
    override fun onStop() {
        super.onStop()
        val app = application as NovelReaderApp
        if (!app.incognito) app.autoBackup.save()
    }

    /** Goes to incognito mode, in the section that is open, or from there back to normal mode as it was. */
    private fun switchMode() {
        val app = application as NovelReaderApp
        // The other mode could start speaking too.
        if (ReadAloud.playing) ReadAloud.pause(this)
        startActivity(if (app.incognito) Intent(this, MainActivity::class.java) else IncognitoActivity.intent(this, books = app.settings.inBooks))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (openFrom(intent)) welcome = false
    }

    /** Opens what another app opened or shared with this one, if [intent] is about something, and says whether it was: a book for Books, or a novel's page as a link. */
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
        sharedAddress = pageAddress(text) ?: text.trim()
        app.settings.inBooks = false
        return true
    }
}

/** The app's colours. */
@Composable
private fun AppTheme(mode: Mode, dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(if (dark) darkColorScheme() else lightColorScheme()) {
        CompositionLocalProvider(LocalMode provides mode) { PrivateTyping(content) }
    }
}

/** Compose blurs only on Android 12 and later; before that the welcome screen fades the app more. */
private val CAN_BLUR = Build.VERSION.SDK_INT >= 31

/** The app behind the welcome screen: blurred, and skipped by screen readers. */
private val BEHIND_WELCOME = Modifier.blur(9.dp).clearAndSetSemantics {}
