package com.arvqa.novelreader.browser

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import org.json.JSONTokener

/** Runs [script] in the page and gives what it returns, as text, a number, true or false, or null. */
internal suspend fun WebView.run(script: String): Any? = suspendCoroutine { next ->
    evaluateJavascript(script) { json -> next.resume(JSONTokener(json.orEmpty().ifEmpty { "null" }).nextValue().takeIf { it != org.json.JSONObject.NULL }) }
}

internal const val HTML_SCRIPT = "document.documentElement.outerHTML"

/** Deletes what the web browser of version 6 and earlier kept: the recent sites with their icons, and incognito tabs' cookies. */
internal fun removeOldBrowsing(context: Context) {
    context.deleteSharedPreferences("recent_sites")
    File(context.filesDir, "site-icons").deleteRecursively()
    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) runCatching { ProfileStore.getInstance().deleteProfile("incognito") }
}

/** Removes [view] from the screen and frees it. */
internal fun destroyWebView(view: WebView) {
    (view.parent as? ViewGroup)?.removeView(view)
    view.destroy()
}

/** WebView's user agent without the "; wv" and "Version/4.0" marks that tell sites it is an in-app browser. */
internal fun chromeUserAgent(webViewAgent: String): String =
    webViewAgent.replace("; wv)", ")").replace(" Version/4.0", "")
