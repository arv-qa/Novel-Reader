package com.arvqa.novelreader.extract

sealed interface ExtractionResult {
    data class Success(val chapter: Chapter) : ExtractionResult
    data class LowConfidence(val chapter: Chapter, val reason: String) : ExtractionResult
    data class Failed(val reason: String) : ExtractionResult
}

data class Chapter(
    val url: String,
    val novelTitle: String?,
    val chapterTitle: String?,
    val blocks: List<ReaderBlock>,
    val prevUrl: String?,
    val nextUrl: String?,
)

sealed interface ReaderBlock {
    val text: String

    data class Paragraph(override val text: String) : ReaderBlock
    data class Heading(override val text: String) : ReaderBlock
}
