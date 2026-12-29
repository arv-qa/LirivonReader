package com.arvqa.novelreader.incognito

import android.Manifest
import android.content.Intent
import android.os.SystemClock
import android.view.View
import com.arvqa.novelreader.NovelReaderApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Takes incognito mode through the steps Android does. Its screens aren't drawn. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NovelReaderApp::class)
class IncognitoActivityTest {
    @After
    fun lock() {
        Lock.open = false
        Lock.asking = false
    }

    @Test
    fun itStaysOpenUnderItsOwnScreensAndClosesWhenTheReaderLeaves() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val screen = Robolectric.buildActivity(IncognitoActivity::class.java, IncognitoActivity.intent(app, books = false))
        val activity = screen.create().start().resume().get()
        val content = activity.findViewById<View>(android.R.id.content)

        // The lock screen opens over it.
        assertEquals(UnlockActivity::class.java.name, shadowOf(app).nextStartedActivity.component?.className)
        assertEquals(View.INVISIBLE, content.visibility)
        screen.userLeaving().pause().stop()
        assertFalse(activity.isFinishing)

        Lock.open = true
        Lock.openedAt = SystemClock.elapsedRealtime()
        screen.restart().resume()
        assertEquals(View.VISIBLE, content.visibility)

        // Android's own screen for picking a file.
        activity.startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT))
        screen.userLeaving().pause()
        assertFalse(activity.isFinishing)
        screen.resume()

        // The home screen.
        screen.userLeaving()
        assertTrue(activity.isFinishing)
    }
}
