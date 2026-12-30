package com.arvqa.novelreader.novels

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.core.graphics.scale
import com.arvqa.novelreader.books.connect
import com.arvqa.novelreader.browser.chromeUserAgent
import com.arvqa.novelreader.browser.sameSite
import com.arvqa.novelreader.offline.hostOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Where the cover of novel [id] is kept. [app] is the application, whose files are those of the mode it runs in. */
internal fun novelCover(app: Context, id: Long) = File(app.filesDir, "novel-covers/$id.jpg")

/** Downloads the covers of web novels. */
class NovelCovers(private val app: Context) {
    /** Keeps the first of the pictures at [addresses], from the novel's page at [page], that has a cover's shape as the cover of novel [id], and says whether one had. Blocks, so not on the main thread. */
    fun save(id: Long, addresses: List<String>, page: String): Boolean {
        val cover = addresses.firstNotNullOfOrNull { address -> runCatching { downloadPicture(app, address, page) }.getOrNull()?.let(::coverFrom) } ?: return false
        val to = novelCover(app, id).apply { parentFile?.mkdirs() }
        to.outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return true
    }

    /** The picture in [bytes] at the size the shelf shows it, or null when it is none or wider than high, as banners and logos are. */
    private fun coverFrom(bytes: ByteArray): Bitmap? {
        // Measured first, as a small file can hold a picture too big for memory.
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= options.outWidth) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = Integer.highestOneBit(maxOf(options.outWidth / COVER_WIDTH, options.outHeight / (COVER_WIDTH * 2), 1))
        val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        if (picture.width <= COVER_WIDTH) return picture
        return picture.scale(COVER_WIDTH, picture.height * COVER_WIDTH / picture.width)
    }
}

/** The picture at [address], asked for as the [page] that shows it would: with the site's cookies only when the picture is on the same site. Blocks. */
internal fun downloadPicture(app: Context, address: String, page: String): ByteArray {
    val connection = connect(address, chromeUserAgent(WebSettings.getDefaultUserAgent(app)), page) { if (onSameSite(it, page)) CookieManager.getInstance().getCookie(it) else null }
    try {
        if (connection.responseCode != 200) throw IOException("Status ${connection.responseCode}")
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        connection.inputStream.use { from ->
            var read = from.read(buffer)
            while (read >= 0) {
                bytes.write(buffer, 0, read)
                if (bytes.size() > MAX_PICTURE_BYTES) throw IOException("Too large")
                read = from.read(buffer)
            }
        }
        return bytes.toByteArray()
    } finally {
        connection.disconnect()
    }
}

/** Whether the addresses [a] and [b] are on one site, as img.example.com and www.example.com are. */
internal fun onSameSite(a: String, b: String): Boolean {
    val x = hostOf(a) ?: return false
    val y = hostOf(b) ?: return false
    // In example.co.uk the last two parts are no site of their own.
    fun site(host: String) = host.split('.').let { parts -> parts.takeLast(if (parts.size > 2 && parts[parts.size - 2].length <= 3) 3 else 2) }
    return sameSite(x, y) || site(x) == site(y)
}

private const val COVER_WIDTH = 480
private const val MAX_PICTURE_BYTES = 10 * 1024 * 1024
