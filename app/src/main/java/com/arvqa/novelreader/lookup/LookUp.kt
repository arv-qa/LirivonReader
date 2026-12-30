package com.arvqa.novelreader.lookup

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.arvqa.novelreader.R
import com.arvqa.novelreader.browser.chromeUserAgent
import com.arvqa.novelreader.browser.destroyWebView
import com.arvqa.novelreader.data.isWebUrl
import com.arvqa.novelreader.incognito.IncognitoWebView
import com.arvqa.novelreader.incognito.LocalMode

/** What Google can say about selected text. [address] comes before the text. */
enum class LookUp(val title: String, val address: String) {
    Define("Define", "https://www.google.com/search?q=define%20"),

    /** Without a language to translate to, the page takes the one picked in it last, or the phone's. */
    Translate("Translate", "https://translate.google.com/?sl=auto&op=translate&text="),
}

/** A longer address may be refused. */
private const val MAX_TEXT = 1500

private const val TRANSLATE_APP = "com.google.android.apps.translate"

fun LookUp.addressFor(text: String): String = address + Uri.encode(text.trim().replace(Regex("\\s+"), " ").take(MAX_TEXT))

/** Translates [text] in the Google Translate app, which opens a small window over the page. Returns whether the app is there. */
private fun translateInApp(context: Context, text: String): Boolean = try {
    context.startActivity(
        Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").setPackage(TRANSLATE_APP)
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Looks text up over the screen that calls this. */
@Composable
fun rememberLookUp(): (LookUp, String) -> Unit {
    val context = LocalContext.current
    val incognito = LocalMode.current.incognito
    var shown by remember { mutableStateOf<Pair<LookUp, String>?>(null) }
    shown?.let { (lookUp, text) -> LookUpPanel(lookUp, text, onDismiss = { shown = null }) }
    return { lookUp, text ->
        // In incognito mode no other app is told what is read.
        if (lookUp != LookUp.Translate || incognito || !translateInApp(context, text)) shown = lookUp to text
    }
}

/** Google's page about [text], over the lower part of the screen. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LookUpPanel(lookUp: LookUp, text: String, onDismiss: () -> Unit) {
    val incognito = LocalMode.current.incognito
    var loaded by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClickLabel = "Close", onClick = onDismiss).safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
            Surface(Modifier.fillMaxWidth().fillMaxHeight(0.75f).clickable(interactionSource = null, indication = null) {}, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${lookUp.title} with Google", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = onDismiss) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "Close")
                        }
                    }
                    if (loaded < 100) LinearProgressIndicator(progress = { loaded / 100f }, modifier = Modifier.fillMaxWidth())
                    AndroidView(
                        factory = { context ->
                            (if (incognito) IncognitoWebView(context) else WebView(context)).apply {
                                settings.javaScriptEnabled = true
                                // The page keeps the language picked in it here.
                                settings.domStorageEnabled = true
                                settings.allowContentAccess = false
                                settings.userAgentString = chromeUserAgent(settings.userAgentString)
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = !isWebUrl(request.url.toString())

                                    // Without true, Android closes the whole app when it stops the page.
                                    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                        onDismiss()
                                        return true
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView, progress: Int) {
                                        loaded = progress
                                    }
                                }
                                loadUrl(lookUp.addressFor(text))
                            }
                        },
                        onRelease = ::destroyWebView,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}
