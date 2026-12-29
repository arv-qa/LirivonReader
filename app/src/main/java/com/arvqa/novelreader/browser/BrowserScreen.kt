package com.arvqa.novelreader.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.books.isBookDownload
import com.arvqa.novelreader.data.AppDatabase
import com.arvqa.novelreader.data.Bookmark
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.Highlight
import com.arvqa.novelreader.data.HistoryEntry
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.isWebUrl
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ChapterExtractor
import com.arvqa.novelreader.extract.ExtractionResult
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.feedback.feedbackUrl
import com.arvqa.novelreader.incognito.IncognitoWebView
import com.arvqa.novelreader.incognito.LocalMode
import com.arvqa.novelreader.novels.AddNovelDialog
import com.arvqa.novelreader.novels.Added
import com.arvqa.novelreader.novels.Adding
import com.arvqa.novelreader.novels.NovelScreen
import com.arvqa.novelreader.novels.PageKind
import com.arvqa.novelreader.novels.Shelf
import com.arvqa.novelreader.novels.ShelfActions
import com.arvqa.novelreader.novels.ShelfItem
import com.arvqa.novelreader.novels.ShelfScreen
import com.arvqa.novelreader.novels.ShelfSection
import com.arvqa.novelreader.novels.pageKind
import com.arvqa.novelreader.offline.DownloadScreen
import com.arvqa.novelreader.offline.Downloads
import com.arvqa.novelreader.offline.OfflineChapters
import com.arvqa.novelreader.offline.Page
import com.arvqa.novelreader.reader.ReaderScreen
import com.arvqa.novelreader.reader.SCROLLED_SCRIPT
import com.arvqa.novelreader.reader.TEXT_AT_TOP_SCRIPT
import com.arvqa.novelreader.reader.blockAt
import com.arvqa.novelreader.reader.pickScript
import com.arvqa.novelreader.reader.reachedTextScript
import com.arvqa.novelreader.reader.scrollToTextScript
import com.arvqa.novelreader.reader.textOf
import com.arvqa.novelreader.settings.Settings
import com.arvqa.novelreader.stats.ChapterText
import com.arvqa.novelreader.stats.ReadingNow
import com.arvqa.novelreader.stats.readItem
import com.arvqa.novelreader.stats.readPart
import com.arvqa.novelreader.stats.ReadingStats
import com.arvqa.novelreader.stats.rememberPace
import com.arvqa.novelreader.stats.timeFor
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONTokener

