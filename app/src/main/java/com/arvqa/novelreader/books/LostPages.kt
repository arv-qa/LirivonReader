package com.arvqa.novelreader.books

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.arvqa.novelreader.feedback.SessionLog

/**
 * Keeps the app open when Android stops the process that draws the pages of a book, which Readium
 * leaves to close the app, and calls [onLost] once then. The pages can't be used any more.
 */
internal class LostPages(private val onLost: () -> Unit) : FragmentManager.FragmentLifecycleCallbacks() {
    private var lost = false

    override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) = watch(v)

    internal fun watch(view: View) {
        if (view is WebView) view.webViewClient = Client(view.webViewClient)
        else if (view is ViewGroup) for (i in 0 until view.childCount) watch(view.getChildAt(i))
    }

    /** Passes on what Readium's own [client]s listen to. */
    private inner class Client(private val client: WebViewClient) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = client.shouldOverrideUrlLoading(view, request)

        override fun shouldOverrideKeyEvent(view: WebView, event: KeyEvent) = client.shouldOverrideKeyEvent(view, event)

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = client.shouldInterceptRequest(view, request)

        override fun onPageFinished(view: WebView, url: String) = client.onPageFinished(view, url)

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (!lost) {
                lost = true
                SessionLog.log("The book's pages ${if (detail.didCrash()) "crashed" else "were stopped for memory"}")
                onLost()
            }
            return true
        }
    }
}
