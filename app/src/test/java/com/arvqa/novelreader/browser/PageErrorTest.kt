package com.arvqa.novelreader.browser

import android.net.http.SslError
import android.webkit.WebViewClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageErrorTest {

    @Test
    fun mistypedSiteSuggestsCheckingTheAddressAndSearching() {
        val error = networkError("https://www.novelsite.cmo/ch/1", WebViewClient.ERROR_HOST_LOOKUP, "net::ERR_NAME_NOT_RESOLVED")
        assertEquals("Can't find this site", error.title)
        assertTrue("novelsite.cmo" in error.message)
        assertTrue(error.offerSearch)
        assertFalse(error.fromSite)
        assertEquals("net::ERR_NAME_NOT_RESOLVED", error.detail)
    }

    @Test
    fun noInternetSaysOfflineRatherThanSiteMissing() {
        val error = networkError("https://novels.example/", WebViewClient.ERROR_HOST_LOOKUP, "net::ERR_INTERNET_DISCONNECTED")
        assertEquals("You're offline", error.title)
        assertFalse(error.offerSearch)
    }

    @Test
    fun unknownCodesStillExplain() {
        val error = networkError("https://novels.example/", WebViewClient.ERROR_UNKNOWN, "")
        assertEquals("This page couldn't load", error.title)
        assertEquals("Error ${WebViewClient.ERROR_UNKNOWN}", error.detail)
    }

    @Test
    fun httpErrorsKeepTheSitePageAvailable() {
        val missing = httpError("https://novels.example/book/9", 404, "Not Found")
        assertEquals("Page not found", missing.title)
        assertEquals("HTTP 404 Not Found", missing.detail)
        assertTrue(missing.fromSite)
        assertEquals("The site has a problem", httpError("https://novels.example/", 502, "").title)
        assertEquals("HTTP 502", httpError("https://novels.example/", 502, "").detail)
    }

    @Test
    fun badCertificateSaysWhy() {
        val error = sslError("https://novels.example/", SslError.SSL_EXPIRED)
        assertEquals("This connection isn't secure", error.title)
        assertTrue("expired" in error.message)
    }

    @Test
    fun homePageOfferedOnlyAwayFromIt() {
        assertEquals("https://novels.example/", siteHome("https://novels.example/book/9"))
        assertNull(siteHome("https://novels.example/"))
        assertNull(siteHome("not a url"))
        assertEquals("The site", hostOf("not a url"))
    }
}
