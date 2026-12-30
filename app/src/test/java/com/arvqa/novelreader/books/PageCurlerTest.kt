package com.arvqa.novelreader.books

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Copies nothing, at once. */
@Implements(PixelCopy::class)
class NoCopy {
    companion object {
        @JvmStatic
        @Implementation
        fun request(window: Window, area: Rect?, picture: Bitmap, listener: PixelCopy.OnPixelCopyFinishedListener, handler: Handler) = listener.onPixelCopyFinished(PixelCopy.SUCCESS)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, shadows = [NoCopy::class])
class PageCurlerTest {
    private var page = 0

    /** Runs [use] with a curler and a way to let the time of some frames pass. */
    private fun turning(use: suspend (PageCurler, pass: suspend (frames: Int) -> Unit) -> Unit) = runBlocking {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = View(activity).apply { layout(0, 0, 100, 200) }
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(coroutineContext + clock + Job())
        var now = 0L
        use(PageCurler(scope, activity.window, { view }, { forward -> if (forward) page++ else page-- }, { false })) { frames ->
            repeat(frames) {
                Snapshot.sendApplyNotifications()
                delay(16)
                now += 16_000_000
                clock.sendFrame(now)
            }
        }
        scope.cancel()
    }

    @Test
    fun quickTapsEachTurnAPage() = turning { curler, pass ->
        repeat(6) {
            assertTrue(curler.start(forward = true, toLeft = true))
            curler.release(over = true)
            pass(9)
        }
        pass(60)
        assertEquals(6, page)
        assertNull(curler.curl)
    }

    @Test
    fun aPageLetGoEarlyFallsBack() = turning { curler, pass ->
        curler.start(forward = true, toLeft = true, slide = true)
        curler.drag(0.2f)
        pass(5)
        assertEquals(0.2f, curler.curl!!.progress.value, 0.001f)
        // A second finger doesn't turn the page that the first one holds.
        assertFalse(curler.start(forward = true, toLeft = true))
        curler.release(over = false)
        pass(60)
        assertEquals(0, page)
        assertNull(curler.curl)
    }

    @Test
    fun aTurnTakesAboutThreeTenthsOfASecond() = turning { curler, pass ->
        curler.start(forward = true, toLeft = true)
        curler.release(over = true)
        pass(12)
        assertNotNull(curler.curl)
        pass(14)
        assertNull(curler.curl)
    }
}
