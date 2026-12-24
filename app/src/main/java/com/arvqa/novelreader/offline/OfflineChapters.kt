package com.arvqa.novelreader.offline

import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.security.MessageDigest

/** A chapter saved for reading offline, as the Library lists it. */
data class SavedChapter(val url: String, val novelTitle: String?, val chapterTitle: String?, val savedAt: Long)

/**
 * Chapters the reader saved to read offline, one text file each in the folder that
 * [find] gives, named by a hash
 * of the chapter's normalized address. Nothing is saved unless the reader asks. The
 * methods read and write files, so call them off the main thread.
 */
class OfflineChapters(find: () -> File) {
    private val dir by lazy(find)
    private val list = MutableStateFlow<List<SavedChapter>>(emptyList())

    /** The saved chapters, newest first, once [load] has read them. */
    val saved: StateFlow<List<SavedChapter>> = list

    fun load() {
        list.value = dir.listFiles().orEmpty()
            .mapNotNull { file -> runCatching { decodeChapter(file.readText()) }.getOrNull()?.let { (chapter, at) -> saved(chapter, at) } }
            .sortedByDescending { it.savedAt }
    }

    fun isSaved(url: String): Boolean = list.value.any { normalizeUrl(it.url) == normalizeUrl(url) }

    fun save(chapter: Chapter, now: Long = System.currentTimeMillis()) {
        dir.mkdirs()
        fileFor(chapter.url).writeText(encodeChapter(chapter, now))
        list.value = listOf(saved(chapter, now)) + list.value.filter { normalizeUrl(it.url) != normalizeUrl(chapter.url) }
    }

    fun get(url: String): Chapter? =
        fileFor(url).takeIf { it.exists() }?.let { runCatching { decodeChapter(it.readText()) }.getOrNull()?.first }

    fun remove(urls: Collection<String>) {
        urls.forEach { fileFor(it).delete() }
        val removed = urls.map(::normalizeUrl).toSet()
        list.value = list.value.filter { normalizeUrl(it.url) !in removed }
    }

    private fun saved(chapter: Chapter, at: Long) = SavedChapter(chapter.url, chapter.novelTitle, chapter.chapterTitle, at)

    private fun fileFor(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(normalizeUrl(url).toByteArray())
        return File(dir, hash.joinToString("") { "%02x".format(it) } + ".txt")
    }
}

/*
 * A saved chapter is lines: a format version, the address, novel title, chapter title,
 * previous and next addresses, the time saved, then one line per block, "P " for a
 * paragraph and "H " for a heading. The extractor leaves no line breaks in any of them,
 * and an empty line stands for a missing title or address.
 */
private const val FORMAT = "novelreader-chapter 1"

internal fun encodeChapter(chapter: Chapter, savedAt: Long): String {
    val header = listOf(
        FORMAT, chapter.url, chapter.novelTitle.orEmpty(), chapter.chapterTitle.orEmpty(),
        chapter.prevUrl.orEmpty(), chapter.nextUrl.orEmpty(), savedAt.toString(),
    )
    val blocks = chapter.blocks.map {
        when (it) {
            is ReaderBlock.Paragraph -> "P " + oneLine(it.text)
            is ReaderBlock.Heading -> "H " + oneLine(it.text)
        }
    }
    return (header.map(::oneLine) + blocks).joinToString("\n")
}

/** The chapter and the time it was saved, or null when [text] is not a saved chapter. */
internal fun decodeChapter(text: String): Pair<Chapter, Long>? {
    val lines = text.split('\n')
    if (lines.size < 7 || lines[0] != FORMAT) return null
    val savedAt = lines[6].toLongOrNull() ?: return null
    val blocks = lines.drop(7).mapNotNull {
        when {
            it.startsWith("P ") -> ReaderBlock.Paragraph(it.substring(2))
            it.startsWith("H ") -> ReaderBlock.Heading(it.substring(2))
            else -> null
        }
    }
    val chapter = Chapter(
        url = lines[1],
        novelTitle = lines[2].ifEmpty { null },
        chapterTitle = lines[3].ifEmpty { null },
        blocks = blocks,
        prevUrl = lines[4].ifEmpty { null },
        nextUrl = lines[5].ifEmpty { null },
    )
    return chapter to savedAt
}

private fun oneLine(text: String) = text.replace('\n', ' ').replace('\r', ' ')
