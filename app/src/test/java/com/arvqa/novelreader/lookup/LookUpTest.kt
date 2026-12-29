package com.arvqa.novelreader.lookup

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LookUpTest {
    @Test
    fun theTextCannotChangeTheAddress() {
        assertEquals("https://www.google.com/search?q=define%20ephemeral", LookUp.Define.addressFor(" ephemeral\n"))
        assertEquals("https://translate.google.com/?sl=auto&op=translate&text=A%20%26%20B%3Dc%23%20%E6%9C%88", LookUp.Translate.addressFor("A & B=c#\n\n月"))
    }
}