/**
 * The Web Novels section: the shelf, and the web pages of its novels in tabs underneath it,
 * with Reader Mode drawn over both. The first page asks for [filterEngine] with [onNeedFilters],
 * and the page area waits until it has loaded.
 * A site opens in the mode last chosen for it with the mode buttons. Each tab has its own
 * WebView; the page area shows the selected tab's. [downloads] is the offline library of whole
 * novels, and [shelf] the same novels with the reader's place in each. [onBooks] opens the Books
 * section, which covers this one while [shown] is false. A link in a book opens here through
 * [link], as a page with a Close button, and [onLinkOpened] is called once it has. [shared] is
 * a novel's page that another app shared, for the Add a novel dialog, and [onSharedOpened] is
 * called once that shows. [resume] is a novel to go on reading, picked on the welcome screen,
 * and [onResumed] is called once it opens. A book the reader downloads here goes to Books with [onAddBook].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    filterEngine: FilterEngine?,
    onNeedFilters: () -> Unit,
    database: AppDatabase,
    settings: Settings,
    downloads: Downloads,
    shelf: Shelf,
    stats: ReadingStats,
    shown: Boolean,
    onBooks: () -> Unit,
    link: String?,
    onLinkOpened: () -> Unit,
    shared: String?,
    onSharedOpened: () -> Unit,
    resume: ShelfItem?,
    onResumed: () -> Unit,
    onAddBook: (url: String) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = database.chapterProgress()
    val dao = database.offline()
    val tabs = remember { Tabs(Tab()) }
    // Read in composition only; callbacks read tabs.selected, which may have changed since.
    val selectedTab = tabs.selected
    val pageUrl = selectedTab.url
    // The shelf shows over the selected tab's page.
    var onShelf by remember { mutableStateOf(true) }
    var section by remember { mutableStateOf(ShelfSection.Novels) }
    // The page of the novel with this id is open, over the shelf or the web page.
    var novelPage by remember { mutableStateOf<Long?>(null) }
    var showTabs by remember { mutableStateOf(false) }
    // The Add a novel dialog. [adding] stays set while a list is read, even with the dialog hidden.
    var adding by remember { mutableStateOf<Adding?>(null) }
    var addingShown by remember { mutableStateOf(false) }
    // The book a page wants to download, while the app asks whether to add it to Books.
    var book by remember { mutableStateOf<String?>(null) }
    // The Download chapters screen is open for the novel at this address.
    var download by remember { mutableStateOf<String?>(null) }
    // It was opened from Downloads, where chapters open only from the phone.
    var downloadedOnly by remember { mutableStateOf(false) }
    // The chapter Reader Mode showed when that screen was opened from it, to go back to.
    var chapterBehind by remember { mutableStateOf<Chapter?>(null) }
    var finding by remember { mutableStateOf(false) }
    // Showing Reader Mode where the chapter text is: the next tap on the page picks it.
    var picking by remember { mutableStateOf(false) }
    var linkMenu by remember { mutableStateOf<LinkMenu?>(null) }
    // Reader Mode is open while chapter is set; mode stays the web mode underneath it.
    var chapter by remember { mutableStateOf<Chapter?>(null) }
    var startParagraph by remember { mutableIntStateOf(0) }
    var loadingChapter by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val incognito = LocalMode.current.incognito
    val offline = remember { OfflineChapters { (context.applicationContext as NovelReaderApp).folder.savedChapters } }
    LaunchedEffect(offline) { withContext(Dispatchers.IO) { offline.load() } }
    val savedChapters by offline.saved.collectAsState()
    val novels by remember { dao.novels() }.collectAsState(emptyList())
    val novel = novels.find { it.novel.id == selectedTab.novelId }
    // The novel of the page itself, which may be another one than the novel being read.
    val pageNovel = selectedTab.other.let { other -> if (other == null) novel else novels.find { it.novel.id == other.shelfId } }
    val pageKey = normalizeUrl(pageUrl)
    val isShown by rememberUpdatedState(shown)
    val bookmarked by remember(pageKey) { database.bookmarks().isSaved(pageKey) }.collectAsState(false)

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    fun refreshAll() {
        if (shelf.refreshingAll != null) return shelf.stopRefreshing()
        if (context.getSystemService(ConnectivityManager::class.java).activeNetwork == null) return toast("There is no internet connection")
        // It goes on when this screen is gone, so only the app itself is kept for the message.
        val app = context.applicationContext
        shelf.refreshAll { result -> app.mainExecutor.execute { Toast.makeText(app, result, Toast.LENGTH_LONG).show() } }
    }

    /** Leaves the shelf and what is open over it for the selected tab's page. */
    fun showPage() {
        onShelf = false
        novelPage = null
        download = null
        downloadedOnly = false
        chapterBehind = null
    }

    /**
     * Opens [url] in the selected tab from the app's own UI, which counts as a user navigation:
     * in [mode], or its site's web mode, and as part of the novel [novelId].
     */
    fun load(url: String, novelId: Long? = tabs.selected.novelId, mode: BrowseMode? = null) {
        // Only web addresses open here.
        if (!isWebUrl(url)) {
            loadingChapter = false
            return
        }
        val tab = tabs.selected
        showPage()
        finding = false
        tab.novelId = novelId
        tab.resume = true
        tab.mode = mode ?: settings.modeFor(url)
        tab.client?.filtering = tab.mode == BrowseMode.Clean
        tab.webView?.let { applyCosmeticScript(it, tab) }
        tab.client?.userNavigated()
        // A tab not shown yet loads its address when its page is made.
        if (tab.webView == null) tab.url = url
        tab.webView?.loadUrl(url)
    }

    /** Shows the selected tab's page, or the shelf for a new tab. */
    fun showSelectedTab() {
        if (tabs.selected.url.isEmpty()) onShelf = true else showPage()
        finding = false
        picking = false
        chapter = null
        loadingChapter = false
    }

    fun selectTab(tab: Tab) {
        tabs.select(tab)
        showSelectedTab()
    }

    /** Opens [url], or the shelf when it is empty, in a new tab, and in Reader Mode when [read]. */
    fun newTab(url: String = "", inBackground: Boolean = false, read: Boolean = false, novelId: Long? = null, plain: Boolean = false) {
        val tab = Tab(url, plain).apply {
            if (url.isNotEmpty()) mode = settings.modeFor(url)
            readAfterLoad = read
            this.novelId = novelId
        }
        tabs.open(tab, select = !inBackground)
        if (!inBackground) showSelectedTab()
    }

    fun closeTab(tab: Tab) {
        val wasSelected = tab === tabs.selected
        // There is always a tab, so closing the last one leaves a new one.
        if (tabs.all.size == 1) tabs.open(Tab(), select = true)
        tabs.close(tab)
        tab.webView?.let(::destroyWebView)
        if (wasSelected) showSelectedTab()
    }

    /** Closes a page that was opened for Books and goes back there. */
    fun closePlain() {
        closeTab(tabs.selected)
        onShelf = true
        onBooks()
    }

    /** Destroys [tab]'s page to free its memory, keeping its Back and Forward list to reload it. */
    fun unload(tab: Tab) {
        val view = tab.webView ?: return
        tab.savedState = Bundle().also { view.saveState(it) }
        tab.webView = null
        tab.resume = true
        tab.client = null
        destroyWebView(view)
    }

    /**
     * Opens the chapter at [url] in Reader Mode: its downloaded copy when there is one, over
     * whatever is open, otherwise its web page. With [onlyDownloaded], a chapter that isn't
     * downloaded is not opened at all.
     */
    fun read(url: String, onlyDownloaded: Boolean = false, novelId: Long? = tabs.selected.novelId) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { downloads.open(url) }
            if (saved == null && onlyDownloaded) {
                loadingChapter = false
                Toast.makeText(context, "That chapter isn't downloaded", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (saved == null) {
                tabs.selected.readAfterLoad = true
                load(url, novelId)
                return@launch
            }
            SessionLog.log("Reader: downloaded copy")
            startParagraph = progress.get(normalizeUrl(saved.url))?.paragraphIndex ?: 0
            loadingChapter = false
            chapter = saved
        }
    }

    /** Opens the chapter at [url] of novel [id] in [mode], in the tab that already reads this novel if there is one. */
    fun openChapter(id: Long?, url: String, mode: BrowseMode?) {
        val tab = tabs.all.find { id != null && it.novelId == id } ?: tabs.selected
        val sameNovel = id != null && tab.novelId == id
        if (tab !== tabs.selected) tabs.select(tab)
        when {
            mode == BrowseMode.Reader -> read(url, novelId = id)
            // The chapter is still open there.
            sameNovel && tab.webView != null && tab.pageError == null && tab.mode == (mode ?: tab.mode) && normalizeUrl(tab.url) == normalizeUrl(url) -> showPage()
            else -> load(url, id, mode)
        }
    }

    /** Goes on with a novel where the reader stopped, in the mode they read it in. */
    fun continueNovel(item: ShelfItem) {
        val mode = item.counts?.novel?.placeMode?.let { name -> BrowseMode.entries.find { it.name == name } } ?: BrowseMode.Reader
        openChapter(item.counts?.novel?.id, item.chapterUrl ?: return, mode)
    }

    /** Opens a chapter from a novel's list: a saved one from the phone, any other in the mode the novel is read in. */
    fun openListed(row: OfflineChapter) {
        val counts = novels.find { it.novel.id == row.novelId }
        val mode = counts?.novel?.placeMode?.let { name -> BrowseMode.entries.find { it.name == name } }
        openChapter(row.novelId, row.url, if (row.state == ChapterState.Verified) BrowseMode.Reader else mode)
    }

    /** Finds which chapter of a shelved novel [tab] shows at [url], and makes a chapter just opened the reader's place. */
    suspend fun locate(tab: Tab, url: String) {
        if (tab.plain) return
        val key = normalizeUrl(url)
        val listed = withContext(Dispatchers.IO) { shelf.find(url) }
        if (tab.url != url) return
        tab.listed = listed
        if (listed == null) return
        tab.other = null
        tab.novelId = listed.novel.id
        if (listed.novel.placeUrl == key) {
            tab.percent = listed.novel.placePercent
        } else {
            tab.percent = 0f
            // A page that failed to load, or is only on its way to Reader Mode's own place, isn't read yet.
            if (tab.pageError == null) withContext(Dispatchers.IO) { shelf.savePlace(url, listed.title, tab.mode, null, 0f) }
        }
    }

    /** Saves how far down [tab]'s page the reader is, when it is a chapter of a shelved novel. */
    suspend fun savePlace(tab: Tab) {
        val view = tab.webView ?: return
        val url = tab.url
        if (tab.listed == null || tab.resume || tab === tabs.selected && chapter != null) return
        val percent = (view.run(SCROLLED_SCRIPT) as? Number)?.toFloat() ?: return
        val text = view.run(TEXT_AT_TOP_SCRIPT) as? String
        if (tab.url != url) return
        tab.percent = percent
        withContext(Dispatchers.IO) { shelf.savePlace(url, tab.title, tab.mode, text?.ifEmpty { null }, percent) }
    }

    /** Tells the reading stats how far down its chapter [tab]'s page is, once its text is known. */
    suspend fun follow(tab: Tab) {
        val view = tab.webView ?: return
        val text = tab.text ?: return
        val item = tab.listed?.novel?.readItem() ?: return
        val url = tab.url
        val ended = text.end?.let { view.run(reachedTextScript(it)) } == true
        val top = view.run(TEXT_AT_TOP_SCRIPT) as? String ?: return
        // Only the selected tab's page is read, and not while something covers it.
        if (tab.url != url || tab !== tabs.selected || chapter != null || onShelf || !isShown) return
        // Comments under the chapter, or a title above it, hold no paragraph of it.
        val first = if (top.isEmpty()) 0 else text.blockAt(top)
        if (first != null) tab.left = text.left(first) else if (ended) tab.left = null
        if (first != null || ended) stats.read(text.read(first ?: text.last, if (ended) text.last else first!! - 1, SystemClock.elapsedRealtime()))
        if (ended) stats.finish(item, normalizeUrl(url))
    }

    /** Scrolls [tab]'s page, once loaded, to where the reader stopped in it, unless they have scrolled it already. */
    suspend fun resumePlace(tab: Tab) {
        val view = tab.webView ?: return
        val url = tab.url
        val place = withContext(Dispatchers.IO) { shelf.find(url) }?.novel?.takeIf { it.placeUrl == normalizeUrl(url) }?.placeText
        var tries = 0
        // Some pages draw their text with script after loading.
        while (place != null && tab.url == url && view.scrollY == 0 && tries++ < LOAD_RETRIES) {
            if (view.run(scrollToTextScript(place)) == true) break
            delay(RETRY_DELAY_MS)
        }
        if (tab.url == url) tab.resume = false
    }

    /** Finds where [tab]'s page leads, when its novel's list may not say. [read] is the page if it was read just now. */
    suspend fun lookPastList(tab: Tab, read: PageKind.Chapter? = null) {
        val view = tab.webView ?: return
        val url = tab.url
        if (tab.linksFound || !withContext(Dispatchers.IO) { shelf.leadsOn(url) }) return
        val html = if (read == null) view.run(HTML_SCRIPT) as? String else null
        val page = read ?: html?.let { withContext(Dispatchers.Default) { pageKind(it, url) } } as? PageKind.Chapter
        val (before, after) = withContext(Dispatchers.IO) { shelf.beside(url, page) }
        if (tab.url != url) return
        tab.beforeList = before
        tab.afterList = after
        tab.linksFound = page?.prev != null && page.next != null
    }

    /**
     * Looks at a page that no shelved novel lists. A chapter of the novel being read joins its
     * list, and another novel's chapter is offered for the shelf.
     */
    suspend fun inspect(tab: Tab) {
        val view = tab.webView ?: return
        val url = tab.url
        if (tab.plain || tab.pageError != null || !isWebUrl(url)) return
        // A place kept on a page that isn't listed has no number.
        if ((tab.listed?.number ?: 0) > 0) return lookPastList(tab)
        val html = view.run(HTML_SCRIPT) as? String ?: return
        val kind = withContext(Dispatchers.Default) { pageKind(html, url) }
        val reading = tab.novelId
        val owner = withContext(Dispatchers.IO) {
            if (kind is PageKind.Chapter) shelf.novelOf(url, kind, reading) else dao.novelAt(normalizeUrl(url))?.takeIf { it.onShelf }
        }
        if (tab.url != url) return
        if (kind !is PageKind.Chapter) {
            tab.other = null
            if (reading == null) tab.novelId = owner?.id
        } else if (owner != null && (reading == null || owner.id == reading)) {
            tab.other = null
            tab.novelId = owner.id
            if (withContext(Dispatchers.IO) { shelf.grow(url, kind, owner.id) }) {
                locate(tab, url)
                if (tab.url == url) lookPastList(tab, kind)
            }
        } else {
            tab.other = OtherNovel(owner?.title ?: kind.title, owner?.id)
        }
    }

    /** Adds the novel of the chapter at [address], telling the dialog how it went, or a message when the dialog isn't open. [page] is the page there when it is open already. */
    fun addNovel(address: String, page: Page? = null, from: Tab? = null) {
        if (adding?.busy == true) return
        adding = Adding(address, busy = true)
        scope.launch {
            val added = withContext(Dispatchers.IO) {
                try {
                    shelf.add(address, page)
                } catch (e: Exception) {
                    SessionLog.log("Add a novel failed: ${e.javaClass.simpleName}", e)
                    Added.Failed("The novel couldn't be added.")
                }
            }
            when (added) {
                is Added.Novel -> {
                    adding = null
                    if (!added.already) shelf.fetchDetails(added.id)
                    if (from != null) {
                        from.novelId = added.id
                        from.other = null
                        locate(from, from.url)
                    } else if (addingShown) {
                        novelPage = added.id
                    }
                    // Tabs that were offering this novel stop doing so.
                    tabs.all.filter { it.other != null }.forEach { locate(it, it.url) }
                    addingShown = false
                    toast(if (added.already) "This novel is on your shelf already" else "Added. Its list grows as you read or download.")
                }
                Added.NotAChapter -> {
                    adding = null
                    addingShown = false
                    if (from == null) load(address, novelId = null)
                    toast("A novel is added from one of its chapters. Open a chapter here, then tap Add novel.")
                }
                is Added.Failed -> {
                    adding = Adding(address, note = added.reason)
                    addingShown = true
                }
            }
        }
    }

    /** Adds the novel of the page in the selected tab, reading the page as it is on the screen. */
    fun addThisPage() {
        val tab = tabs.selected
        val view = tab.webView ?: return
        val url = view.url ?: return
        scope.launch {
            val html = view.run(HTML_SCRIPT) as? String ?: return@launch
            addNovel(url, page = Page(url, html), from = tab)
        }
    }

    /** Makes the page in the selected tab the reader's place in the novel, for a chapter the list doesn't have. */
    fun setAsCurrent() {
        val tab = tabs.selected
        val id = tab.novelId ?: return
        val url = tab.url
        scope.launch {
            withContext(Dispatchers.IO) { dao.setPlace(id, normalizeUrl(url), tab.title, tab.mode.name, null, 0f, System.currentTimeMillis()) }
            locate(tab, url)
            savePlace(tab)
            toast("This is your current chapter now")
        }
    }

    /** Opens the chapter before or after the selected tab's: where its page leads when that was looked at, or else the one in the novel's list. */
    fun step(forward: Boolean) {
        val url = tabs.selected.url
        val found = if (forward) tabs.selected.afterList else tabs.selected.beforeList
        scope.launch {
            val next = found ?: withContext(Dispatchers.IO) {
                dao.chapter(normalizeUrl(url))?.let { if (forward) dao.next(it.novelId, it.listOrder) else dao.previous(it.novelId, it.listOrder) }
            }
            if (next != null && tabs.selected.url == url) load(next, mode = tabs.selected.mode)
        }
    }

    /**
     * Extracts the chapter from the page as rendered, without fetching it again.
     * Right after a page load, [retries] gives pages that render the chapter text with
     * script after loading, such as wtr-lab, a few more tries half a second apart.
     */
    fun openReader(retries: Int = 0) {
        val tab = tabs.selected
        val view = tab.webView ?: return
        val start = System.currentTimeMillis()
        loadingChapter = true
        view.evaluateJavascript(TEXT_AT_TOP_SCRIPT) { topJson ->
            val textAtTop = JSONTokener(topJson).nextValue() as? String ?: ""
            view.evaluateJavascript("document.documentElement.outerHTML") { json ->
                val url = view.url.orEmpty()
                val html = JSONTokener(json).nextValue() as? String
                scope.launch {
                    val result = html?.let { withContext(Dispatchers.Default) { ChapterExtractor.extract(it, url, settings.readerSelectorFor(url)) } }
                        ?: ExtractionResult.Failed("This page has no content yet")
                    if (result !is ExtractionResult.Success && retries > 0) {
                        delay(RETRY_DELAY_MS)
                        openReader(retries - 1)
                        return@launch
                    }
                    val extracted = when (result) {
                        is ExtractionResult.Success -> result.chapter
                        is ExtractionResult.LowConfidence -> {
                            Toast.makeText(context, "${result.reason}. If text is missing, switch back to the web page.", Toast.LENGTH_LONG).show()
                            result.chapter
                        }
                        is ExtractionResult.Failed -> {
                            Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
                            null
                        }
                    }
                    val reason = (result as? ExtractionResult.LowConfidence)?.reason ?: (result as? ExtractionResult.Failed)?.reason
                    SessionLog.log("Reader: ${result::class.simpleName}, ${extracted?.blocks?.size ?: 0} blocks, next ${extracted?.nextUrl != null}${reason?.let { ", $it" }.orEmpty()}, in ${System.currentTimeMillis() - start} ms")
                    // A page scrolled down opens Reader Mode at the same text, otherwise at the saved place.
                    startParagraph = extracted?.let { blockAt(it.blocks.map(::textOf), textAtTop) }
                        ?: extracted?.let { progress.get(normalizeUrl(it.url))?.paragraphIndex } ?: 0
                    val listed = extracted?.let { withContext(Dispatchers.IO) { downloads.alongList(it) } }
                    loadingChapter = false
                    chapter = listed
                }
            }
        }
    }

    /** Saves the chapter on the selected tab's web page to read offline, as Reader Mode would show it. */
    fun saveThisChapter() {
        val view = tabs.selected.webView ?: return
        val url = view.url ?: return
        scope.launch {
            // Part of a page could be saved as if it were the whole chapter.
            if (view.run("document.readyState") == "loading") {
                toast("The page is still loading. Try again in a moment.")
                return@launch
            }
            val html = view.run(HTML_SCRIPT) as? String ?: return@launch
            val result = withContext(Dispatchers.Default) { ChapterExtractor.extract(html, url, settings.readerSelectorFor(url)) }
            SessionLog.log("Save chapter: ${result::class.simpleName}")
            when (result) {
                is ExtractionResult.Success -> {
                    withContext(Dispatchers.IO) { offline.save(downloads.alongList(result.chapter)) }
                    toast("Chapter saved to read offline")
                }
                is ExtractionResult.LowConfidence -> toast("Not saved: ${result.reason}. Open Reader to check the text and save it there.")
                is ExtractionResult.Failed -> toast("Not saved: ${result.reason}")
            }
        }
    }

    /** Opens the Download chapters screen over whatever is open, for the novel at [indexUrl]. */
    fun downloadNovel(indexUrl: String) {
        if (download != indexUrl) chapterBehind = chapter
        chapter = null
        download = indexUrl
    }

    /** Opens a GitHub issue about how Reader Mode reads this page, with the page's outline but none of its text. */
    fun reportExtraction() {
        val view = tabs.selected.webView ?: return
        val url = view.url.orEmpty()
        view.evaluateJavascript("document.documentElement.outerHTML") { json ->
            val html = JSONTokener(json).nextValue() as? String ?: return@evaluateJavascript
            scope.launch {
                val outline = withContext(Dispatchers.Default) { ChapterExtractor.outline(html, url, settings.readerSelectorFor(url)) }
                val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                val report = feedbackUrl(
                    version, Build.VERSION.RELEASE, "${Build.MANUFACTURER} ${Build.MODEL}", url, SessionLog.lines(),
                    title = "Reader: ${Uri.parse(url).host.orEmpty()}", details = outline,
                )
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(report)))
            }
        }
    }

    /** Closes Reader Mode so the next tap on the page shows where the chapter text is. */
    fun startPicking() {
        chapter = null
        finding = false
        picking = true
    }

    /**
     * Finds the chapter text at a tap, given as fractions of the page's size, and when
     * Reader Mode can read it there, keeps the place for the site and opens Reader Mode.
     */
    fun pickAt(x: Float, y: Float) {
        val view = tabs.selected.webView ?: return
        val url = view.url.orEmpty()
        view.evaluateJavascript(pickScript(x, y)) { selectorJson ->
            val selector = JSONTokener(selectorJson).nextValue() as? String
            view.evaluateJavascript("document.documentElement.outerHTML") { json ->
                val html = JSONTokener(json).nextValue() as? String
                scope.launch {
                    val result = if (selector.isNullOrEmpty() || html == null) null
                    else withContext(Dispatchers.Default) { ChapterExtractor.extract(html, url, selector) }
                    SessionLog.log("Pick: ${result?.let { it::class.simpleName } ?: "nothing"}")
                    if (result == null || result is ExtractionResult.Failed) {
                        Toast.makeText(context, "No chapter text there. Tap a paragraph of the chapter.", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    settings.setReaderSelector(url, selector)
                    picking = false
                    openReader()
                }
            }
        }
    }

    /** Switches the selected tab to [selected], or opens Reader Mode over it. */
    fun selectMode(selected: BrowseMode) {
        val tab = tabs.selected
        SessionLog.log("Mode: $selected")
        settings.rememberMode(tab.url, selected)
        if (selected == BrowseMode.Reader) {
            openReader()
        } else if (selected != tab.mode) {
            tab.mode = selected
            tab.client?.filtering = selected == BrowseMode.Clean
            // The place keeps the mode it was read in.
            scope.launch { savePlace(tab) }
            tab.webView?.let {
                applyCosmeticScript(it, tab)
                it.reload()
            }
        }
    }

    /** Turns Desktop site on or off for the selected tab and reloads its page. */
    fun toggleDesktopSite() {
        val tab = tabs.selected
        tab.desktop = !tab.desktop
        SessionLog.log("Desktop site: ${tab.desktop}")
        tab.webView?.let {
            applyDesktopSite(it, tab)
            it.reload()
        }
    }

    /** Makes [tab]'s WebView and loads its page, from its saved Back and Forward list if it was unloaded. */
    fun createWebView(tab: Tab, filterEngine: FilterEngine) {
        tab.webView = (if (incognito) IncognitoWebView(context) else WebView(context)).apply {
            this.settings.javaScriptEnabled = true
            this.settings.domStorageEnabled = true
            this.settings.setSupportMultipleWindows(true)
            // Pages can't read what other apps share through content addresses.
            this.settings.allowContentAccess = false
            // Some sites refuse in-app browsers, so the app looks like Chrome.
            tab.desktopScript = null // It belonged to the tab's last WebView, if it had one.
            applyDesktopSite(this, tab)
            val pageClient = CleanWebViewClient(filterEngine) { url, back ->
                val moved = normalizeUrl(tab.url) != normalizeUrl(url)
                tab.url = url
                tab.canGoBack = back
                tab.canGoForward = this.canGoForward()
                if (moved) {
                    tab.listed = null
                    tab.other = null
                    tab.beforeList = null
                    tab.afterList = null
                    tab.linksFound = false
                    tab.text = null
                    tab.left = null
                }
                scope.launch {
                    locate(tab, url)
                    // Some sites change page without loading one, which never finishes.
                    delay(INSPECT_DELAY_MS)
                    if (tab.url == url && this@apply.progress == 100) inspect(tab)
                }
            }
            pageClient.filtering = tab.mode == BrowseMode.Clean
            pageClient.onPageFinished = {
                tab.title = title
                val reading = tab.readAfterLoad || (tab === tabs.selected && chapter != null)
                if (settings.historyEnabled && tab.url.startsWith("http")) {
                    val entry = HistoryEntry(
                        url = tab.url,
                        title = title,
                        visitedAt = System.currentTimeMillis(),
                        mode = (if (reading) BrowseMode.Reader else tab.mode).name,
                    )
                    scope.launch { database.history().record(entry) }
                }
                if (tab.readAfterLoad) {
                    tab.readAfterLoad = false
                    tab.resume = false
                    if (tab === tabs.selected) openReader(retries = LOAD_RETRIES)
                } else if (tab.resume) {
                    scope.launch { resumePlace(tab) }
                }
                scope.launch {
                    locate(tab, tab.url)
                    inspect(tab)
                }
            }
            pageClient.onPageError = {
                if (it != null) SessionLog.log("Page error: ${it.title} (${it.detail})")
                tab.pageError = it
                // A chapter saved for offline reading opens in Reader Mode when its page can't load.
                if (it != null && tab === tabs.selected && !onShelf) {
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { downloads.open(it.url) ?: offline.get(it.url) } ?: return@launch
                        SessionLog.log("Reader: saved copy")
                        tab.readAfterLoad = false
                        startParagraph = progress.get(normalizeUrl(saved.url))?.paragraphIndex ?: 0
                        loadingChapter = false
                        chapter = saved
                    }
                }
            }
            webViewClient = pageClient
            webChromeClient = PopupChromeClient { pageClient.filtering }
            installCosmeticFilter(this, filterEngine) { pageClient.filtering }
            tab.cosmeticScript = null // It belonged to the tab's last WebView, if it had one.
            applyCosmeticScript(this, tab)
            setOnLongClickListener {
                val hit = hitTestResult
                if (hit.type != WebView.HitTestResult.SRC_ANCHOR_TYPE || hit.extra == null) return@setOnLongClickListener false
                linkMenu = LinkMenu(hit.extra!!, fromPage = true)
                true
            }
            setOnScrollChangeListener { _, _, _, _, _ ->
                tab.saving?.cancel()
                tab.saving = scope.launch {
                    delay(SAVE_DELAY_MS) // save once scrolling settles
                    savePlace(tab)
                    follow(tab)
                }
            }
            setDownloadListener { url, _, disposition, type, _ ->
                if (!isBookDownload(url, disposition, type)) return@setDownloadListener
                if (isWebUrl(url)) book = url else toast("This site's download can't be added to Books")
            }
            tab.client = pageClient
            val saved = tab.savedState
            tab.savedState = null
            if (saved != null) {
                restoreState(saved)
            } else if (isWebUrl(tab.url)) {
                pageClient.userNavigated()
                loadUrl(tab.url)
            }
        }
    }

    LaunchedEffect(link) {
        newTab(link ?: return@LaunchedEffect, plain = true)
        onLinkOpened()
    }
    LaunchedEffect(resume) {
        continueNovel(resume ?: return@LaunchedEffect)
        onResumed()
    }
    LaunchedEffect(shared) {
        val address = shared ?: return@LaunchedEffect
        if (adding?.busy != true) adding = Adding(address)
        addingShown = true
        onSharedOpened()
    }

    // Only the selected tab's page runs, and only while it shows. The others pause, and all but the most recently
    // shown are unloaded, to keep memory low on the reference phones.
    // A tab has no page, and needs no filters, until it has an address, as when the app opens for a book.
    val hasPage = pageUrl.isNotEmpty()
    LaunchedEffect(filterEngine, selectedTab, shown, hasPage) {
        if (hasPage) onNeedFilters()
        val engine = filterEngine ?: return@LaunchedEffect
        if (!settings.browsingRemoved) {
            removeOldBrowsing(context)
            settings.browsingRemoved = true
        }
        if (hasPage && selectedTab.webView == null) createWebView(selectedTab, engine)
        tabs.recent.forEach { if (it === selectedTab && shown) it.webView?.onResume() else it.webView?.onPause() }
        tabs.recent.filter { it.webView != null }.drop(MAX_LIVE_TABS).forEach(::unload)
    }
    DisposableEffect(Unit) {
        onDispose { tabs.all.forEach { tab -> tab.webView?.let(::destroyWebView) } }
    }

    // Reading stats: a chapter of a shelved novel counts as read while its page shows.
    val pageItem = selectedTab.listed?.novel?.readItem()
        ?.takeIf { shown && !onShelf && novelPage == null && download == null && chapter == null && !showTabs && selectedTab.pageError == null }
    ReadingNow(stats, pageItem)
    LaunchedEffect(selectedTab, pageKey, pageItem) {
        if (pageItem == null) return@LaunchedEffect
        val tab = selectedTab
        var tries = 0
        while (tab.text == null && tries < TEXT_TRIES) {
            delay(INSPECT_DELAY_MS)
            // The place in the page is known once it has loaded.
            if (tab.resume) continue
            tries++
            val html = tab.webView?.run(HTML_SCRIPT) as? String ?: continue
            val url = tab.url
            tab.text = withContext(Dispatchers.Default) {
                when (val read = ChapterExtractor.extract(html, url, settings.readerSelectorFor(url))) {
                    is ExtractionResult.Success -> read.chapter
                    is ExtractionResult.LowConfidence -> read.chapter
                    is ExtractionResult.Failed -> null
                }?.let { ChapterText(it.blocks.map(::textOf)) }
            }
        }
        follow(tab)
    }
    val pagePace = rememberPace(stats, pageItem)

    BackHandler(enabled = !onShelf) {
        val tab = tabs.selected
        when {
            tab.canGoBack -> tab.webView?.goBack()
            tab.plain -> closePlain()
            else -> onShelf = true
        }
    }
    BackHandler(enabled = finding && !onShelf) { finding = false }
    BackHandler(enabled = picking && !onShelf) { picking = false }
    Box(modifier) {
        Column {
            val refresh = ReadingOption("Refresh") { selectedTab.webView?.reload() }
            val desktop = ReadingOption("Desktop site", checked = selectedTab.desktop, onClick = ::toggleDesktopSite)
            if (selectedTab.plain) {
                PlainTopBar(selectedTab.title ?: hostOf(pageUrl), onClose = ::closePlain) { ReadingMenu(listOf(refresh, desktop)) }
            } else {
                val name = novel?.novel?.let { it.title ?: it.siteDomain }
                ReadingTopBar(
                    title = if (selectedTab.other != null && name != null) "Another novel" else name ?: selectedTab.title?.ifBlank { null } ?: hostOf(pageUrl),
                    openTabs = tabs.all.count { it.url.isNotEmpty() },
                    onBack = { onShelf = true },
                    onIndex = novel?.let { { novelPage = it.novel.id } },
                    onTabs = { showTabs = true },
                ) {
                    ReadingMenu(
                        listOfNotNull(
                            refresh,
                            ReadingOption("Forward", enabled = selectedTab.canGoForward) { selectedTab.webView?.goForward() },
                            ReadingOption(if (bookmarked) "Remove bookmark" else "Bookmark this page") {
                                scope.launch {
                                    if (bookmarked) {
                                        database.bookmarks().delete(pageKey)
                                    } else if (pageUrl.isNotEmpty()) {
                                        database.bookmarks().save(Bookmark(pageKey, pageUrl, selectedTab.webView?.title, System.currentTimeMillis()))
                                    }
                                }
                            },
                            ReadingOption("Set as current chapter", enabled = novel != null && selectedTab.listed == null && selectedTab.other == null, onClick = ::setAsCurrent),
                            ReadingOption("Add as a novel", enabled = selectedTab.listed == null && adding?.busy != true, onClick = ::addThisPage),
                            ReadingOption("Find in page") { finding = true },
                            desktop,
                            ReadingOption(if (settings.fullScreen) "Exit full screen" else "Full screen") { settings.fullScreen = !settings.fullScreen },
                            ReadingOption("Show Reader the chapter text", onClick = ::startPicking),
                            // The report is public, and names the page.
                            ReadingOption("Report a Reader problem", onClick = ::reportExtraction).takeUnless { incognito },
                        ),
                    )
                }
                val findView = selectedTab.webView
                if (finding && findView != null) {
                    WebFindBar(findView, onClose = { finding = false })
                } else {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        BrowseModeButtons(selectedTab.mode, onSelect = ::selectMode, modifier = Modifier.weight(1f))
                        val saved = savedChapters.any { normalizeUrl(it.url) == pageKey }
                        DownloadButton(
                            saved = saved,
                            canSave = selectedTab.pageError == null,
                            onSave = {
                                if (saved) scope.launch(Dispatchers.IO) { offline.remove(listOf(pageUrl)) } else saveThisChapter()
                            },
                            onNovel = pageNovel?.let { { downloadNovel(it.novel.indexUrl) } },
                        )
                    }
                }
                selectedTab.other?.let { OtherNovelStrip(it, busy = adding?.busy == true, onAdd = ::addThisPage, onOpen = { id -> novelPage = id }) }
            }
            // Clip, because a WebView with no page yet fills its whole canvas, which in Compose
            // is not limited to its own bounds and hid the bars above it.
            Box(Modifier.weight(1f).clipToBounds()) {
                if (filterEngine == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    // Holds the selected tab's WebView; the others wait outside the view tree.
                    AndroidView(
                        factory = ::FrameLayout,
                        update = { frame ->
                            val view = selectedTab.webView
                            if (frame.getChildAt(0) !== view) {
                                frame.removeAllViews()
                                if (view != null) {
                                    (view.parent as? ViewGroup)?.removeView(view)
                                    frame.addView(view)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (picking && !onShelf) {
                    PickOverlay(onPick = ::pickAt, onCancel = { picking = false })
                }
                selectedTab.pageError?.let { error ->
                    ErrorPage(
                        error = error,
                        canGoBack = selectedTab.canGoBack,
                        onRetry = { load(error.url, mode = selectedTab.mode) },
                        onBack = { selectedTab.webView?.goBack() },
                        onOpen = { load(it) },
                        onShowSitePage = { selectedTab.pageError = null },
                    )
                }
            }
            if (novel != null) {
                val listed = selectedTab.listed
                val chapterName = if (novel.number > 0 && !novel.followed) "chapter ${novel.number}" else novel.novel.placeTitle
                val total = "%,d".format(Locale.US, novel.total)
                ChapterBar(
                    title = when {
                        listed == null -> if (novel.novel.placeUrl == null) "Not started" else "Your place is kept"
                        novel.followed -> listed.title?.ifEmpty { null } ?: "Your current chapter"
                        listed.number > 0 -> "Chapter ${listed.number} of $total"
                        else -> "Your current chapter"
                    },
                    line = if (listed != null) listOfNotNull("${(selectedTab.percent * 100).toInt()}%", pagePace?.let { pace -> selectedTab.left?.let { "about ${timeFor(it, pace)} left" } }).joinToString(" · ") else listOfNotNull(novel.novel.title ?: novel.novel.siteDomain, chapterName).joinToString(", "),
                    percent = if (listed != null) selectedTab.percent else null,
                    onPrevious = { step(forward = false) }.takeIf { listed != null && (listed.number > 1 && !novel.followed || selectedTab.beforeList != null) },
                    onNext = { step(forward = true) }.takeIf { listed != null && (listed.number in 1 until novel.total && !novel.followed || selectedTab.afterList != null) },
                )
            }
        }
        if (onShelf) {
            ShelfScreen(
                database = database,
                settings = settings,
                section = section,
                onSection = { section = it },
                openTabs = tabs.all.count { it.url.isNotEmpty() },
                offline = savedChapters,
                refreshing = shelf.refreshingAll,
                actions = ShelfActions(
                    onNovel = { novelPage = it },
                    onContinue = ::continueNovel,
                    onAdd = { item ->
                        addingShown = true
                        val url = item?.chapterUrl
                        if (url != null) addNovel(url) else if (adding == null) adding = Adding()
                    },
                    onOpen = { load(it, novelId = null) },
                    onRead = { read(it, novelId = null) },
                    onMore = { url, read -> linkMenu = LinkMenu(url, fromPage = false, read = read) },
                    onRemove = downloads::remove,
                    onDownload = {
                        download = it
                        downloadedOnly = true
                    },
                    onRemoveOffline = { urls -> scope.launch(Dispatchers.IO) { offline.remove(urls) } },
                    onTabs = { showTabs = true },
                    onBooks = onBooks,
                    onRefresh = ::refreshAll,
                    onSettings = onSettings,
                ),
            )
        }
        novelPage?.let { id ->
            BackHandler { novelPage = null }
            NovelScreen(
                id = id,
                shelf = shelf,
                dao = dao,
                settings = settings,
                savedAlone = savedChapters,
                onContinue = ::continueNovel,
                onChapter = ::openListed,
                onMore = { linkMenu = LinkMenu(it, fromPage = false) },
                onSite = { load(it, novelId = id) },
                onDownload = { download = it },
                onMoved = { moves -> scope.launch(Dispatchers.IO) { offline.move(moves) } },
                onDeleteSaved = { downloads.deleteSaved(id) },
                onRemove = {
                    novelPage = null
                    tabs.all.filter { it.novelId == id }.forEach {
                        it.novelId = null
                        it.listed = null
                    }
                    downloads.remove(id)
                },
                onBack = { novelPage = null },
            )
        }
        download?.let { indexUrl ->
            fun close() {
                download = null
                downloadedOnly = false
                val behind = chapterBehind ?: return
                chapterBehind = null
                scope.launch {
                    startParagraph = progress.get(normalizeUrl(behind.url))?.paragraphIndex ?: 0
                    chapter = behind
                }
            }
            BackHandler(onBack = ::close)
            DownloadScreen(
                downloads = downloads,
                settings = settings,
                indexUrl = indexUrl,
                onRead = { url -> read(url, onlyDownloaded = downloadedOnly) },
                onBack = ::close,
            )
        }
        chapter?.let { current ->
            BackHandler { chapter = null }
            val highlights by remember(current.url) { database.highlights().forChapter(normalizeUrl(current.url)) }
                .collectAsState(emptyList())
            // Whether the page underneath is this chapter's, rather than the shelf or a novel's page with a downloaded copy over it.
            val overPage = !onShelf && novelPage == null && download == null
            val saved = savedChapters.any { normalizeUrl(it.url) == normalizeUrl(current.url) }
            // The novel that lists the chapter, or the page's when it is a chapter its list doesn't have.
            val listedIn by produceState<Long?>(null, current.url, novels) {
                value = withContext(Dispatchers.IO) { dao.chapter(normalizeUrl(current.url))?.novelId }
            }
            val chapterNovel = novels.find { it.novel.id == listedIn } ?: pageNovel.takeIf { overPage }
            val item = chapterNovel?.novel?.readItem() ?: current.readItem()
            ReadingNow(stats, item.takeIf { shown && !showTabs })
            ReaderScreen(
                chapter = current,
                item = item,
                stats = stats,
                loading = loadingChapter,
                settings = settings,
                startParagraph = startParagraph,
                onProgress = { paragraph, percent ->
                    scope.launch {
                        progress.save(
                            ChapterProgress(
                                chapterUrl = normalizeUrl(current.url),
                                siteDomain = Uri.parse(current.url).host.orEmpty(),
                                novelTitle = current.novelTitle,
                                chapterTitle = current.chapterTitle,
                                paragraphIndex = paragraph,
                                percent = percent,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                        val text = current.blocks.getOrNull(paragraph)?.let(::textOf)?.takeIf { paragraph > 0 }
                        withContext(Dispatchers.IO) { shelf.savePlace(current.url, current.chapterTitle, BrowseMode.Reader, text, percent) }
                    }
                },
                onBack = { chapter = null },
                onReport = ::reportExtraction.takeUnless { incognito },
                onPickText = if (overPage) ::startPicking else null,
                downloadButton = {
                    DownloadButton(
                        saved = saved,
                        canSave = true,
                        onSave = {
                            scope.launch(Dispatchers.IO) {
                                if (saved) offline.remove(listOf(current.url)) else offline.save(current)
                            }
                        },
                        onNovel = chapterNovel?.let { { downloadNovel(it.novel.indexUrl) } },
                    )
                },
                onForgetPick = {
                    settings.setReaderSelector(current.url, null)
                    openReader()
                }.takeIf { overPage && settings.readerSelectorFor(current.url) != null },
                onClose = { url, text ->
                    val view = tabs.selected.webView
                    if (view != null && normalizeUrl(view.url.orEmpty()) == normalizeUrl(url)) {
                        view.evaluateJavascript(scrollToTextScript(text), null)
                    }
                },
                onOpen = { url ->
                    loadingChapter = true
                    // Reading from Downloads never leaves the downloaded chapters.
                    read(url, onlyDownloaded = downloadedOnly)
                },
                highlights = highlights,
                onHighlight = { highlight: Highlight ->
                    scope.launch { database.highlights().insert(highlight) }
                    Unit
                },
                onRemoveHighlights = { scope.launch { database.highlights().delete(it) } },
            )
        }
        if (showTabs) {
            BackHandler { showTabs = false }
            TabsScreen(
                tabs = tabs.all,
                selected = selectedTab,
                onSelect = { tab ->
                    showTabs = false
                    selectTab(tab)
                },
                onClose = ::closeTab,
                onNewTab = {
                    showTabs = false
                    newTab()
                },
                onBack = { showTabs = false },
            )
        }
    }
    adding?.takeIf { addingShown }?.let { state ->
        AddNovelDialog(
            state,
            onChange = { adding = it },
            onAdd = { addNovel(it) },
            onDismiss = {
                addingShown = false
                if (!state.busy) adding = null
            },
        )
    }
    book?.let { url ->
        AlertDialog(
            onDismissRequest = { book = null },
            title = { Text("Add to Books?") },
            text = { Text("This download is a book. The app can keep a copy and add it to your books.") },
            confirmButton = {
                TextButton(onClick = {
                    book = null
                    onAddBook(url)
                    if (tabs.selected.plain) closePlain()
                }) { Text("Add to Books") }
            },
            dismissButton = { TextButton(onClick = { book = null }) { Text("Cancel") } },
        )
    }

    linkMenu?.let { menu ->
        LinkSheet(
            menu.url,
            canOpenInBackground = menu.fromPage,
            onOpen = { inBackground ->
                linkMenu = null
                // A page opened from a novel stays with it until it turns out to be another novel's.
                newTab(menu.url, inBackground, menu.read, novelId = if (menu.fromPage) tabs.selected.novelId else null)
                if (inBackground) Toast.makeText(context, "Opened in a background tab", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { linkMenu = null },
        )
    }
}

/** Runs [script] in the page and gives what it returns, as text, a number, true or false, or null. */
private suspend fun WebView.run(script: String): Any? = suspendCoroutine { next ->
    evaluateJavascript(script) { json -> next.resume(JSONTokener(json.orEmpty().ifEmpty { "null" }).nextValue().takeIf { it != org.json.JSONObject.NULL }) }
}

private const val HTML_SCRIPT = "document.documentElement.outerHTML"

/** Deletes what the web browser of version 6 and earlier kept: the recent sites with their icons, and incognito tabs' cookies. */
private fun removeOldBrowsing(context: Context) {
    context.deleteSharedPreferences("recent_sites")
    File(context.filesDir, "site-icons").deleteRecursively()
    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) runCatching { ProfileStore.getInstance().deleteProfile("incognito") }
}

/** Removes [view] from the screen and frees it. */
private fun destroyWebView(view: WebView) {
    (view.parent as? ViewGroup)?.removeView(view)
    view.destroy()
}

/**
 * Tabs whose pages stay loaded: the one shown and the two shown before it. The rest are
 * unloaded and reload when shown, so many tabs don't use up memory on the reference phones.
 */
private const val MAX_LIVE_TABS = 3

/** Up to 4 seconds of retries after a page load, for chapter text rendered by script. */
private const val LOAD_RETRIES = 8
private const val RETRY_DELAY_MS = 500L
private const val SAVE_DELAY_MS = 500L

/** How often a page is read for the reading stats until its chapter is found. */
private const val TEXT_TRIES = 6

/** How long after a page opens it is looked at again, for sites that draw their pages with script. */
private const val INSPECT_DELAY_MS = 2_500L

/** WebView's user agent without the "; wv" and "Version/4.0" marks that tell sites it is an in-app browser. */
internal fun chromeUserAgent(webViewAgent: String): String =
    webViewAgent.replace("; wv)", ")").replace(" Version/4.0", "")

/** Over the page while picking: a note on what to do, and the next tap goes to [onPick] as fractions of the page's size. */
@Composable
private fun PickOverlay(onPick: (x: Float, y: Float) -> Unit, onCancel: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { onPick(it.x / size.width, it.y / size.height) }
            },
    ) {
        Surface(tonalElevation = 3.dp, shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Tap a paragraph of the chapter text.", Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    }
}
