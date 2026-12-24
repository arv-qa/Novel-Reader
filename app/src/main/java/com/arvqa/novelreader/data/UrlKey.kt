package com.arvqa.novelreader.data

import java.net.URI

/**
 * The key a page's URL is stored under, so one chapter is one row however it was reached:
 * https, lower-case host, no default port, fragment, tracking parameters or Blogger's
 * mobile flag (m=1), and the other query parameters sorted.
 */
fun normalizeUrl(url: String): String {
    val uri = runCatching { URI(url) }.getOrNull() ?: return url
    val host = uri.host?.lowercase() ?: return url
    val port = if (uri.port in listOf(-1, 80, 443)) "" else ":${uri.port}"
    val path = uri.rawPath.orEmpty().ifEmpty { "/" }
    val query = uri.rawQuery.orEmpty().split('&')
        .filter { it.isNotEmpty() && !isTracking(it) }
        .sorted()
        .joinToString("&")
    return "https://$host$port$path" + if (query.isEmpty()) "" else "?$query"
}

/** Whether [url] is a web page's address. */
fun isWebUrl(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

private fun isTracking(param: String): Boolean {
    val name = param.substringBefore('=')
    return name.startsWith("utm_") || name == "fbclid" || name == "ref" || param == "m=1"
}
