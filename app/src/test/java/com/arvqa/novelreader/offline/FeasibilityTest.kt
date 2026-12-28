package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.offline.FakeSite.Companion.chapterUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The feasibility cases of the version 5 requirement REQ-C03. */
class FeasibilityTest {
    private val site = FakeSite()

    private fun chapters(count: Int) = (1..count).map { OfflineChapter(novelId = 1, url = chapterUrl(it), listOrder = it, title = "Chapter $it") }

    /** Checks a 1,500 chapter novel whose chapters all load, but for [broken] and what [change] does to the site. */
    private fun check(broken: Set<Int> = emptySet(), change: () -> Unit = {}): Report {
        (1..1500).filter { it !in broken }.forEach { site.chapter(chapterUrl(it), "Chapter $it") }
        change()
        return checkChapters(chapters(1500), site.fetcher)
    }

    @Test // TC-C03-01
    fun fiveGoodSamplesOf1500IsSupported() {
        val report = check()
        assertEquals(Outcome.Supported, report.outcome)
        assertEquals(5, report.passed)
        assertEquals(0, report.failed)
        assertEquals(5, site.loads.size)
    }

    @Test
    fun theSamplesAreTheEndsTheMiddleAndTheQuarters() {
        assertEquals(setOf(1, 375, 750, 1126, 1500).map(::chapterUrl).toSet(), check().samples.map { it.url }.toSet())
        assertEquals(chapters(3).toSet(), samplesOf(chapters(3)).toSet())
        assertTrue(samplesOf(emptyList()).isEmpty())
    }

    @Test // TC-C03-02, TC-C03-06
    fun oneFailedSampleOfFiveIsPartialAndNamesTheFailure() {
        val report = check(broken = setOf(750))
        assertEquals(Outcome.Partial, report.outcome)
        assertEquals(4, report.passed)
        assertEquals(listOf(chapterUrl(750) to ChapterError.NotFound), report.samples.filter { it.error != null }.map { it.url to it.error })
    }

    @Test // TC-C03-04
    fun aNetworkLossWhileSamplingIsInconclusive() {
        val report = check { site.put(chapterUrl(750), "", status = 0) }
        assertEquals(Outcome.Inconclusive, report.outcome)
    }

    @Test
    fun aSignInWallIsUnsupportedAndStopsSampling() {
        val report = check { site.put(chapterUrl(1), "<html><body><h1>Sign in</h1><form><input type='password'></form></body></html>") }
        assertEquals(Outcome.Unsupported, report.outcome)
        assertEquals(1, report.samples.size)
    }

    @Test
    fun everySampleFailingIsUnsupported() {
        assertEquals(Outcome.Unsupported, checkChapters(chapters(50), site.fetcher).outcome)
    }

    @Test
    fun theSizeEstimateComesFromTheSamplesThatPassed() {
        val report = Report(Outcome.Partial, listOf(Sample("a", "A", null, 18_000), Sample("b", "B", null, 31_000), Sample("c", "C", ChapterError.Short, 0)))
        assertEquals(3_600_000L..6_200_000L, report.estimate(200))
        assertNull(report.copy(samples = report.samples.takeLast(1)).estimate(200))
    }

    @Test
    fun aReportSurvivesEncodingAndDecoding() {
        val report = check(broken = setOf(750))
        assertEquals(report, Report.decode(report.encode()))
        val odd = report.copy(samples = listOf(Sample("u", "Tab\tand\nbreak", null, 5)))
        assertEquals("Tab and break", Report.decode(odd.encode())!!.samples.single().title)
        assertNull(Report.decode("report 1\tSupported\t9\t0\t1\t\t\t0\t0\t0"))
        assertNull(Report.decode(""))
    }
}
