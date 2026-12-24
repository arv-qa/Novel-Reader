package com.arvqa.novelreader.feedback

import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * What the app did, to find out what went wrong. This run's newest lines are kept in memory
 * for a feedback report, and with [keepIn] every line also goes, in more detail, to a file for
 * the day. The file is deleted when the day is over.
 *
 * Feedback goes to a public GitHub issue and the file can be shared, so every line is
 * scrubbed of addresses, emails, secrets and long numbers before it is kept. Never pass page
 * titles or text, or anything done in an incognito tab.
 */
object SessionLog {
    private const val MAX_LINES = 300
    private const val MAX_FILE_BYTES = 5L * 1024 * 1024
    private val buffer = ArrayDeque<String>()

    /** Writes the file, one line after another, so logging never makes the app wait. */
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "log").apply { isDaemon = true } }

    /** Only the [writer] uses it. */
    private var dir: File? = null

    /** Keeps a file for each day in the folder that [find] gives, and deletes those of earlier days. */
    fun keepIn(find: () -> File) {
        writer.execute { dir = find().also { deleteEarlier(it, LocalDate.now()) } }
    }

    /** Keeps [message], and in the file also where [error] came from. */
    fun log(message: String, error: Throwable? = null) {
        val day = LocalDate.now()
        val time = LocalTime.now().truncatedTo(ChronoUnit.MILLIS)
        val text = scrub(message)
        synchronized(buffer) {
            if (buffer.size == MAX_LINES) buffer.removeFirst()
            buffer.addLast("${time.truncatedTo(ChronoUnit.SECONDS)} $text")
        }
        val entry = "$time [${Thread.currentThread().name}] $text\n" + error?.let(::describe).orEmpty()
        writer.execute { write(day, entry) }
    }

    /** Waits a moment for the lines so far to reach the file, as the app is about to close. */
    fun flush() {
        runCatching { writer.submit {}.get(2, TimeUnit.SECONDS) }
    }

    /** This run's lines, oldest first. */
    fun lines(): List<String> = synchronized(buffer) { buffer.toList() }

    private fun write(day: LocalDate, entry: String) {
        val dir = dir ?: return
        val file = File(dir, fileName(day))
        try {
            if (!file.exists()) deleteEarlier(dir, day)
            // Something is repeating itself: start over rather than fill the phone.
            if (file.length() > MAX_FILE_BYTES) file.delete()
            file.appendText(entry)
        } catch (e: IOException) {
            // Storage is full or the folder is gone. The app goes on without the file.
        }
    }

    private fun deleteEarlier(dir: File, today: LocalDate) {
        dir.listFiles().orEmpty().filter { it.name.endsWith(".log") && it.name != fileName(today) }.forEach { it.delete() }
    }

    private fun fileName(day: LocalDate) = "novelreader-$day.log"
}

/** [error] and its causes with their stack traces. Only the messages are scrubbed, so the code's names stay. */
internal fun describe(error: Throwable): String = buildString {
    generateSequence(error) { it.cause }.take(5).forEachIndexed { i, e ->
        append(if (i == 0) "    " else "    Caused by: ").append(e.javaClass.name)
        e.message?.let { append(": ").append(scrub(it)) }
        append('\n')
        e.stackTrace.take(60).forEach { append("        at ").append(it).append('\n') }
    }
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
