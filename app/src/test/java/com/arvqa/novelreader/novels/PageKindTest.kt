package com.arvqa.novelreader.novels

import com.arvqa.novelreader.offline.FakeSite.Companion.SITE
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterHtml
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import com.arvqa.novelreader.offline.FakeSite.Companion.indexHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageKindTest {
    private fun chapter(extra: String, url: String = chapterUrl(9), title: String = "Chapter 9") =
        pageKind(chapterHtml(title, extra), url) as PageKind.Chapter

    @Test
    fun pagesThatAreNotAChapterAreNothing() {
        assertEquals(PageKind.Other, pageKind(indexHtml(1..8), "$SITE/salt"))
        assertEquals(PageKind.Other, pageKind(indexHtml(1..8), "$SITE/"))
        assertEquals(PageKind.Other, pageKind("<html><title>Sign in</title><body><form></form></body></html>", "$SITE/login"))
    }

    @Test
    fun aChapterGivesItsNeighbours() {
        val kind = chapter("<a href='/lantern'>Lantern</a><a href='/lantern/chapter-8'>Previous</a><a href='/lantern/chapter-10'>Next</a>")
        assertEquals("Chapter 9", kind.name)
        assertEquals(chapterUrl(8), kind.prev)
        assertEquals(chapterUrl(10), kind.next)
    }

    @Test
    fun theNovelsNameIsThePartOfTheTitleThatIsNotTheChapters() {
        assertEquals("The Lantern Road", chapter("", title = "Chapter 9: Low Tide - The Lantern Road - Novels").title)
    }

    @Test
    fun sharedTextGivesTheAddressInIt() {
        assertEquals("https://novels.example/lantern", pageAddress("The Lantern Road\nhttps://novels.example/lantern"))
        assertEquals("https://novels.example/lantern", pageAddress(" novels.example/lantern "))
        assertNull(pageAddress("lantern road"))
    }
}
