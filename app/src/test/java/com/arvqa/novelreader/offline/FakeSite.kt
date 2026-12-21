package com.arvqa.novelreader.offline

/** A made-up novel site for tests: pages by address, loaded in place of the hidden WebView. */
class FakeSite {
    val pages = HashMap<String, Page>()
    val loads = ArrayList<String>()

    val load: (String) -> Page = { url ->
        loads += url
        pages[url] ?: Page(url, "<html><title>Not found</title><body>Nothing here</body></html>", status = 404)
    }

    val fetcher = ChapterFetcher(load) { null }

    fun put(url: String, html: String, status: Int = 200) {
        pages[url] = Page(url, html, status)
    }

    /** A chapter page with enough text to read as a chapter, and [extra] at the end of its body. */
    fun chapter(url: String, title: String, extra: String = "") = put(url, chapterHtml(title, extra))

    companion object {
        const val SITE = "https://novels.example"

        fun chapterUrl(n: Int) = "$SITE/lantern/chapter-$n"

        fun chapterHtml(title: String, extra: String = "", text: String = "The lanterns thinned as Eli walked on.") =
            "<html><head><title>$title</title></head><body><h1>$title</h1><div class='text'>" +
                (1..6).joinToString("") { "<p>Paragraph $it of $title. ${"$text ".repeat(3)}</p>" } +
                "</div>$extra</body></html>"

        /** An index page linking chapters [numbers], with [extra] after the list. */
        fun indexHtml(numbers: Iterable<Int>, extra: String = "") =
            "<html><body><nav><a href='/'>Home</a> <a href='/about'>About us</a></nav><h1>The Lantern Archive</h1><ul>" +
                numbers.joinToString("") { "<li><a href='/lantern/chapter-$it'>Chapter $it</a></li>" } +
                "</ul>$extra<footer><a href='/privacy'>Privacy</a></footer></body></html>"
    }
}
