package com.arvqa.novelreader.adblock

/** Decides which requests Clean Web blocks and which page elements it hides. Thread-safe. */
interface FilterEngine {
    fun shouldBlock(request: FilterRequest): Boolean

    /** Element-hiding CSS for [pageUrl], or "" if the lists have none for it. */
    fun cosmeticCss(pageUrl: String): String
}

/**
 * A subresource request. [type] is an adblock resource type such as "script",
 * "image", "stylesheet", "font", "sub_frame" or "other".
 */
data class FilterRequest(val url: String, val pageUrl: String, val type: String)
