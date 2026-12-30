package com.arvqa.novelreader.books

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntSize
import com.arvqa.novelreader.R
import java.io.IOException
import org.readium.r2.shared.util.resource.Resource

private const val MAX_PICTURE_BYTES = 30L * 1024 * 1024

/** The picture in [file], made smaller while it stays at least [width] wide, or null when it can't be drawn. */
internal suspend fun picture(file: Resource, width: Int): Bitmap? {
    val size = file.length().getOrNull() ?: return null
    if (size > MAX_PICTURE_BYTES) return null
    return pictureIn(file.read().getOrNull() ?: return null, width)
}

/** The picture in [bytes], made smaller while it stays at least [width] wide, or null when it can't be drawn. */
internal fun pictureIn(bytes: ByteArray, width: Int): Bitmap? {
    // Measured first, as a small file can hold a picture too big for memory.
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = Integer.highestOneBit(maxOf(options.outWidth / width, options.outHeight / (width * 2), 1))
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** How large the picture in [file] is, or null when it isn't one. */
internal suspend fun pictureSize(file: Resource): IntSize? {
    fun sizeIn(bytes: ByteArray): IntSize? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return if (options.outWidth > 0 && options.outHeight > 0) IntSize(options.outWidth, options.outHeight) else null
    }
    // The start of the file nearly always says it.
    file.read(0L until 64 * 1024).getOrNull()?.let(::sizeIn)?.let { return it }
    if ((file.length().getOrNull() ?: return null) > MAX_PICTURE_BYTES) return null
    return file.read().getOrNull()?.let(::sizeIn)
}

/** A picture to cut strips from, as webtoons have pictures too tall to draw at once. */
internal class Strips private constructor(private val picture: BitmapRegionDecoder?, private val whole: Bitmap?, private val height: Int) {
    /** The [rows] rows from [top] on, made smaller while they stay at least [width] wide. */
    fun cut(top: Int, rows: Int, width: Int): Bitmap? {
        if (picture != null) {
            val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit(maxOf(picture.width / width, 1)) }
            return picture.decodeRegion(Rect(0, top, picture.width, top + rows), options)
        }
        if (whole == null) return null
        val scale = whole.height / height.toFloat()
        val from = (top * scale).toInt().coerceIn(0, whole.height - 1)
        return Bitmap.createBitmap(whole, 0, from, whole.width, (rows * scale).toInt().coerceIn(1, whole.height - from))
    }

    companion object {
        suspend fun of(file: Resource, width: Int): Strips? {
            val size = pictureSize(file) ?: return null
            if ((file.length().getOrNull() ?: return null) > MAX_PICTURE_BYTES) return null
            val bytes = file.read().getOrNull() ?: return null
            val picture = try {
                @Suppress("DEPRECATION") // Its replacement needs Android 12.
                BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
            } catch (e: IOException) {
                null // Android cuts JPEG, PNG and WebP pictures only.
            }
            return Strips(picture, if (picture == null) picture(file, width) else null, size.height)
        }
    }
}

/** A [picture] from a book on the whole screen, made larger with two fingers. */
@Composable
fun PictureScreen(picture: Bitmap, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    BackHandler(onBack = onClose)
    Box(
        modifier.fillMaxSize().background(Color.Black).clipToBounds().pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 5f)
                val farX = size.width * (scale - 1) / 2
                val farY = size.height * (scale - 1) / 2
                offset = Offset((offset.x + pan.x).coerceIn(-farX, farX), (offset.y + pan.y).coerceIn(-farY, farY))
            }
        },
    ) {
        Image(
            picture.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Close the picture", tint = Color.White)
        }
    }
}
