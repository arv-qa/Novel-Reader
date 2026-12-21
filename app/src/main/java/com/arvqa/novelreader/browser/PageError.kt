package com.arvqa.novelreader.browser

import android.net.http.SslError
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.net.URI

/**
 * Why the top-level page failed to load, in words a reader can act on. [detail] is the
 * technical reason, for a bug report. [fromSite] means the site answered with an error
 * page of its own, which is still loaded underneath. [offerSearch] suggests searching the
 * web for the address, for one that may be mistyped.
 */
data class PageError(
    val url: String,
    val title: String,
    val message: String,
    val detail: String,
    val fromSite: Boolean = false,
    val offerSearch: Boolean = false,
)

/** A failure before the site answered: no connection, no such site, a timeout. */
internal fun networkError(url: String, code: Int, description: String): PageError {
    val host = hostOf(url)
    fun error(title: String, message: String, offerSearch: Boolean = false) =
        PageError(url, title, message, description.ifEmpty { "Error $code" }, offerSearch = offerSearch)
    return when {
        "ERR_INTERNET_DISCONNECTED" in description -> error(
            "You're offline",
            "Check that Wi-Fi or mobile data is on, or turn off airplane mode, then try again.",
        )
        code == WebViewClient.ERROR_HOST_LOOKUP -> error(
            "Can't find this site",
            "No site called $host could be found. Check the address for typos, such as a missing letter " +
                "or the wrong ending (.com, .net, .org). If the address is right, the site may have moved " +
                "or shut down, or your network may be blocking it.",
            offerSearch = true,
        )
        code == WebViewClient.ERROR_TIMEOUT -> error(
            "The site took too long to answer",
            "$host may be busy or down, or your connection may be slow. Wait a moment and try again.",
        )
        code == WebViewClient.ERROR_CONNECT -> error(
            "Couldn't connect to the site",
            "$host refused the connection or couldn't be reached. The site may be down, or your network " +
                "may be blocking it. Try again later, or try another network.",
        )
        code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> error(
            "Couldn't connect securely",
            "$host and this phone couldn't agree on a secure connection. Check that the phone's date and " +
                "time are right, then try again.",
        )
        code == WebViewClient.ERROR_REDIRECT_LOOP -> error(
            "This page keeps redirecting",
            "$host keeps sending the page back and forth, so it never loads. Try again later, or open the " +
                "site's home page instead.",
        )
        code == WebViewClient.ERROR_TOO_MANY_REQUESTS -> error(
            "Too many requests",
            "$host is getting too many requests from this phone. Wait a minute, then try again.",
        )
        code == WebViewClient.ERROR_BAD_URL || code == WebViewClient.ERROR_UNSUPPORTED_SCHEME -> error(
            "This address isn't valid",
            "NovelReader can only open web addresses that start with http:// or https://. Check the address " +
                "and try again.",
            offerSearch = true,
        )
        else -> error(
            "This page couldn't load",
            "Something went wrong while loading the page from $host. Check your connection and try again.",
        )
    }
}

/** The site answered, but with an error status such as 404. */
internal fun httpError(url: String, status: Int, reason: String): PageError {
    val host = hostOf(url)
    val (title, message) = when (status) {
        404, 410 -> "Page not found" to
            "$host is up, but this page isn't there. The chapter may have moved or been removed, or the link " +
            "may be wrong. Try the site's home page and find the novel from there."
        401, 403 -> "Access denied" to
            "$host won't show this page. It may need you to sign in, or it may block this region or app. " +
            "Try showing the site's own page for more."
        429 -> "Too many requests" to
            "$host is getting too many requests from this phone. Wait a minute, then try again."
        in 500..599 -> "The site has a problem" to
            "$host had an error of its own and couldn't show this page. It's not your connection. " +
            "Try again in a few minutes."
        else -> "This page couldn't load" to
            "$host couldn't show this page. Try again, or show the site's own page for more."
    }
    return PageError(url, title, message, "HTTP $status ${reason.trim()}".trim(), fromSite = true)
}

/** The site's security certificate failed, so the page was not loaded. */
internal fun sslError(url: String, primaryError: Int): PageError {
    val host = hostOf(url)
    val why = when (primaryError) {
        SslError.SSL_EXPIRED -> "its security certificate has expired"
        SslError.SSL_NOTYETVALID -> "its security certificate isn't valid yet"
        SslError.SSL_IDMISMATCH -> "its security certificate belongs to a different site"
        SslError.SSL_UNTRUSTED -> "its security certificate isn't from a trusted issuer"
        SslError.SSL_DATE_INVALID -> "its security certificate has an invalid date"
        else -> "its security certificate isn't valid"
    }
    return PageError(
        url,
        "This connection isn't secure",
        "NovelReader stopped loading $host because $why. Someone could be trying to read or change what " +
            "you see. If the phone's date and time are wrong, fix them and try again.",
        "SSL error $primaryError",
    )
}

/** java.net.URI rather than android.net.Uri, so the messages can be unit tested. */
private fun uriOf(url: String) = runCatching { URI(url) }.getOrNull()

internal fun hostOf(url: String) = uriOf(url)?.host?.removePrefix("www.")?.ifEmpty { null } ?: "The site"

/** The site's home page, or null when [url] already is one. */
internal fun siteHome(url: String): String? {
    val uri = uriOf(url) ?: return null
    val host = uri.host ?: return null
    if (uri.path.orEmpty().trim('/').isEmpty() && uri.query == null) return null
    return "${uri.scheme}://$host/"
}

/** Covers the page area when the top-level page fails, with what went wrong and what to try. */
@Composable
fun ErrorPage(
    error: PageError,
    canGoBack: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onSearch: (String) -> Unit,
    onShowSitePage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(error.title, style = MaterialTheme.typography.headlineSmall)
            Text(error.message, style = MaterialTheme.typography.bodyLarge)
            Text(
                "${error.url}\n${error.detail}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
            if (error.offerSearch) {
                val query = uriOf(error.url)?.host ?: error.url
                OutlinedButton(onClick = { onSearch(query) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Search the web for $query")
                }
            }
            siteHome(error.url)?.let { home ->
                if (!error.offerSearch) {
                    OutlinedButton(onClick = { onOpen(home) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Open the site's home page")
                    }
                }
            }
            if (canGoBack) {
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Go back") }
            }
            if (error.fromSite) {
                TextButton(onClick = onShowSitePage, modifier = Modifier.fillMaxWidth()) { Text("Show the site's own page") }
            }
        }
    }
}
