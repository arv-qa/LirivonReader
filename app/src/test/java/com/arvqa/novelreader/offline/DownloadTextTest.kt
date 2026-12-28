package com.arvqa.novelreader.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadTextTest {
    @Test
    fun `tested chapters are counted and the failed ones named`() {
        val samples = listOf(
            Sample("https://site.example/c1", "Chapter 1", null, 1024 * 1024),
            Sample("https://site.example/c50", "Chapter 50", ChapterError.NoText, 0),
        )
        assertEquals(
            listOf("2 tested: 1 read, 1 failed. The others are checked as they download.", "Chapter 50: no chapter text was found."),
            reportLines(Report(Outcome.Partial, samples)),
        )
    }

    @Test
    fun `every pause reason tells the reader what to do`() {
        PauseReason.entries.forEach { assertTrue(it.name, pauseText(it.name).isNotEmpty()) }
        assertEquals("", pauseText(null))
        assertEquals("", pauseText("NotAReason"))
    }
}
