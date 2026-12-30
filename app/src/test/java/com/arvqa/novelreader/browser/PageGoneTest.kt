package com.arvqa.novelreader.browser

import android.app.Application
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.arvqa.novelreader.adblock.FilterEngine
import com.arvqa.novelreader.adblock.FilterRequest
import com.arvqa.novelreader.books.LostPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The process that draws web pages can stop at any time, and Android then closes an app that doesn't answer true. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PageGoneTest {
    private val context = RuntimeEnvironment.getApplication()
    private val detail = object : RenderProcessGoneDetail() {
        override fun didCrash() = true

        override fun rendererPriorityAtExit() = 0
    }

    @Test
    fun aWebPageThatStopsLeavesTheAppOpen() {
        val filter = object : FilterEngine {
            override fun shouldBlock(request: FilterRequest) = false

            override fun cosmeticCss(pageUrl: String) = ""

            override fun genericCss(pageUrl: String, classes: List<String>, ids: List<String>) = ""
        }
        var gone = 0
        val client = CleanWebViewClient(filter) { _, _ -> }.apply { onGone = { gone++ } }
        assertTrue(client.onRenderProcessGone(WebView(context), detail))
        assertEquals(1, gone)
    }

    @Test
    fun aBooksPagesThatStopAreReportedOnceAndStillReachReadium() {
        val finished = mutableListOf<String>()
        val pages = List(2) {
            WebView(context).apply {
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        finished += url
                    }
                }
            }
        }
        var lost = 0
        val watch = LostPages { lost++ }
        pages.forEach { page -> watch.watch(FrameLayout(context).apply { addView(page) }) }
        pages.forEach { it.webViewClient.onPageFinished(it, "a") }
        assertEquals(listOf("a", "a"), finished)
        assertTrue(pages.all { it.webViewClient.onRenderProcessGone(it, detail) })
        assertEquals(1, lost)
    }
}
