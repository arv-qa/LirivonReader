package com.arvqa.novelreader.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentTest {

    @Test
    fun userAgentLooksLikeChrome() {
        val webView = "Mozilla/5.0 (Linux; Android 13; SM-M526B Build/TP1A.220624.014; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (Linux; Android 13; SM-M526B Build/TP1A.220624.014) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36",
            chromeUserAgent(webView),
        )
    }

    @Test
    fun desktopUserAgentLooksLikeChromeOnAComputer() {
        val phone = "Mozilla/5.0 (Linux; Android 13; SM-M526B Build/TP1A.220624.014) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Safari/537.36",
            desktopUserAgent(phone),
        )
    }
}
