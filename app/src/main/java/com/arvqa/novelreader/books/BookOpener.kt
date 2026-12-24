package com.arvqa.novelreader.books

import android.content.Context
import android.net.Uri
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Manifest
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.asset.ContainerAsset
import org.readium.r2.shared.util.data.Container
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpRequest
import org.readium.r2.shared.util.http.HttpStreamResponse
import org.readium.r2.shared.util.http.HttpTry
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.TransformingContainer
import org.readium.r2.shared.util.resource.map
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.epub.EpubParser

sealed interface OpenResult {
    class Opened(val book: Publication) : OpenResult

    /** The book can't be read. [reason] tells the reader why. */
    class Failed(val reason: String) : OpenResult
}

/**
 * Opens the EPUB at [uri] where it is, without copying it. Its pages are cleaned with
 * [withoutScripts] as they are read, and nothing in it can load from the internet.
 * Close the book when done with it.
 */
suspend fun openBook(context: Context, uri: Uri): OpenResult = withContext(Dispatchers.IO) {
    val url = uri.toAbsoluteUrl() ?: return@withContext OpenResult.Failed("This file can't be opened")
    val asset = AssetRetriever(context.contentResolver, NoInternet).retrieve(url).getOrElse {
        return@withContext OpenResult.Failed(
            if (it is AssetRetriever.RetrieveUrlError.FormatNotSupported) "This isn't an EPUB file" else "This file can't be read",
        )
    }
    if (asset is ContainerAsset && unpackedSize(asset.container) > MAX_UNPACKED_BYTES) {
        asset.close()
        return@withContext OpenResult.Failed("This book is too large")
    }
    val opener = PublicationOpener(EpubParser(NoInternet)) {
        val manifest = manifest
        container = TransformingContainer(container) { href, resource -> cleaned(manifest, href, resource) }
    }
    val book = opener.open(asset, allowUserInteraction = false).getOrElse {
        asset.close()
        return@withContext OpenResult.Failed(
            if (it is PublicationOpener.OpenError.FormatNotSupported) "This isn't an EPUB file" else "This book is damaged and can't be opened",
        )
    }
    if (book.isRestricted || book.readingOrder.isEmpty()) {
        val reason = if (book.isRestricted) "This book is copy-protected, so it can't be opened here" else "This book has no pages"
        book.close()
        return@withContext OpenResult.Failed(reason)
    }
    // Counted here because the page view would otherwise count them on the main thread.
    book.positionsByReadingOrder()
    OpenResult.Opened(book)
}

private suspend fun unpackedSize(files: Container<Resource>): Long =
    files.entries.sumOf { files[it]?.length()?.getOrNull() ?: 0 }

/** [resource] with its scripts removed when it is a page, by its type in the book's [manifest]. */
private fun cleaned(manifest: Manifest, href: Url, resource: Resource): Resource {
    val type = manifest.linkWithHref(href)?.mediaType
    val html = type?.matches(MediaType.HTML) == true || (type == null && href.extension?.value?.lowercase() in setOf("html", "htm"))
    // XML can hold scripts under any XML type. A file of no known type is checked by its content.
    val xml = type != null && type.subtype.contains("xml", ignoreCase = true)
    if (type != null && !html && !xml) return resource
    return resource.map { bytes ->
        Try.success(if (type != null || startsLikeMarkup(bytes)) withoutScripts(bytes, xml = !html) else bytes)
    }
}

/** Whether [bytes] start with "<", after any byte order mark, white space and UTF-16 zero bytes. */
internal fun startsLikeMarkup(bytes: ByteArray): Boolean {
    val skipped = setOf(0x00, 0xEF, 0xBB, 0xBF, 0xFE, 0xFF, 0x20, 0x09, 0x0A, 0x0D)
    return bytes.asSequence().take(1024).map { it.toInt() and 0xFF }.firstOrNull { it !in skipped } == '<'.code
}

/** Readium asks for a way to load the parts a book keeps on the internet. Those stay out. */
private object NoInternet : HttpClient {
    override suspend fun stream(request: HttpRequest): HttpTry<HttpStreamResponse> =
        Try.failure(HttpError.IO(IOException("Books don't load from the internet")))
}
