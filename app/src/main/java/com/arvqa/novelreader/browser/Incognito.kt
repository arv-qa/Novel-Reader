package com.arvqa.novelreader.browser

import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * The WebView profile that incognito tabs share, with cookies and storage apart from the
 * normal tabs'. They are cleared when the last incognito tab closes.
 */
internal object Incognito {
    private const val PROFILE = "incognito"
    private var leftoversDeleted = false

    /** Needs a WebView with profiles, which Android 10 phones get from Play Store updates. */
    val supported: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    /** Gives [view] the incognito profile. Call before anything else is done with it. */
    fun use(view: WebView) {
        // Incognito tabs are only offered where this holds.
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        if (!leftoversDeleted) {
            leftoversDeleted = true
            // Deletes what a run that was closed with incognito tabs open left behind, which
            // can only be done before this run loads the profile.
            runCatching { ProfileStore.getInstance().deleteProfile(PROFILE) }
        }
        WebViewCompat.setProfile(view, PROFILE)
    }

    fun clear() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        val profile = ProfileStore.getInstance().getProfile(PROFILE) ?: return
        profile.cookieManager.removeAllCookies(null)
        profile.webStorage.deleteAllData()
    }
}
