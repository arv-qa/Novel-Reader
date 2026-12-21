package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.ChapterState
import com.arvqa.novelreader.data.Discovery
import com.arvqa.novelreader.data.OfflineChapter
import com.arvqa.novelreader.data.SampleResult

/** Whether a novel's chapters can be downloaded, as far as a check of a few of them can tell. */
enum class Outcome { Supported, Partial, Unsupported, Inconclusive }

/** A chapter the check tried with the downloader's own [ChapterFetcher]: [error] is null when it passed, [bytes] its saved size. */
data class Sample(val url: String, val title: String, val error: ChapterError?, val bytes: Int)

/**
 * What a feasibility check found. It counts three different things and never mixes them:
 * chapters [discovered] in the list, chapters tested ([samples]), and, later, chapters
 * downloaded. An untested chapter is not known to work; each one is checked as it downloads.
 * [inferred] of the discovered chapters are not links on the page but worked out from its numbering.
 */
data class Report(
    val outcome: Outcome,
    val discovered: Int,
    val offSite: Int,
    val pages: Int,
    val stop: IndexStop?,
    val problem: ChapterError?,
    val duplicates: Int,
    val invalid: Int,
    val samples: List<Sample>,
    val inferred: Int = 0,
) {
    val passed get() = samples.count { it.error == null }
    val failed get() = samples.size - passed
    val untested get() = discovered - samples.size

    /** The least and most storage [chapters] chapters may take, from the smallest and largest sample that passed. */
    fun estimate(chapters: Int): LongRange? {
        val sizes = samples.filter { it.error == null }.map { it.bytes }
        return if (sizes.isEmpty()) null else chapters.toLong() * sizes.min()..chapters.toLong() * sizes.max()
    }

    /** One line of facts, then one tab-separated line per sample. No line holds a tab or line break of its own. */
    fun encode(): String = (
        listOf(listOf(FORMAT, outcome, discovered, offSite, pages, stop ?: "", problem ?: "", duplicates, invalid, inferred).joinToString("\t")) +
            samples.map { listOf(it.url, it.title.replace(SEPARATORS, " "), it.error ?: "", it.bytes).joinToString("\t") }
        ).joinToString("\n")

    companion object {
        private const val FORMAT = "report 1"
        private val SEPARATORS = Regex("[\\t\\n\\r]")

        fun decode(text: String): Report? = runCatching {
            val lines = text.split('\n')
            val facts = lines[0].split('\t')
            if (facts[0] != FORMAT) return null
            Report(
                outcome = Outcome.valueOf(facts[1]),
                discovered = facts[2].toInt(),
                offSite = facts[3].toInt(),
                pages = facts[4].toInt(),
                stop = facts[5].ifEmpty { null }?.let(IndexStop::valueOf),
                problem = facts[6].ifEmpty { null }?.let(ChapterError::valueOf),
                duplicates = facts[7].toInt(),
                invalid = facts[8].toInt(),
                samples = lines.drop(1).map { line ->
                    val (url, title, error, bytes) = line.split('\t')
                    Sample(url, title, error.ifEmpty { null }?.let(ChapterError::valueOf), bytes.toInt())
                },
                // Reports saved before chapters could be worked out from numbering lack this.
                inferred = facts.getOrNull(9)?.toInt() ?: 0,
            )
        }.getOrNull()
    }
}

/** A check's [report] and the chapter list it read. */
class Check(val report: Report, val chapters: List<ChapterLink>)

/**
 * The two-stage check. Stage A reads the chapter list with [discover]. Stage B fetches
 * the first, middle and last chapters and two between them with [fetcher], which is how
 * a download fetches them too, and stops early at a failure that needs the reader.
 */
fun checkFeasibility(indexUrl: String, load: (String) -> Page, fetcher: ChapterFetcher, now: () -> Long = System::currentTimeMillis): Check {
    val found = discover(indexUrl, load, now)
    val onSite = found.chapters.filter { !it.offSite }
    val urls = onSite.mapTo(HashSet()) { it.url }
    val samples = ArrayList<Sample>()
    for (link in samplesOf(onSite)) {
        val sample = when (val fetched = fetcher.fetch(link.url, link.title) { it in urls }) {
            is Fetched.Ok -> Sample(link.url, link.title, null, encodeChapter(fetched.chapter, 0).toByteArray().size)
            is Fetched.Failed -> Sample(link.url, link.title, fetched.error, 0)
        }
        samples += sample
        if (sample.error?.pause == true) break
    }
    val errors = samples.mapNotNull { it.error }
    val outcome = when {
        found.problem?.retry == true -> Outcome.Inconclusive
        found.problem != null || onSite.isEmpty() -> Outcome.Unsupported
        errors.any { it.pause } -> Outcome.Unsupported
        errors.any { it.retry } -> Outcome.Inconclusive
        errors.size == samples.size -> Outcome.Unsupported
        errors.isNotEmpty() || found.stop != null || found.chapters.size > onSite.size -> Outcome.Partial
        else -> Outcome.Supported
    }
    val report = Report(
        outcome, onSite.size, found.chapters.size - onSite.size, found.pages, found.stop, found.problem, found.duplicates, found.invalid, samples, found.inferred,
    )
    return Check(report, found.chapters)
}

/** The first, middle and last of [chapters] and the two at the quarter points; all of them when there are five or fewer. */
internal fun samplesOf(chapters: List<ChapterLink>): List<ChapterLink> {
    val last = chapters.lastIndex
    if (chapters.isEmpty()) return emptyList()
    return listOf(0, last / 2, last, last / 4, last - last / 4).distinct().map { chapters[it] }
}

/**
 * The rows for a novel after a check: [existing] rows keep everything a download gave
 * them and take the list's order, titles and this check's sample results; chapters new
 * to the list are added, not yet chosen for download. Rows no longer in the list are left alone.
 */
fun mergeChapters(novelId: Long, existing: List<OfflineChapter>, check: Check): List<OfflineChapter> {
    val rows = existing.associateBy { it.url }
    val samples = check.report.samples.associateBy { it.url }
    return check.chapters.mapIndexed { order, link ->
        val sample = samples[link.url]
        (rows[link.url] ?: OfflineChapter(novelId = novelId, url = link.url, listOrder = order, title = link.title, state = ChapterState.Skipped)).copy(
            listOrder = order,
            title = link.title,
            discovery = if (link.offSite) Discovery.Excluded else Discovery.Discovered,
            sample = when {
                sample == null -> SampleResult.NotTested
                sample.error == null -> SampleResult.Passed
                else -> SampleResult.Failed
            },
        )
    }
}
