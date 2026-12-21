package com.arvqa.novelreader.offline

import java.util.Locale

/** What a feasibility check concluded, in a sentence. */
fun outcomeText(outcome: Outcome): String = when (outcome) {
    Outcome.Supported -> "This novel looks downloadable. Every chapter that was tried could be read."
    Outcome.Partial -> "Some of this novel may not download."
    Outcome.Unsupported -> "This novel can't be downloaded from this page."
    Outcome.Inconclusive -> "The check couldn't finish. Try again later."
}

/**
 * What a feasibility check found, a fact per line. Chapters found, chapters tested and
 * chapters not tested are counted apart, so a found chapter never reads as one that works.
 */
fun reportLines(report: Report): List<String> = buildList {
    report.problem?.let { add("The page couldn't be read: ${errorText(it)}.") }
    if (report.problem == null && report.discovered == 0) {
        add("No chapter list was found on this page. Open the novel's page that lists its chapters, then check again.")
    }
    if (report.discovered > 0) {
        add("${report.discovered} chapters found on ${report.pages} list ${if (report.pages == 1) "page" else "pages"}.")
        if (report.inferred > 0) {
            add(
                "The page shows ${report.discovered - report.inferred} of them. The other ${report.inferred} are worked out from the chapter " +
                    "numbering and the page's count of chapters.",
            )
        }
        add("${report.samples.size} tested: ${report.passed} read, ${report.failed} failed.")
        add("${report.untested} not tested. Each one is checked when it downloads.")
    }
    when (report.stop) {
        IndexStop.PageLimit -> add("The list is longer than $MAX_INDEX_PAGES pages, so only the first $MAX_INDEX_PAGES were read.")
        IndexStop.TimeLimit -> add("Reading the list took too long, so it may be incomplete.")
        IndexStop.Loop -> add("The list's pages lead back to each other, so it may be incomplete.")
        IndexStop.PageFailed -> add("One of the list's pages didn't load, so the list may be incomplete.")
        null -> {}
    }
    if (report.offSite > 0) add("${report.offSite} chapters are on another site and are left out.")
    report.samples.filter { it.error != null }.forEach { add("${it.title}: ${errorText(it.error!!)}.") }
    report.estimate(report.discovered)?.let { add("All chapters would take about ${megabytes(it.first)} to ${megabytes(it.last)}.") }
}

/** Why a chapter or page failed, as the end of a sentence. */
fun errorText(error: ChapterError): String = when (error) {
    ChapterError.Network -> "no connection, or the site didn't answer"
    ChapterError.Server -> "the site had an error"
    ChapterError.RateLimited -> "the site says it is getting too many requests"
    ChapterError.NotFound -> "the page doesn't exist"
    ChapterError.Forbidden -> "the site refused the page"
    ChapterError.SignIn -> "the site asks you to sign in"
    ChapterError.Captcha -> "the site asks to check that you are human"
    ChapterError.OffSite -> "the page led to another site"
    ChapterError.WrongChapter -> "the page showed a different chapter"
    ChapterError.NoText -> "no chapter text was found"
    ChapterError.Short -> "too little text for a chapter"
    ChapterError.MissingFile -> "the saved file is missing"
    ChapterError.Corrupted -> "the saved file is damaged"
}

internal fun megabytes(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

/** What stopped a download, and what the reader can do about it. [reason] is a [PauseReason]'s name. */
fun pauseText(reason: String?): String = when (reason?.let { name -> PauseReason.entries.find { it.name == name } }) {
    PauseReason.SignIn -> "The site asks you to sign in. Sign in on the site in the browser, then resume."
    PauseReason.Captcha -> "The site asks to check that you are human. Open a chapter in the browser, pass the check, then resume."
    PauseReason.Forbidden -> "The site refused the page. Open a chapter in the browser to see why, then resume."
    PauseReason.RateLimited -> "The site says it is getting too many requests. Resume later."
    PauseReason.Network -> "No connection. Resume when you are back online."
    PauseReason.Storage -> "The phone is almost out of storage. Free some space, then resume."
    PauseReason.Failures -> "Several chapters in a row failed. Check the site in the browser, then resume."
    PauseReason.TimeLimit -> "Android stops background downloads after six hours a day. Open the app and resume."
    PauseReason.Wifi -> "The phone isn't on Wi-Fi. Connect to Wi-Fi, or turn off Wi-Fi only, then resume."
    null -> ""
}
