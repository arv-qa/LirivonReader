package com.arvqa.novelreader.books

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebSettings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.scale
import com.arvqa.novelreader.browser.chromeUserAgent
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookDao
import com.arvqa.novelreader.data.BookShelfDao
import com.arvqa.novelreader.data.BookType
import com.arvqa.novelreader.data.BookVisit
import com.arvqa.novelreader.data.HISTORY_DAYS
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ReadingStats
import com.arvqa.novelreader.storage.AppFolder
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/**
 * The books in the Books section: adds, finds and removes them, and keeps the reader's
 * place. Books stay in the files the reader chose; only their covers are kept here, and
 * copies of the books added by a link. One for the whole app, so adding many books goes on
 * while Web Novels shows. The readers count what is read in [stats]. [usedElsewhere] says whether the other mode has a book at an address.
 */
class BookLibrary(
    private val app: Context,
    val dao: BookDao,
    val shelf: BookShelfDao,
    private val settings: Settings,
    private val folder: AppFolder,
    val stats: ReadingStats,
    private val usedElsewhere: (uri: String) -> Boolean = { false },
) {
    private val scope: CoroutineScope = MainScope()
    private val adding = Mutex()
    private val resolver = app.contentResolver
    private val folders = BookFolders(app)

    /** Whether [findNew] is at work. */
    private var looking = false

    /** The reader's own fonts. */
    val fonts by lazy { BookFonts(app) }

    /** How far adding books has come, or null when none are being added. */
    var progress by mutableStateOf<String?>(null)
        private set

    /** What came of adding or finding books, until the reader closes it. */
    var message by mutableStateOf<String?>(null)

    /** The link last added, when it gave a web page and not a book, until the reader closes the message about it. */
    var pageLink by mutableStateOf<String?>(null)

    /** Whether to open files that say they are copy-protected, for the reader to answer, or null when there is nothing to ask. */
    var protectionQuestion by mutableStateOf<CompletableDeferred<Boolean>?>(null)
        private set

    /** The answer to it, for all the books added together. */
    private var mayOpenProtected: Boolean? = null

    /** The id of a book to open now, because it was opened from another app or chosen again. */
    var toOpen by mutableStateOf<Long?>(null)

    /** Where to open [toOpen], for a highlight, instead of where the reader stopped. */
    var toOpenAt: String? = null

    init {
        // First, so no copy is tidied away because its book still names the old folder.
        scope.launch {
            adding.withLock { followCopies() }
            findComics()
            findSeries()
        }
        edit { shelf.deleteVisitsBefore(LocalDate.now().toEpochDay() - HISTORY_DAYS) }
    }

    /** Makes a [change] that goes on when the screen that asked for it closes. */
    fun edit(change: suspend BookLibrary.() -> Unit) {
        scope.launch { change() }
    }

    /** Adds the files at [uris]. With [open], opens the one added. A single file already in the library opens too. */
    fun add(uris: List<Uri>, open: Boolean = false) = adding("Adding") {
        show(addAll(uris.map { ToAdd(it, takeAccess(it)) }), open)
    }

    /** Downloads the book behind [link] and adds it. With [keep], its copy stays on the phone. */
    fun addLink(link: String, keep: Boolean = false) = adding("Downloading") {
        when (val got = download(link, keep)) {
            is Download.Done -> {
                val result = withContext(Dispatchers.IO) { addFile(got.file, got.name) }
                val refused = if (result is AddResult.Refused) listOf("The link" to result.reason) else emptyList()
                message = summary(listOf(result), refused)
                show(listOf(result), open = false)
            }
            is Download.WebPage -> pageLink = link
            is Download.Failed -> message = got.reason
        }
        SessionLog.log("Books: added a link")
    }

    /** Downloads the cleared copy of [book] again. Null once it is there, or why it can't be. */
    suspend fun fetchAgain(book: Book): String? = busy("Downloading") { fetch(book) }

    /** Protects the copy of the linked [book] from being cleared, or no longer. */
    fun setKeep(book: Book, keep: Boolean) = adding("Saving") {
        val (file, moved) = withContext(Dispatchers.IO) {
            val from = File(Uri.parse(book.uri).path!!)
            val to = copyFile(book.fingerprint, keep)
            // Copied, as versions before 6.1.0 kept it in private storage, which a file can't be renamed out of.
            Pair(to, from == to || runCatching { from.copyTo(to, overwrite = true) }.onSuccess { from.delete() }.isSuccess)
        }
        dao.setFile(book.id, Uri.fromFile(file).toString(), book.link, keep)
        if (keep && !moved) message = dao.get(book.id)?.let { fetch(it) }
    }

    /** Opens the one book added, if any, when the reader asked to [open] it or already had it. */
    private fun show(results: List<AddResult>, open: Boolean) {
        toOpen = when (val only = results.singleOrNull()) {
            is AddResult.AlreadyHere -> only.id
            is AddResult.Added -> if (open) only.id else null
            else -> null
        }
        if (toOpen != null) message = null
    }

    /** Adds every book in the folder [tree] and the folders inside it. A folder of comic files is one comic, with those as its chapters. */
    fun addFolder(tree: Uri) = adding("Adding") {
        takeAccess(tree)
        progress = "Looking for books"
        val files = withContext(Dispatchers.IO) { booksIn(rootOf(tree)) }
        saw(tree.toString(), files)
        addAll(toAdd(files))
    }

    /** What to add for [files] in a folder: a comic for each folder of comic files, and a book for each other file. */
    private fun toAdd(files: List<FoundFile>): List<ToAdd> {
        val comics = comicFolders(files, FoundFile::name, FoundFile::parent)
        return comics.map { ToAdd(it.first().parent, lasting = true, chapters = it) } + (files - comics.flatten().toSet()).map { ToAdd(it.uri, lasting = true) }
    }

    /** Remembers the [files] in [folder], and the folders that they are chapters of. */
    private fun saw(folder: String, files: List<FoundFile>) = folders.saw(folder, (files.map { it.uri } + toAdd(files).map { it.uri }).map { it.toString() })

    /** Adds the books that came into the folders the reader added, since the last time. */
    fun findNew() {
        if (looking) return
        looking = true
        scope.launch {
            try {
                keepOldFolders()
                val found = withContext(Dispatchers.IO) { folders.all.associateWith { booksIn(rootOf(Uri.parse(it))) } }
                val new = found.flatMap { (folder, files) -> folders.seenIn(folder).let { seen -> toAdd(files).filter { it.uri.toString() !in seen } } }
                // Before they are added, so a file that can't be is tried only once.
                found.forEach { (folder, files) -> if (files.isNotEmpty()) saw(folder, files) }
                if (new.isEmpty()) return@launch
                val results = busy("Adding") { addAll(new, quietly = true) }
                val added = results.filterIsInstance<AddResult.Added>()
                if (added.isNotEmpty()) Toast.makeText(app, addedMessage(added.size, 0, emptyList(), added.count { it.isComic }), Toast.LENGTH_LONG).show()
            } finally {
                looking = false
            }
        }
    }

    /** Keeps the folders that versions before 10 added books from. What is in them now counts as seen, as it may hold books the reader removed. */
    private suspend fun keepOldFolders() {
        val books = dao.all().first()
        val old = resolver.persistedUriPermissions.map { it.uri }
            .filter { tree -> DocumentsContract.isTreeUri(tree) && tree.toString() !in folders.all && books.any { it.uri.startsWith("$tree/document/") } }
        for (tree in old) {
            val files = withContext(Dispatchers.IO) { booksIn(rootOf(tree)) }
            // None when the memory card is out.
            if (files.isNotEmpty()) saw(tree.toString(), files)
        }
    }

    /** Points the comic [book], whose chapters are in a folder, at the one in [tree], where the reader found it. */
    fun locateFolder(book: Book, tree: Uri) = adding("Checking the folder") {
        val folder = rootOf(tree)
        takeAccess(tree)
        if (withContext(Dispatchers.IO) { chaptersIn(app, folder) }.isEmpty()) {
            message = "There are no CBZ files in that folder. Choose the one that has the chapters of “${book.title}” in it."
        } else {
            dao.setFile(book.id, folder.toString(), link = null, keep = false)
            withContext(Dispatchers.IO) { addCover(NewFile(book.fingerprint, folder.toString(), lasting = true, folder = true)) }
            toOpen = book.id
        }
    }

    /** Points [book] at [uri], where the reader found its file. */
    fun locate(book: Book, uri: Uri) = adding("Checking the file") {
        val lasting = takeAccess(uri)
        val file = withContext(Dispatchers.IO) { runCatching { read(uri, lasting) }.getOrNull() }
        if (file?.fingerprint == book.fingerprint) {
            dao.setFile(book.id, file.uri, book.link.takeIf { !lasting }, keep = false)
            withContext(Dispatchers.IO) { addCover(file) }
            toOpen = book.id
        } else {
            message = "That file isn't the same as the one you added for “${book.title}”. You can add it as a new book."
        }
    }

    /** Takes [book] out of the library. Its file stays where it is. */
    fun remove(book: Book) {
        scope.launch {
            dao.delete(book.id)
            withContext(Dispatchers.IO) {
                coverOf(book).delete()
                convertedFile(book.fingerprint).delete()
                letGo(book.uri)
            }
        }
    }

    /** Saves the reader's [place], also in the history. Here, not on the screen, so the last page turn is saved when the book closes. */
    fun savePlace(id: Long, place: Locator, chapter: String?) {
        val percent = place.locations.totalProgression?.toFloat() ?: 0f
        val json = place.toJSON().toString()
        val now = System.currentTimeMillis()
        scope.launch {
            dao.savePlace(id, json, percent, now)
            if (settings.bookHistoryEnabled) shelf.recordVisit(BookVisit(id, LocalDate.now().toEpochDay(), json, chapter, percent, now))
        }
    }

    fun coverOf(book: Book): File = coverFile(book.fingerprint)

    /** Opens the file of [book]. A PDF may need a [password], which isn't kept. */
    suspend fun open(book: Book, password: String?): OpenResult =
        if (book.isComicFolder) openFolder(Uri.parse(book.uri)) else openBook(app, Uri.parse(book.uri), convertedFile(book.fingerprint), password)

    private suspend fun openFolder(uri: Uri): OpenResult {
        val chapters = withContext(Dispatchers.IO) { chaptersIn(app, uri) }
        return if (chapters.isEmpty()) OpenResult.Failed("There are no chapters in its folder") else OpenResult.Chapters(ComicFolder(app, chapters))
    }

    /** Whether the file or folder of [book] is still there and can be read. */
    fun isReadable(book: Book): Boolean {
        val uri = Uri.parse(book.uri)
        return if (book.isComicFolder) chaptersIn(app, uri).isNotEmpty() else runCatching { open(uri).close() }.isSuccess
    }

    /** Finds the comics among the books added before version 7.5.1, which don't say what they are. */
    private suspend fun findComics() {
        for (book in dao.all().first().filter { it.type == null }) {
            // One that can't be read now is looked at again next time.
            val comic = isComic(app, Uri.parse(book.uri)) ?: continue
            dao.setType(book.id, (if (comic) BookType.Comic else BookType.Book).name)
        }
    }

    /** Finds the series of the books added before version 10. */
    private suspend fun findSeries() {
        for (book in dao.all().first().filter { it.series == null && it.type != null }) {
            // One that can't be read now is looked at again next time.
            val found = (if (book.type == BookType.Book.name) seriesAt(app, Uri.parse(book.uri)) else emptyList()) ?: continue
            dao.setSeries(book.id, found.firstOrNull()?.name.orEmpty(), found.firstOrNull()?.number)
        }
    }

    private fun adding(doing: String, work: suspend () -> Unit) {
        scope.launch { busy(doing, work) }
    }

    /** Runs [work] after any books already being added, showing what it is [doing] as [progress]. */
    private suspend fun <T> busy(doing: String, work: suspend () -> T): T = adding.withLock {
        message = null
        mayOpenProtected = null
        progress = doing
        try {
            work().also { tidy() }
        } finally {
            progress = null
        }
    }

    /** Points books at their copies again after the app's folder moved. */
    private suspend fun followCopies() {
        for (book in dao.all().first().filter { isCopy(it.uri) }) {
            val file = withContext(Dispatchers.IO) {
                val old = File(Uri.parse(book.uri).path!!)
                if (old.exists()) null else listOf(folder.keptBooks, folder.cachedBooks).map { File(it, old.name) }.firstOrNull { it.exists() }
            }
            if (file != null) dao.setFile(book.id, Uri.fromFile(file).toString(), book.link, book.keep)
        }
    }

    /** Deletes the copies no book uses any more, and those of linked books over the limit. */
    private suspend fun tidy() {
        val books = dao.all().first()
        withContext(Dispatchers.IO) {
            val used = books.map { it.uri }.toSet()
            // Versions before 6.1.0 kept the copies in private storage.
            listOf(folder.cachedBooks, folder.keptBooks, File(app.cacheDir, "books"), File(app.noBackupFilesDir, "books"))
                .flatMap { it.listFiles().orEmpty().toList() }
                .filter { Uri.fromFile(it).toString() !in used }
                .forEach { it.delete() }
            val converted = books.map { convertedFile(it.fingerprint) }.toSet()
            // One made less than an hour ago may be of a book just being added or opened.
            val old = System.currentTimeMillis() - 60 * 60 * 1000
            convertedFile("").parentFile?.listFiles().orEmpty().filter { it !in converted && it.lastModified() < old }.forEach { it.delete() }
            // A copy just made counts as used, even when its book was last read long ago.
            val copies = books.flatMap { book ->
                val downloaded = if (book.link != null && !book.keep && isCopy(book.uri)) File(Uri.parse(book.uri).path!!) else null
                listOfNotNull(downloaded, convertedFile(book.fingerprint)).filter { it.exists() }.map { Cached(it, it.length(), maxOf(it.lastModified(), book.lastReadAt ?: 0L)) }
            }
            toClear(copies).forEach { it.file.delete() }
        }
    }

    private suspend fun fetch(book: Book): String? = when (val got = download(book.link!!, book.keep)) {
        is Download.Done -> if (got.file.fingerprint == book.fingerprint) {
            dao.setFile(book.id, got.file.uri, book.link, book.keep)
            withContext(Dispatchers.IO) { addCover(got.file) }
            null
        } else {
            "The file behind the link has changed. Add the link again to read the new one."
        }
        is Download.WebPage -> "The link opens a web page now, not the book. You may have to sign in there first."
        is Download.Failed -> got.reason
    }

    private sealed interface Download {
        class Done(val file: NewFile, val name: String) : Download

        data object WebPage : Download

        class Failed(val reason: String) : Download
    }

    /** Downloads the file behind [link] to the cache, or to where it stays with [keep]. */
    private suspend fun download(link: String, keep: Boolean): Download {
        val agent = chromeUserAgent(WebSettings.getDefaultUserAgent(app))
        return withContext(Dispatchers.IO) {
            try {
                // With the web pages' cookies, so a site the reader signed in to there gives the file.
                val connection = connect(downloadAddress(link), agent) { CookieManager.getInstance().getCookie(it) }
                try {
                    val status = connection.responseCode
                    val body = BufferedInputStream(if (status < 400) connection.inputStream else "".byteInputStream())
                    body.mark(START)
                    val start = ByteArray(START)
                    var size = 0
                    while (size < START) size += body.read(start, size, START - size).takeIf { it > 0 } ?: break
                    body.reset()
                    when (answer(status, connection.contentType, start.copyOf(size))) {
                        Answer.File -> {
                            val total = connection.contentLengthLong
                            if (total > MAX_FILE_BYTES) return@withContext Download.Failed("The file is too large.")
                            keepCopy(Counted(body) { progress = downloaded(it, total) }, link, keep)
                                ?.let { Download.Done(it, nameOf(connection)) } ?: Download.Failed("The file is too large.")
                        }
                        Answer.WebPage -> Download.WebPage
                        Answer.Error -> Download.Failed(if (status == 404) "There is no file at this link." else "The site answered with error $status.")
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                // A mistyped address fails in other ways than a lost connection.
                SessionLog.log("Books: ${e.javaClass.simpleName} while downloading", e)
                Download.Failed("The book couldn't be downloaded. Check the link and your internet connection.")
            }
        }
    }

    /** The name the site gives the file, for a book that doesn't say its title. */
    private fun nameOf(download: HttpURLConnection): String =
        URLUtil.guessFileName(download.url.toString(), download.getHeaderField("Content-Disposition"), download.contentType)
            // Android's name for a file without one.
            .takeUnless { it.startsWith("downloadfile") } ?: "Book"

    /** Tells [onMegabyte] how many bytes have been read, once for each megabyte. */
    private class Counted(from: InputStream, private val onMegabyte: (Long) -> Unit) : FilterInputStream(from) {
        private var count = 0L

        override fun read(to: ByteArray, offset: Int, length: Int): Int = super.read(to, offset, length).also {
            val before = count
            if (it > 0) count += it
            if (count / MB != before / MB) onMegabyte(count)
        }
    }

    private fun downloaded(done: Long, total: Long) = "Downloaded ${done / MB}" + (if (total > 0) " of ${total / MB}" else "") + " MB"

    /** A file to add, and whether it can be read again later. With [chapters], it is a folder with those of a comic. */
    private class ToAdd(val uri: Uri, val lasting: Boolean, val chapters: List<FoundFile>? = null)

    /** Adds [files], and sums up in [message] unless [quietly]. */
    private suspend fun addAll(files: List<ToAdd>, quietly: Boolean = false): List<AddResult> {
        val refused = mutableListOf<Pair<String, String>>()
        val results = files.mapIndexed { i, file ->
            if (files.size > 1) progress = "Adding ${i + 1} of ${files.size}"
            withContext(Dispatchers.IO) {
                val name = nameOf(file.uri)
                val result = if (file.chapters == null) add(file.uri, file.lasting, name) else addComic(file.uri, name, file.chapters)
                result.also { if (it is AddResult.Refused) refused += name to it.reason }
            }
        }
        val added = results.count { it is AddResult.Added }
        SessionLog.log("Books: $added added, ${results.size - added - refused.size} already here, ${refused.size} refused")
        if (!quietly) message = summary(results, refused)
        return results
    }

    private fun summary(results: List<AddResult>, refused: List<Pair<String, String>>): String = addedMessage(
        added = results.count { it is AddResult.Added },
        alreadyHere = results.count { it is AddResult.AlreadyHere },
        refused = refused,
        comics = results.count { it is AddResult.Added && it.isComic },
    )

    /** Adds the folder at [uri] as one comic with [chapters]. */
    private suspend fun addComic(uri: Uri, name: String, chapters: List<FoundFile>): AddResult {
        // Not made from the files, as the folder can gain chapters.
        val fingerprint = fingerprint(documentOf(uri).orEmpty().byteInputStream())!!
        val result = addFile(NewFile(fingerprint, uri.toString(), lasting = true, folder = true), name)
        val id = when (result) {
            is AddResult.Added -> result.id
            is AddResult.AlreadyHere -> result.id
            is AddResult.Refused -> return result
        }
        takeIn(id, chapters)
        return result
    }

    /** Makes the [chapters] that were added as comics of their own part of the comic [id], with where they were read, bookmarks and categories. */
    private suspend fun takeIn(id: Long, chapters: List<FoundFile>) {
        val names = ComicFolder(app, chapters).chapters
        val documents = chapters.map { documentOf(it.uri) }
        val loose = dao.all().first().filter { it.id != id }
            .mapNotNull { book -> documentOf(Uri.parse(book.uri))?.let(documents::indexOf)?.takeIf { it >= 0 }?.let { book to names[it] } }
            .sortedBy { it.first.lastReadAt ?: 0L }
        val visits = shelf.history().first().groupBy { it.bookId }
        val categories = shelf.categoryLinks().first().groupBy { it.bookId }
        for ((book, chapter) in loose) {
            fun moved(place: String) = placeFrom(place)?.let { inChapter(it, chapter) }
            val place = book.place?.let(::moved)
            val readAt = book.lastReadAt
            if (place != null && readAt != null && readAt > (dao.get(id)?.lastReadAt ?: 0L)) {
                dao.savePlace(id, place.toJSON().toString(), place.locations.totalProgression!!.toFloat(), readAt)
            }
            shelf.marks(book.id).first().forEach { mark ->
                moved(mark.place)?.let { shelf.addMark(mark.copy(id = 0, bookId = id, place = it.toJSON().toString(), chapter = pageName(pageAt(it), chapter.name))) }
            }
            visits[book.id].orEmpty().forEach { visit ->
                moved(visit.place)?.let {
                    shelf.recordVisit(visit.copy(bookId = id, place = it.toJSON().toString(), chapter = pageName(pageAt(it), chapter.name), percent = it.locations.totalProgression!!.toFloat()))
                }
            }
            categories[book.id].orEmpty().forEach { shelf.link(it.copy(bookId = id)) }
            remove(book)
        }
    }

    private suspend fun add(uri: Uri, lasting: Boolean, name: String): AddResult {
        // Adding a folder again would otherwise read every book in it.
        if (lasting) dao.at(uri.toString())?.takeIf { coverOf(it).exists() }?.let { return AddResult.AlreadyHere(it.id) }
        val file = try {
            read(uri, lasting)
        } catch (e: Exception) {
            // Another app reads the file for us, and may fail in any way.
            SessionLog.log("Books: ${e.javaClass.simpleName} while reading a file", e)
            return AddResult.Refused("the file can't be read")
        } ?: return AddResult.Refused("the file is too large")
        return addFile(file, name)
    }

    private suspend fun addFile(file: NewFile, name: String): AddResult {
        val result = addBook(dao, file, ::isReadable, System.currentTimeMillis()) { inspect(file, name) }
        val kept = when (result) {
            is AddResult.Added -> true
            is AddResult.AlreadyHere -> dao.get(result.id)?.uri == file.uri
            is AddResult.Refused -> false
        }
        if (result is AddResult.AlreadyHere) addCover(file)
        if (!kept) letGo(file.uri)
        return result
    }

    /** Reads the file at [uri] once for its fingerprint, and copies it to the cache unless [lasting]. Null when it is too large. */
    private fun read(uri: Uri, lasting: Boolean): NewFile? {
        if (lasting) return open(uri).use { fingerprint(it) }?.let { NewFile(it, uri.toString(), lasting = true) }
        return open(uri).use { keepCopy(it) }
    }

    /** Copies the file [from] another app or a [link]. Null when it is too large. */
    private fun keepCopy(from: InputStream, link: String? = null, keep: Boolean = false): NewFile? {
        val copy = copyFile("new", keep).apply { parentFile?.mkdirs() }
        try {
            val fingerprint = copy.outputStream().use { fingerprint(from, it) } ?: return null
            val kept = copyFile(fingerprint, keep)
            if (!copy.renameTo(kept)) throw IOException("The copy can't be kept")
            return NewFile(fingerprint, Uri.fromFile(kept).toString(), lasting = false, link = link, keep = keep)
        } finally {
            copy.delete()
        }
    }

    /** Where the app keeps its copy of a book. [tidy] clears the cache, but not the folder for books to [keep]. */
    private fun copyFile(fingerprint: String, keep: Boolean) = File(if (keep) folder.keptBooks else folder.cachedBooks, "$fingerprint.epub")

    private fun open(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw IOException("No file")

    /** Where the EPUB made of a book of another kind is kept, for as long as there is room. */
    private fun convertedFile(fingerprint: String) = File(convertedBooks, "$fingerprint.epub")

    val convertedBooks: File get() = File(app.cacheDir, "converted")

    /** Asks the reader once for all the books being added, and waits for the answer. */
    private suspend fun askAboutProtection(): Boolean = mayOpenProtected ?: run {
        val question = CompletableDeferred<Boolean>()
        protectionQuestion = question
        try {
            question.await().also { mayOpenProtected = it }
        } finally {
            protectionQuestion = null
        }
    }

    /** Keeps the first page of [book] as the cover of [file]. */
    private suspend fun coverFrom(book: PageBook, file: NewFile) {
        try {
            book.draw(0, COVER_WIDTH, COVER_WIDTH * 3 / 2)?.let { saveCover(it, file) }
        } finally {
            book.close()
        }
    }

    /** Opens [file] to check it, and keeps its cover. Without [ask], the reader has already accepted it. */
    private suspend fun inspect(file: NewFile, name: String, ask: Boolean = true): Inspected = try {
        val uri = Uri.parse(file.uri)
        when (val opened = if (file.folder) openFolder(uri) else openBook(app, uri, convertedFile(file.fingerprint), mayOpenProtected = { !ask || askAboutProtection() })) {
            is OpenResult.Failed -> Inspected.Refused(opened.reason.replaceFirstChar { it.lowercase() })
            // Its first page isn't shown to someone without the password.
            is OpenResult.NeedsPassword -> Inspected.Readable(titleFrom(name), author = null)
            is OpenResult.Pages -> {
                coverFrom(opened.book, file)
                Inspected.Readable(titleFrom(name), author = null, type = if (opened.book is ComicBook) BookType.Comic else BookType.Book)
            }
            is OpenResult.Chapters -> {
                coverFrom(opened.comic.open(0), file)
                Inspected.Readable(name, author = null, type = BookType.ComicFolder)
            }
            is OpenResult.Opened -> {
                val book = opened.book
                try {
                    coverIn(book)?.let { saveCover(it, file) }
                    Inspected.Readable(
                        title = book.metadata.title?.trim().orEmpty().ifEmpty { titleFrom(name) },
                        author = book.metadata.authors.joinToString(", ") { it.name }.ifBlank { null },
                        series = seriesOf(book),
                    )
                } finally {
                    book.close()
                }
            }
        }
    } catch (e: RuntimeException) {
        // A badly made book can trip the engine.
        SessionLog.log("Book: ${e.javaClass.simpleName} while checking a file", e)
        Inspected.Refused("this book is damaged")
    }

    /** Keeps the cover of a book that came from a backup, now that its [file] is here. */
    private suspend fun addCover(file: NewFile) {
        if (!coverFile(file.fingerprint).exists()) inspect(file, "", ask = false)
    }

    private fun saveCover(cover: Bitmap, file: NewFile) {
        val to = coverFile(file.fingerprint).apply { parentFile?.mkdirs() }
        to.outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }

    private fun coverFile(fingerprint: String) = File(app.filesDir, "covers/$fingerprint.jpg")

    /** The book's cover, no larger than the library shows it, or null when it has none that can be drawn. */
    private suspend fun coverIn(book: Publication): Bitmap? {
        val cover = book.linkWithRel("cover")?.let(book::get) ?: return null
        val picture = picture(cover, COVER_WIDTH) ?: return null
        if (picture.width <= COVER_WIDTH) return picture
        return picture.scale(COVER_WIDTH, (picture.height * COVER_WIDTH / picture.width).coerceAtLeast(1))
    }

    /** Keeps access to [uri] after the phone restarts. False when the app that has it doesn't offer that. */
    private fun takeAccess(uri: Uri): Boolean = try {
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (e: SecurityException) {
        false
    }

    /** Deletes the app's own copy, or gives back the access to the reader's file, as Android limits how many an app holds. */
    private fun letGo(uri: String) {
        if (isCopy(uri)) {
            File(Uri.parse(uri).path!!).delete()
            return
        }
        if (usedElsewhere(uri)) return
        try {
            resolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // A book from a folder has no access of its own; the folder keeps it.
        }
    }

    private fun nameOf(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: "Book"

    /** The books in the folder at [root] and the folders inside it. */
    private fun booksIn(root: Uri): List<FoundFile> {
        val found = mutableListOf<FoundFile>()
        val folders = ArrayDeque(listOf(root))
        while (folders.isNotEmpty()) {
            val (files, inside) = filesIn(app, folders.removeFirst())
            found += files
            folders += inside
        }
        return found
    }
}

/** The folder the reader chose, as one of the documents in [tree]. */
private fun rootOf(tree: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

/** What names the document at [uri] however the reader chose it: by itself, or inside one folder or another. */
private fun documentOf(uri: Uri): String? = runCatching { "${uri.authority}/${DocumentsContract.getDocumentId(uri)}" }.getOrNull()

const val EPUB_TYPE = "application/epub+zip"
private const val COVER_WIDTH = 480
private const val MB = 1024L * 1024

/** How much of a download is looked at to tell what it is. */
private const val START = 1024
