package com.arvqa.novelreader.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FollowingTest {
    @Test
    fun chaptersOfANovelShareAPartOfTheirAddress() {
        fun same(part: String, vararg urls: String) = urls.forEach { assertEquals(it, part, novelPart("https://$it")) }
        same("a.example/lantern/", "a.example/lantern/chapter-5", "a.example/lantern/chapter-50-low-tide.html", "a.example/lantern/chapter/9/")
        same("a.example/lantern-", "a.example/lantern-chapter-5/", "a.example/lantern-chapter-6")
        same("a.example/fiction/123/lantern/", "a.example/fiction/123/lantern/chapter/456/chapter-5-gate", "a.example/fiction/123/lantern/chapter/789/chapter-6")
        same("a.example/book/12345/", "a.example/book/12345/67890")
    }

    @Test
    fun anAddressThatNamesNoNovelHasNoSuchPart() {
        for (url in listOf("a.example", "a.example/", "a.example/98765", "a.example/chapter-5", "a.example/read/chapter-5", "a.example/novels/98765", "a.example/2026/05/chapter-5", "a.example/lantern/chapter?id=5")) {
            assertNull(url, novelPart("https://$url"))
        }
    }

    @Test
    fun aChaptersNumberComesFromItsTitleOrItsAddress() {
        assertEquals(12.5, numberIn("Lantern Chapter 12.5: Low Tide", "https://a.example/lantern/chapter-3"))
        assertEquals(3.0, numberIn("Low Tide", "https://a.example/lantern/chapter-3-low-tide"))
        assertEquals(7.0, numberIn("第7章", "https://a.example/x"))
        assertNull(numberIn("Prologue", "https://a.example/lantern/prologue"))
    }
}
