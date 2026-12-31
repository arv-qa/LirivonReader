package com.arvqa.novelreader.lookup

import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import org.json.JSONTokener

/** Holds a web page, and adds Define and Translate to its own menu over selected text. [onLookUp] gets that text. */
class PageFrame(context: Context, private val onLookUp: (LookUp, String) -> Unit) : FrameLayout(context) {
    override fun startActionModeForChild(child: View, callback: ActionMode.Callback, type: Int): ActionMode? {
        if (child !is WebView) return super.startActionModeForChild(child, callback, type)
        val menu = PageSelectionMenu(callback) { mode, lookUp ->
            child.evaluateJavascript("getSelection().toString()") { json ->
                // Only now, as closing the menu also clears the selection.
                mode.finish()
                onLookUp(lookUp, JSONTokener(json).nextValue() as? String ?: "")
            }
        }
        return super.startActionModeForChild(child, menu, type)
    }
}

/** The menu that [page] makes over its selected text, with Define and Translate after Copy. */
class PageSelectionMenu(private val page: ActionMode.Callback, private val onPick: (ActionMode, LookUp) -> Unit) : ActionMode.Callback2() {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu) = page.onCreateActionMode(mode, menu)

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
        // First, as the page makes its items again, and Android only removes a group of items up to one from outside it.
        LookUp.entries.forEach { menu.removeItem(FIRST_ID + it.ordinal) }
        val changed = page.onPrepareActionMode(mode, menu)
        // Without Copy nothing is selected, as when the menu only pastes into a field. The page takes its name from Android too.
        val name = Resources.getSystem().getString(android.R.string.copy)
        val copy = (0 until menu.size()).map(menu::getItem).find { it.title.toString() == name } ?: return changed
        LookUp.entries.forEach { menu.add(Menu.NONE, FIRST_ID + it.ordinal, copy.order, it.title) }
        return true
    }

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        val lookUp = LookUp.entries.getOrNull(item.itemId - FIRST_ID) ?: return page.onActionItemClicked(mode, item)
        onPick(mode, lookUp)
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) = page.onDestroyActionMode(mode)

    // Keeps the menu beside the selection, not over it.
    override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
        if (page is ActionMode.Callback2) page.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
    }

    private companion object {
        const val FIRST_ID = 1
    }
}
