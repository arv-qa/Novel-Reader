package com.arvqa.novelreader.update

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val RELEASES = "https://api.github.com/repos/arv-qa/Novel-Reader/releases"

class Release(val tag: String, val notes: String, val downloadUrl: String)

/** The latest release and its ETag, or null when it hasn't changed since [etag]. Throws IOException when offline. */
fun latestRelease(etag: String?): Pair<Release, String?>? {
    val connection = open("$RELEASES/latest")
    etag?.let { connection.setRequestProperty("If-None-Match", it) }
    if (connection.responseCode == HttpURLConnection.HTTP_NOT_MODIFIED) return null
    return parse(connection) to connection.getHeaderField("ETag")
}

/** The release for [tag], or null when there is none. Throws IOException when offline. */
fun releaseForTag(tag: String): Release? {
    val connection = open("$RELEASES/tags/$tag")
    if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return null
    return parse(connection)
}

private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
    setRequestProperty("Accept", "application/vnd.github+json")
    connectTimeout = 15_000
    readTimeout = 15_000
}

private fun parse(connection: HttpURLConnection): Release {
    val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
    val assets = json.getJSONArray("assets")
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .firstOrNull { it.getString("name").endsWith(".apk") }
    return Release(
        tag = json.getString("tag_name"),
        notes = json.optString("body"),
        downloadUrl = apk?.getString("browser_download_url") ?: json.getString("html_url"),
    )
}

/** True when [tag] (such as "v1.0.2") is a later version than [current] (such as "1.0.1"). */
fun isNewer(tag: String, current: String): Boolean {
    fun parts(v: String) = v.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    val a = parts(tag)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val diff = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
        if (diff != 0) return diff > 0
    }
    return false
}

/** Release notes as plain text: GitHub's Markdown marks, PR links and the changelog link removed. */
fun plainNotes(markdown: String): String = markdown.lines()
    .filterNot { it.startsWith("**Full Changelog**") }
    .joinToString("\n") { line ->
        line.trimEnd()
            .replace(Regex("""^#+\s*"""), "")
            .replace(Regex("""^\s*[*-]\s+"""), "• ")
            .replace(Regex("""\s+by @\S+ in https://\S+$"""), "")
            .replace("**", "")
    }
    .trim()
