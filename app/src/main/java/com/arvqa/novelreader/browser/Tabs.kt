package com.arvqa.novelreader.browser

import android.os.Bundle
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.ScriptHandler
import com.arvqa.novelreader.novels.Listed
import kotlinx.coroutines.Job

/**
 * One tab of web pages. Its [webView] is null until the tab is shown, and again after it is
 * unloaded to save memory; [savedState] then keeps its Back and Forward list to reload from.
 * A [plain] tab shows a page for Books, with no novel and none of the reading controls.
 */
class Tab(url: String = "", val plain: Boolean = false) {
    var url by mutableStateOf(url)
    var title by mutableStateOf<String?>(null)
    var mode by mutableStateOf(BrowseMode.Normal)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var pageError by mutableStateOf<PageError?>(null)
    var webView by mutableStateOf<WebView?>(null)
    var client: CleanWebViewClient? = null
    var savedState: Bundle? = null

    /** The ad-hiding script, while the tab is in Clean Web; see [applyCosmeticScript]. */
    var cosmeticScript: ScriptHandler? = null

    /** Shows pages as a computer gets them; see [applyDesktopSite]. */
    var desktop by mutableStateOf(false)
    var desktopScript: ScriptHandler? = null

    /** Opens Reader Mode when the page that is loading has finished. */
    var readAfterLoad = false

    /** The id of the shelved novel being read in this tab. Pages it doesn't list leave it as it is. */
    var novelId by mutableStateOf<Long?>(null)

    /** The chapter the tab shows, when a shelved novel lists its page, and how far down it is. */
    var listed by mutableStateOf<Listed?>(null)
    var percent by mutableFloatStateOf(0f)

    /** Where the page's own Previous and Next lead, when its chapter is the first or last in the novel's list. */
    var beforeList by mutableStateOf<String?>(null)
    var afterList by mutableStateOf<String?>(null)

    /** The novel whose page the tab shows, when it isn't the one being read. */
    var other by mutableStateOf<OtherNovel?>(null)

    /** Scrolls to the reader's place when the page that is loading has finished. Until then the place isn't saved. */
    var resume = true

    /** Waits for scrolling to settle, to save the place. */
    var saving: Job? = null

    /** The last unlisted chapter that the novel's list was read again for. */
    var refreshedFor: String? = null
}

/** Another novel's page: its index, or a chapter when [chapter]. [shelfId] is the novel's id when it is on the shelf. */
class OtherNovel(val title: String, val shelfId: Long?, val chapter: Boolean)

/**
 * The open tabs in the order they were opened, and the selected one. Always holds at least
 * one tab. Closing the selected tab selects the one shown before it.
 */
class Tabs<T>(first: T) {
    val all = mutableStateListOf(first)

    var selected by mutableStateOf(first)
        private set

    /** The tabs, most recently shown first; tabs never shown come last. */
    val recent: List<T> get() = shown
    private val shown = mutableListOf(first)

    fun open(tab: T, select: Boolean) {
        all.add(tab)
        shown.add(tab)
        if (select) select(tab)
    }

    fun select(tab: T) {
        selected = tab
        shown.remove(tab)
        shown.add(0, tab)
    }

    /** Closes [tab], which must not be the only one. */
    fun close(tab: T) {
        require(all.size > 1) { "The last tab can't be closed" }
        all.remove(tab)
        shown.remove(tab)
        if (tab == selected) select(shown.first())
    }
}
