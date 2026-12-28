package com.arvqa.novelreader.storage

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.arvqa.novelreader.feedback.SessionLog
import java.io.File
import java.io.IOException

/**
 * The app's own files that the reader may want to see, in one folder at the top of the
 * phone's storage: NovelReader. It stays when the app is uninstalled. The app can use it only
 * once the reader has given it access to all files. Until then the files are in
 * Android/media/com.arvqa.novelreader/NovelReader, which Android deletes with the app.
 * The database, settings, website data and compiled filters stay in private storage.
 *
 * Which of the two it is stays the same until the app starts again; [restartApp] moves over.
 * The first use of a folder makes it, and moves the files of earlier versions into it, so
 * call these off the main thread. [hasAccess], [lost] and [ask] are quick.
 */
class AppFolder(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences("app_folder", Context.MODE_PRIVATE) }
    private val top = File(Environment.getExternalStorageDirectory(), NAME)

    /** Whether the reader has given the app access to all files. */
    val hasAccess: Boolean
        get() = if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    /** What this run of the app goes by, so access given halfway doesn't mix up the two folders. */
    private val hadAccess by lazy { hasAccess }

    /** The files are in the top folder but this run can't read them, as the reader took the access back. They are not gone. */
    val lost: Boolean get() = !hadAccess && prefs.getBoolean(USED, false)

    /** Whether to ask for the access: once, and again whenever it is [lost]. */
    val ask: Boolean get() = !hasAccess && (lost || !prefs.getBoolean(ASKED, false))

    /** Doesn't [ask] again, unless the access is lost. */
    fun asked() = prefs.edit().putBoolean(ASKED, true).apply()

    private val root: File by lazy {
        val root = if (hadAccess) topFolder() else ownFolder()
        FOLDERS.forEach { File(root, it).mkdirs() }
        // Keeps book covers and pictures out of the phone's gallery.
        runCatching { File(root, ".nomedia").createNewFile() }
        if (root == top) {
            // Versions before 7.5.1 kept the backups there.
            val old = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), NAME)
            moveBackups(old, File(root, BACKUPS))
        }
        root
    }

    private fun ownFolder(): File {
        @Suppress("DEPRECATION") // Its replacement, MediaStore, is for pictures, music and video.
        val shared = context.externalMediaDirs.firstOrNull()?.let { File(it, NAME) }
        // Private storage when the phone doesn't offer the shared folder.
        return shared?.takeIf { it.isDirectory || it.mkdirs() } ?: File(context.filesDir, NAME)
    }

    private fun topFolder(): File {
        val moved = moveFolder(ownFolder(), top)
        // Once the top folder is in use it stays so, even when a few files could not follow.
        if (moved != top && !prefs.getBoolean(USED, false)) return moved
        if (!top.isDirectory && !top.mkdirs()) return ownFolder()
        prefs.edit().putBoolean(USED, true).apply()
        return top
    }

    val logs: File by lazy { File(root, LOGS) }

    /** The automatic backups. */
    val backups: File by lazy { File(root, BACKUPS) }

    /** Copies of books added by a link, which are cleared when they take too much room. */
    val cachedBooks: File by lazy { File(root, CACHE) }

    /** Copies of books added by a link that the reader chose to keep on the phone. */
    val keptBooks: File by lazy { File(root, BOOKS) }

    /** The chapters of downloaded novels. */
    val novels: File by lazy { moved("downloads", NOVELS) }

    /** The chapters saved one at a time from Reader Mode. */
    val savedChapters: File by lazy { moved("offline", SAVED) }

    private fun moved(old: String, new: String): File = moveFolder(File(context.filesDir, old), File(root, new))

    private companion object {
        const val NAME = "NovelReader"
        const val USED = "used_top_folder"
        const val ASKED = "asked"
        const val LOGS = "Logs"
        const val BACKUPS = "Backups"
        const val CACHE = "Cache"
        const val BOOKS = "Books"
        const val NOVELS = "Chapters/Novels"
        const val SAVED = "Chapters/Saved"
        val FOLDERS = listOf(LOGS, BACKUPS, CACHE, BOOKS, NOVELS, SAVED)
    }
}

/**
 * Moves the files in [from] to [to], beside any already there, and returns the folder to
 * use: [to], or still [from] when they can't all be moved, as when storage is full. [from]
 * counts until every file is copied, so stopping the app at any point loses nothing.
 */
internal fun moveFolder(from: File, to: File): File {
    // Renamed before it is deleted, so half a folder is never moved again over newer files.
    val done = File(from.path + ".moved")
    done.deleteRecursively()
    if (!from.exists()) return to
    val new = !to.exists()
    // At once, when both are in the same storage.
    if (new && from.renameTo(to)) {
        SessionLog.log("Storage: moved ${to.name}")
        return to
    }
    return try {
        from.copyRecursively(to, overwrite = true)
        if (!from.renameTo(done)) throw IOException("The old folder can't be renamed")
        done.deleteRecursively()
        SessionLog.log("Storage: copied ${to.name}")
        to
    } catch (e: IOException) {
        SessionLog.log("Storage: ${to.name} not moved", e)
        if (new) to.deleteRecursively()
        from
    }
}
