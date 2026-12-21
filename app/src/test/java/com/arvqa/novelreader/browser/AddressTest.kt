package com.arvqa.novelreader.browser

import com.arvqa.novelreader.settings.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class AddressTest {

    @Test
    fun addressesOpenAsTyped() {
        assertEquals("https://lantern.blogspot.com", toUrl(" lantern.blogspot.com ", SearchEngine.Google))
        assertEquals("https://novels.example/read?id=7", toUrl("novels.example/read?id=7", SearchEngine.Google))
        assertEquals("http://novels.example", toUrl("http://novels.example", SearchEngine.Bing))
    }

    @Test
    fun wordsAreSearchedWithTheChosenEngine() {
        assertEquals("https://www.google.com/search?q=lantern+novel", toUrl("lantern novel", SearchEngine.Google))
        assertEquals("https://duckduckgo.com/?q=lantern", toUrl("lantern", SearchEngine.DuckDuckGo))
        assertEquals("https://www.bing.com/search?q=chapter+1.5+%26+more", toUrl("chapter 1.5 & more", SearchEngine.Bing))
        assertEquals("https://www.google.com/search?q=.net", toUrl(".net", SearchEngine.Google))
    }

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
