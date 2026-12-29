package com.arvqa.novelreader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebNovelTest {
    private val novel = "https://m.webnovel.com/book/2236"
    private val start = """<script type="application/ld+json">{"urlTemplate":"$novel/6003"}</script><a href="/book/the-lantern_2236/low-tide..._6004">Read Now</a>"""

    @Test
    fun aPageHasOneAddressWithAndWithoutNames() {
        for (url in listOf("$novel/6003", "$novel/6003?from=comment", "http://M.webnovel.com/book/the-lantern's-road_2236/is-it-real!-(prologue)_6003/")) {
            assertEquals("$novel/6003", normalizeUrl(url))
        }
        assertEquals(novel, normalizeUrl("https://m.webnovel.com/book/the-lantern_2236"))
        assertEquals("$novel/reviews", normalizeUrl("$novel/reviews"))
        assertEquals("$novel/6003/comments?orderType=1", normalizeUrl("$novel/6003/comments?orderType=1"))
        assertEquals("https://novels.example/book/lantern_22/60", normalizeUrl("https://novels.example/book/lantern_22/60"))
    }

    @Test
    fun aNovelsOwnPageGivesItsFirstChapter() {
        assertEquals("$novel/6003", webNovelStart(start, "https://m.webnovel.com/book/the-lantern_2236"))
        assertEquals("$novel/6004", webNovelStart(start.substringAfter("</script>"), novel))
        assertNull(webNovelStart("<a href='/book/99/1'>Another</a>", novel))
        assertNull(webNovelStart(start, "$novel/6003"))
        assertNull(webNovelStart(start, "$novel/reviews"))
    }

    @Test
    fun aTitleNamesTheNovelAndTheChapter() {
        assertEquals("The Lantern Road" to "Chapter 2: Low Tide - Part 1", webNovelNames("The Lantern Road Chapter 2 - Low Tide - Part 1 - WebNovel"))
        assertNull(webNovelNames("The Lantern Road - Eli - WebNovel"))
    }
}
