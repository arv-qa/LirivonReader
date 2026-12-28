package com.arvqa.novelreader.novels

import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterHtml
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import com.arvqa.novelreader.offline.FakeSite.Companion.indexHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageKindTest {
    private fun chapter(extra: String, url: String = chapterUrl(9), title: String = "Chapter 9") =
        pageKind(chapterHtml(title, extra), url) as PageKind.Chapter

    @Test
    fun aListOfChaptersIsAnIndex() {
        val kind = pageKind(indexHtml(1..8), "$SITE/salt") as PageKind.Index
        assertEquals("The Lantern Archive", kind.title)
        assertEquals(8, kind.chapters.size)
        assertTrue(pageKind(indexHtml(1..8).replace("<body>", "<title>Lantern: all chapters</title><body>"), "$SITE/salt/chapters") is PageKind.Index)
    }

    @Test
    fun frontPagesAndPagesWithoutChaptersAreNeither() {
        assertEquals(PageKind.Other, pageKind(indexHtml(1..8), "$SITE/"))
        assertEquals(PageKind.Other, pageKind("<html><title>Sign in</title><body><form></form></body></html>", "$SITE/login"))
    }

    @Test
    fun aChapterGivesItsIndexAndItsNeighbours() {
        val kind = chapter("<a href='/lantern'>Lantern</a><a href='/lantern/chapter-8'>Previous</a><a href='/lantern/chapter-10'>Next</a>")
        assertEquals("$SITE/lantern", kind.index)
        assertEquals(listOf(chapterUrl(8), chapterUrl(10)), kind.near)
        assertEquals("$SITE/salt/toc", chapter("<a href='/salt/toc'>Contents</a>").index)
        assertNull(chapter("<a href='/'>Home</a>").index)
    }

    @Test
    fun anArchiveByDateIsNotAnIndex() {
        val kind = chapter("<a href='/2026/05/'>May</a>", "$SITE/2026/05/chapter-9.html")
        assertNull(kind.index)
    }

    @Test
    fun theNovelsNameIsThePartOfTheTitleThatIsNotTheChapters() {
        assertEquals("The Lantern Road", chapter("", title = "Chapter 9: Low Tide - The Lantern Road - Novels").title)
        assertEquals("The Lantern Road", novelTitle("<title>The Lantern Road | Novels Example</title><h1>Novels Example</h1>"))
        assertEquals("Salt - and Starlight", novelTitle("<title>Salt - and Starlight | Novels</title><h1>Salt - and Starlight</h1>"))
    }

    @Test
    fun anUnlistedChapterBelongsToTheNovelItLeadsBackTo() {
        val index = "$SITE/lantern"
        val listed = { url: String -> url == chapterUrl(8) }
        assertTrue(belongsTo(chapter("<a href='/lantern/chapter-8'>Previous</a>"), chapterUrl(9), index, null, listed))
        assertTrue(belongsTo(chapter("<a href='/lantern'>Lantern</a>"), chapterUrl(9), index, null) { false })
        assertTrue(belongsTo(chapter("", "$SITE/lantern/chapter-8/2"), "$SITE/lantern/chapter-8/2", index, chapterUrl(8), listed))
        assertFalse(belongsTo(chapter("<a href='/salt'>Salt</a>", "$SITE/salt/chapter-9"), "$SITE/salt/chapter-9", index, chapterUrl(8), listed))
    }

    @Test
    fun sharedTextGivesTheAddressInIt() {
        assertEquals("https://novels.example/lantern", indexAddress("The Lantern Road\nhttps://novels.example/lantern"))
        assertEquals("https://novels.example/lantern", indexAddress(" novels.example/lantern "))
        assertNull(indexAddress("lantern road"))
    }
}
