package com.arvqa.novelreader.feedback

import java.net.URLEncoder

private const val NEW_ISSUE = "https://github.com/arv-qa/Novel-Reader/issues/new"

/**
 * GitHub's new-issue form with the details filled in. The reader signs in to GitHub
 * there and attaches screenshots with the form's own file picker.
 */
fun feedbackUrl(appVersion: String, androidVersion: String, device: String, pageUrl: String): String {
    val body = """
        |**What happened, or what would you like?**
        |
        |
        |**Screenshots** (tap below to attach)
        |
        |
        |---
        |App $appVersion · Android $androidVersion · $device
        |Page: ${pageUrl.ifEmpty { "none" }}
    """.trimMargin()
    return "$NEW_ISSUE?title=${encode("Feedback: ")}&body=${encode(body)}"
}

private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
