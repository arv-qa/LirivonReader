package com.arvqa.novelreader.incognito

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import com.arvqa.novelreader.MainActivity
import com.arvqa.novelreader.NovelReaderApp

/**
 * The app in incognito mode. Each time it comes back on screen, [UnlockActivity] opens over it first.
 * Only the menu in normal mode opens it: it closes when the reader goes to normal mode or leaves the app.
 */
class IncognitoActivity : MainActivity() {
    private val content get() = findViewById<View>(android.R.id.content)

    /** Another screen opened from here, such as the one that picks a file, and comes back here. */
    private var opening = false

    override fun attachBaseContext(base: Context) = super.attachBaseContext(IncognitoStorage(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        // No screenshots, and no picture of it among the recent apps.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState == null) openSection(intent)
        super.onCreate(savedInstanceState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openSection(intent)
    }

    override fun onStart() {
        super.onStart()
        // Unlocked, but the reader left before this screen was back, so it never got to lock again.
        if (Lock.asking && SystemClock.elapsedRealtime() - Lock.openedAt > UNLOCK_MS) Lock.open = false
        if (Lock.open) return
        content.visibility = View.INVISIBLE
        Lock.asking = true
        startActivity(Intent(this, UnlockActivity::class.java))
    }

    /** Not in [onStart], as a quick unlock comes back here before Android has stopped this screen. */
    override fun onResume() {
        super.onResume()
        // Still locked, so the lock screen is about to open over this one.
        if (!Lock.open) return
        opening = false
        content.visibility = View.VISIBLE
        Lock.asking = false
    }

    override fun onStop() {
        super.onStop()
        // The lock screen itself may be what covers this one, and may have just been opened.
        if (!Lock.asking) Lock.open = false
    }

    /** Every way to start another screen from this one ends here. */
    @Deprecated("Deprecated in Java")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        opening = true
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
    }

    /** Home, the recent apps or another app, but not the phone's screen going off. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!opening) finishAndRemoveTask()
    }

    /** Opens the section the reader came from, when they came from normal mode. */
    private fun openSection(intent: Intent) {
        if (intent.hasExtra(BOOKS)) (application as NovelReaderApp).settings.inBooks = intent.getBooleanExtra(BOOKS, false)
    }

    companion object {
        private const val BOOKS = "books"

        /** How long this screen may take to come back once it is unlocked. */
        private const val UNLOCK_MS = 3_000L

        /** Opens incognito mode, in Books or in Web Novels. */
        fun intent(context: Context, books: Boolean): Intent = Intent(context, IncognitoActivity::class.java).putExtra(BOOKS, books)

        /** Closes incognito mode if it is open. Its downloads and read aloud go on. */
        fun close(context: Context) = context.getSystemService(ActivityManager::class.java).appTasks.forEach { task ->
            // A task that is closing already can't be asked.
            runCatching { if (task.taskInfo?.baseIntent?.component?.className == IncognitoActivity::class.java.name) task.finishAndRemoveTask() }
        }
    }
}
