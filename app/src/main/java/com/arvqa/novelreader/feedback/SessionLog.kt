package com.arvqa.novelreader.feedback

import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * What happened in this run of the app, for a feedback report. It lives only in memory,
 * so it is gone when the app's process ends, and nothing writes it to disk or logcat.
 * Feedback goes to a public GitHub issue, so every line is scrubbed of addresses,
 * emails, secrets and long numbers before it is kept. Never pass page titles or text.
 */
object SessionLog {
    private const val MAX_LINES = 300
    private val buffer = ArrayDeque<String>()

    fun log(message: String) {
        val line = "${LocalTime.now().truncatedTo(ChronoUnit.SECONDS)} ${scrub(message)}"
        synchronized(buffer) {
            if (buffer.size == MAX_LINES) buffer.removeFirst()
            buffer.addLast(line)
        }
    }

    /** This run's lines, oldest first. */
    fun lines(): List<String> = synchronized(buffer) { buffer.toList() }
}

private val SCRUBBERS = listOf(
    // Addresses, with or without a scheme, so no site or page a reader visits is named.
    Regex("""\b[a-z][a-z0-9+.-]*://\S+""", RegexOption.IGNORE_CASE) to "[url]",
    Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+""") to "[email]",
    // A secret given by name: password=..., token: ..., Bearer ...
    Regex("""\b(pass(word|wd)?|pwd|secret|token|api[_-]?key|key|cookie|session\w*)\s*[:=]\s*\S+""", RegexOption.IGNORE_CASE) to "$1=[redacted]",
    Regex("""\bbearer\s+\S+""", RegexOption.IGNORE_CASE) to "Bearer [redacted]",
    // Bare hosts (example.com/page). Lower case only, so Kotlin names like Result.Success stay.
    Regex("""\b([a-z0-9-]+\.)+[a-z]{2,}\b\S*""") to "[url]",
    // Long unbroken runs with a digit, like keys, hashes or tokens (not ERR_NAME_NOT_RESOLVED).
    Regex("""\b(?=[A-Za-z0-9_\-+/=]*\d)[A-Za-z0-9_\-+/=]{24,}\b""") to "[redacted]",
    // Phone, card and account numbers.
    Regex("""\+?\d[\d -]{6,}\d""") to "[number]",
)

/** [text] with anything that could name the reader, a site, or a secret replaced. */
internal fun scrub(text: String): String =
    SCRUBBERS.fold(text) { acc, (pattern, replacement) -> pattern.replace(acc, replacement) }
