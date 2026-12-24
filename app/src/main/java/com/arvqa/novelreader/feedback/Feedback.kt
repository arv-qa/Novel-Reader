package com.arvqa.novelreader.feedback

import java.net.URLEncoder

private const val NEW_ISSUE = "https://github.com/arv-qa/Novel-Reader/issues/new"

/** GitHub refuses much longer new-issue links, so the log keeps only its newest lines that fit. */
internal const val MAX_URL_LENGTH = 7500

/**
 * GitHub's new-issue form with the details filled in. The reader signs in to GitHub
 * there and attaches screenshots with the form's own file picker. [log] is this session's
 * [SessionLog], folded away at the end; a link can't carry a file, so it goes in the text.
 * [pageUrl] goes without its query, which can hold a sign-in or a search, as issues are
 * public; it is empty for an incognito page. A bad-extraction report gives its own [title] and [details], the page's outline.
 */
fun feedbackUrl(
    appVersion: String,
    androidVersion: String,
    device: String,
    pageUrl: String,
    log: List<String>,
    title: String = "Feedback: ",
    details: String? = null,
): String {
    val form = """
        |**What happened, or what would you like?**
        |
        |
        |**Screenshots** (tap below to attach)
        |
        |
        |---
        |App $appVersion · Android $androidVersion · $device
        |Page: ${pageUrl.substringBefore('#').substringBefore('?').ifEmpty { "none" }}
    """.trimMargin() + details?.let { "\n\n```\n$it\n```" }.orEmpty()
    var lines = log
    while (true) {
        val body = if (lines.isEmpty()) form else form + "\n\n<details><summary>Session log</summary>\n\n```\n" +
            lines.joinToString("\n") + "\n```\n</details>"
        val url = "$NEW_ISSUE?title=${encode(title)}&body=${encode(body)}"
        if (url.length <= MAX_URL_LENGTH || lines.isEmpty()) return url
        lines = lines.drop(maxOf(1, lines.size / 10))
    }
}

private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
