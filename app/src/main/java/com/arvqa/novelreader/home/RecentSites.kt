package com.arvqa.novelreader.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.URI

/**
 * The last page visited on each of the most recent sites, newest first, with each site's
 * favicon saved as a PNG named after its [siteKey].
 */
class RecentSites(context: Context) {
    private val prefs = context.getSharedPreferences("recent_sites", Context.MODE_PRIVATE)
    private val iconDir = File(context.filesDir, "site-icons")

    var urls by mutableStateOf(prefs.getString(KEY, "").orEmpty().lines().filter { it.isNotEmpty() })
        private set

    /** Goes up each time an icon is saved, so the home screen reads the icons again. */
    var iconVersion by mutableIntStateOf(0)
        private set

    fun visited(url: String) {
        val next = withVisit(urls, url)
        if (next == urls) return
        (urls.mapNotNull(::siteKey) - next.mapNotNull(::siteKey).toSet()).forEach { File(iconDir, "$it.png").delete() }
        urls = next
        prefs.edit().putString(KEY, next.joinToString("\n")).apply()
    }

    /** Takes [url]'s site off the list and deletes its icon. */
    fun remove(url: String) {
        siteKey(url)?.let { File(iconDir, "$it.png").delete() }
        urls = urls - url
        prefs.edit().putString(KEY, urls.joinToString("\n")).apply()
    }

    fun saveIcon(url: String, icon: Bitmap) {
        val key = siteKey(url) ?: return
        if (urls.none { siteKey(it) == key }) return
        iconDir.mkdirs()
        File(iconDir, "$key.png").outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
        iconVersion++
    }

    fun icon(url: String): Bitmap? = siteKey(url)?.let { BitmapFactory.decodeFile(File(iconDir, "$it.png").path) }

    private companion object {
        const val KEY = "urls"
    }
}

const val MAX_RECENT_SITES = 8

/** A web page's site: its host in lower case without "www.", or null for a non-web address. */
internal fun siteKey(url: String): String? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "http" && uri.scheme != "https") return null
    return uri.host?.lowercase()?.removePrefix("www.")
}

/** [urls] with [url] first, replacing the earlier page of its site, kept to [MAX_RECENT_SITES]. */
internal fun withVisit(urls: List<String>, url: String): List<String> {
    val key = siteKey(url) ?: return urls
    return (listOf(url) + urls.filter { siteKey(it) != key }).take(MAX_RECENT_SITES)
}
