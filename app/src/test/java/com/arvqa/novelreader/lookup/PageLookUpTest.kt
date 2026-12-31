package com.arvqa.novelreader.lookup

import android.app.Activity
import android.app.Application
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.widget.PopupMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PageLookUpTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).create().get()
    private val menu = PopupMenu(activity, activity.window.decorView).menu
    private val titles get() = (0 until menu.size()).map { menu.getItem(it).title.toString() }
    private val mode = object : ActionMode() {
        override fun setTitle(title: CharSequence?) = Unit
        override fun setTitle(resId: Int) = Unit
        override fun setSubtitle(subtitle: CharSequence?) = Unit
        override fun setSubtitle(resId: Int) = Unit
        override fun setCustomView(view: android.view.View?) = Unit
        override fun invalidate() = Unit
        override fun finish() = Unit
        override fun getMenu() = this@PageLookUpTest.menu
        override fun getTitle() = null
        override fun getSubtitle() = null
        override fun getCustomView() = null
        override fun getMenuInflater() = activity.menuInflater
    }
    private val clicked = mutableListOf<Int>()
    private val picked = mutableListOf<LookUp>()

    /** A page's menu with [items], which it makes again each time as the phone's web view does. */
    private fun menuOf(vararg items: Int) = PageSelectionMenu(
        object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu) = true

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.removeGroup(GROUP)
                items.forEachIndexed { i, title -> menu.add(GROUP, title, 200 + i, title) }
                return true
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = clicked.add(item.itemId)

            override fun onDestroyActionMode(mode: ActionMode) = Unit
        },
    ) { _, lookUp -> picked += lookUp }

    @Test
    fun defineAndTranslateComeAfterCopyAndOnlyOnce() {
        val selection = menuOf(android.R.string.copy, android.R.string.selectAll)
        repeat(2) { selection.onPrepareActionMode(mode, menu) }
        assertEquals(listOf("Copy", "Define", "Translate", "Select all"), titles)
    }

    @Test
    fun aMenuThatOnlyPastesIsLeftAlone() {
        menuOf(android.R.string.paste, android.R.string.selectAll).onPrepareActionMode(mode, menu)
        assertEquals(listOf("Paste", "Select all"), titles)
    }

    @Test
    fun thePagesOwnItemsStillWork() {
        val selection = menuOf(android.R.string.copy, android.R.string.selectAll)
        selection.onPrepareActionMode(mode, menu)
        (0 until menu.size()).forEach { assertTrue(selection.onActionItemClicked(mode, menu.getItem(it))) }
        assertEquals(listOf(android.R.string.copy, android.R.string.selectAll), clicked)
        assertEquals(LookUp.entries.toList(), picked)
    }

    private companion object {
        const val GROUP = 7
    }
}
