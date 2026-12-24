package com.arvqa.novelreader.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.arvqa.novelreader.books.BookSort
import com.arvqa.novelreader.books.BookStyle
import com.arvqa.novelreader.browser.BrowseMode
import com.arvqa.novelreader.home.siteKey
import org.json.JSONObject

enum class ReaderFont(val label: String, val family: FontFamily) {
    Serif("Serif", FontFamily.Serif),
    Sans("Sans serif", FontFamily.SansSerif),
    Mono("Monospace", FontFamily.Monospace),
}

/** Reader colours. Sepia is the mockup's. */
enum class ReaderTheme(val label: String, val paper: Color, val ink: Color, val muted: Color, val accent: Color) {
    Sepia("Sepia", Color(0xFFF7EEDF), Color(0xFF3B2F25), Color(0xFFE9DCC6), Color(0xFF5E7B57)),
    Dark("Dark", Color(0xFF1F1F1F), Color(0xFFD8D4CC), Color(0xFF3A3A3A), Color(0xFF5E7B57)),
    Black("Black", Color(0xFF000000), Color(0xFFB8B4AC), Color(0xFF262626), Color(0xFF4A6345)),
}

/** Where words typed in the address bar are searched. Google is the default. */
enum class SearchEngine(val label: String, val searchUrl: String) {
    Google("Google", "https://www.google.com/search?q="),
    DuckDuckGo("DuckDuckGo", "https://duckduckgo.com/?q="),
    Bing("Bing", "https://www.bing.com/search?q="),
}

/** How a book's pages turn. */
enum class PageTurn { Slide, Curl, None }

val FONT_SIZES = 14..28 step 2
val LINE_SPACINGS = listOf(1.3f, 1.6f, 1.9f)

/** Reader settings and the mode remembered for each site, kept in SharedPreferences. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private var fontState by mutableStateOf(enumOr(prefs.getString(FONT, null), ReaderFont.Serif))
    var font: ReaderFont
        get() = fontState
        set(value) {
            fontState = value
            prefs.edit().putString(FONT, value.name).apply()
        }

    private var fontSizeState by mutableIntStateOf(prefs.getInt(FONT_SIZE, 18))
    var fontSizeSp: Int
        get() = fontSizeState
        set(value) {
            fontSizeState = value.coerceIn(FONT_SIZES.first, FONT_SIZES.last)
            prefs.edit().putInt(FONT_SIZE, fontSizeState).apply()
        }

    private var lineSpacingState by mutableFloatStateOf(prefs.getFloat(LINE_SPACING, 1.6f))
    var lineSpacing: Float
        get() = lineSpacingState
        set(value) {
            lineSpacingState = value
            prefs.edit().putFloat(LINE_SPACING, value).apply()
        }

    private var themeState by mutableStateOf(enumOr(prefs.getString(THEME, null), ReaderTheme.Sepia))
    var theme: ReaderTheme
        get() = themeState
        set(value) {
            themeState = value
            prefs.edit().putString(THEME, value.name).apply()
        }

    private var pageTurningState by mutableStateOf(prefs.getBoolean(PAGE_TURNING, true))

    /** Taps on the left or right third, and the volume keys, turn the page. */
    var pageTurning: Boolean
        get() = pageTurningState
        set(value) {
            pageTurningState = value
            prefs.edit().putBoolean(PAGE_TURNING, value).apply()
        }

    private var autoContinueState by mutableStateOf(prefs.getBoolean(AUTO_CONTINUE, true))

    /** Going on past the end of a chapter opens the next one. */
    var autoContinue: Boolean
        get() = autoContinueState
        set(value) {
            autoContinueState = value
            prefs.edit().putBoolean(AUTO_CONTINUE, value).apply()
        }

    private var keepScreenOnState by mutableStateOf(prefs.getBoolean(KEEP_SCREEN_ON, false))

    /** The screen stays on while Reader Mode is showing. */
    var keepScreenOn: Boolean
        get() = keepScreenOnState
        set(value) {
            keepScreenOnState = value
            prefs.edit().putBoolean(KEEP_SCREEN_ON, value).apply()
        }

    private var pageTurnState by mutableStateOf(enumOr(prefs.getString(PAGE_TURN, null), PageTurn.Slide))
    var pageTurn: PageTurn
        get() = pageTurnState
        set(value) {
            pageTurnState = value
            prefs.edit().putString(PAGE_TURN, value.name).apply()
        }

    private var bookStyleState by mutableStateOf(
        prefs.getString(BOOK_STYLE, null)?.let { runCatching { BookStyle.from(JSONObject(it)) }.getOrNull() } ?: BookStyle(),
    )
    var bookStyle: BookStyle
        get() = bookStyleState
        set(value) {
            bookStyleState = value
            prefs.edit().putString(BOOK_STYLE, value.toJson().toString()).apply()
        }

    private var bookSortState by mutableStateOf(enumOr(prefs.getString(BOOK_SORT, null), BookSort.LastRead))
    var bookSort: BookSort
        get() = bookSortState
        set(value) {
            bookSortState = value
            prefs.edit().putString(BOOK_SORT, value.name).apply()
        }

    private var booksAsListState by mutableStateOf(prefs.getBoolean(BOOKS_AS_LIST, false))

    /** The Books library is a list with details instead of a grid of covers. */
    var booksAsList: Boolean
        get() = booksAsListState
        set(value) {
            booksAsListState = value
            prefs.edit().putBoolean(BOOKS_AS_LIST, value).apply()
        }

    private var bookHistoryEnabledState by mutableStateOf(prefs.getBoolean(BOOK_HISTORY_ENABLED, true))

    /** The books read each day are recorded in the Books history. */
    var bookHistoryEnabled: Boolean
        get() = bookHistoryEnabledState
        set(value) {
            bookHistoryEnabledState = value
            prefs.edit().putBoolean(BOOK_HISTORY_ENABLED, value).apply()
        }

    private var inBooksState by mutableStateOf(prefs.getBoolean(IN_BOOKS, false))

    /** The Books section shows instead of the browser. The app opens in the one used last, so this isn't in backups. */
    var inBooks: Boolean
        get() = inBooksState
        set(value) {
            inBooksState = value
            prefs.edit().putBoolean(IN_BOOKS, value).apply()
        }

    private var fullScreenState by mutableStateOf(prefs.getBoolean(FULL_SCREEN, false))

    /** The phone's status and navigation bars are hidden, in every mode. */
    var fullScreen: Boolean
        get() = fullScreenState
        set(value) {
            fullScreenState = value
            prefs.edit().putBoolean(FULL_SCREEN, value).apply()
        }

    private var downloadOnWifiOnlyState by mutableStateOf(prefs.getBoolean(DOWNLOAD_ON_WIFI_ONLY, true))

    /** Chapter downloads pause on mobile data and other connections that are charged by use. */
    var downloadOnWifiOnly: Boolean
        get() = downloadOnWifiOnlyState
        set(value) {
            downloadOnWifiOnlyState = value
            prefs.edit().putBoolean(DOWNLOAD_ON_WIFI_ONLY, value).apply()
        }

    private var historyEnabledState by mutableStateOf(prefs.getBoolean(HISTORY_ENABLED, true))

    /** Whether visited pages are recorded in the Library's History. */
    var historyEnabled: Boolean
        get() = historyEnabledState
        set(value) {
            historyEnabledState = value
            prefs.edit().putBoolean(HISTORY_ENABLED, value).apply()
        }

    private var searchEngineState by mutableStateOf(enumOr(prefs.getString(SEARCH_ENGINE, null), SearchEngine.Google))
    var searchEngine: SearchEngine
        get() = searchEngineState
        set(value) {
            searchEngineState = value
            prefs.edit().putString(SEARCH_ENGINE, value.name).apply()
        }

    private var siteModes = parseSiteModes(prefs.getString(SITE_MODES, "").orEmpty())

    /**
     * The web mode last chosen for [url]'s site; Normal Web when none was. Reader is never
     * remembered, so it opens only when asked: a Reader saved by version 2.1.0 reads as Normal Web.
     */
    fun modeFor(url: String): BrowseMode =
        siteKey(url)?.let { siteModes[it] }?.takeIf { it != BrowseMode.Reader } ?: BrowseMode.Normal

    fun rememberMode(url: String, mode: BrowseMode) {
        if (mode == BrowseMode.Reader) return
        val key = siteKey(url) ?: return
        siteModes = if (mode == BrowseMode.Normal) siteModes - key else siteModes + (key to mode)
        prefs.edit().putString(SITE_MODES, formatSiteModes(siteModes)).apply()
    }

    private var siteSelectors by mutableStateOf(parseSiteSelectors(prefs.getString(SITE_SELECTORS, "").orEmpty()))

    /** Where Reader Mode finds the chapter text on [url]'s site, as the reader picked it, or null. */
    fun readerSelectorFor(url: String): String? = siteKey(url)?.let { siteSelectors[it] }

    /** Saves the [selector] picked for [url]'s site; null forgets it. */
    fun setReaderSelector(url: String, selector: String?) {
        val key = siteKey(url) ?: return
        siteSelectors = if (selector == null) siteSelectors - key else siteSelectors + (key to selector)
        prefs.edit().putString(SITE_SELECTORS, formatSiteSelectors(siteSelectors)).apply()
    }

    /** The settings, for a backup. */
    fun toJson(): JSONObject = JSONObject()
        .put(FONT, font.name)
        .put(FONT_SIZE, fontSizeSp)
        .put(LINE_SPACING, lineSpacing.toDouble())
        .put(THEME, theme.name)
        .put(PAGE_TURNING, pageTurning)
        .put(AUTO_CONTINUE, autoContinue)
        .put(KEEP_SCREEN_ON, keepScreenOn)
        .put(PAGE_TURN, pageTurn.name)
        .put(BOOK_STYLE, bookStyle.toJson())
        .put(BOOK_SORT, bookSort.name)
        .put(BOOKS_AS_LIST, booksAsList)
        .put(BOOK_HISTORY_ENABLED, bookHistoryEnabled)
        .put(FULL_SCREEN, fullScreen)
        .put(DOWNLOAD_ON_WIFI_ONLY, downloadOnWifiOnly)
        .put(HISTORY_ENABLED, historyEnabled)
        .put(SEARCH_ENGINE, searchEngine.name)
        .put(SITE_MODES, formatSiteModes(siteModes))
        .put(SITE_SELECTORS, formatSiteSelectors(siteSelectors))

    /** Takes the settings from a backup, keeping the current value of any it lacks; site modes and Reader picks are added. */
    fun restore(json: JSONObject) {
        font = enumOr(json.optString(FONT), font)
        fontSizeSp = json.optInt(FONT_SIZE, fontSizeSp)
        lineSpacing = json.optDouble(LINE_SPACING, lineSpacing.toDouble()).toFloat()
        theme = enumOr(json.optString(THEME), theme)
        pageTurning = json.optBoolean(PAGE_TURNING, pageTurning)
        autoContinue = json.optBoolean(AUTO_CONTINUE, autoContinue)
        keepScreenOn = json.optBoolean(KEEP_SCREEN_ON, keepScreenOn)
        pageTurn = enumOr(json.optString(PAGE_TURN), pageTurn)
        json.optJSONObject(BOOK_STYLE)?.let { bookStyle = BookStyle.from(it) }
        bookSort = enumOr(json.optString(BOOK_SORT), bookSort)
        booksAsList = json.optBoolean(BOOKS_AS_LIST, booksAsList)
        bookHistoryEnabled = json.optBoolean(BOOK_HISTORY_ENABLED, bookHistoryEnabled)
        fullScreen = json.optBoolean(FULL_SCREEN, fullScreen)
        downloadOnWifiOnly = json.optBoolean(DOWNLOAD_ON_WIFI_ONLY, downloadOnWifiOnly)
        historyEnabled = json.optBoolean(HISTORY_ENABLED, historyEnabled)
        searchEngine = enumOr(json.optString(SEARCH_ENGINE), searchEngine)
        siteModes = siteModes + parseSiteModes(json.optString(SITE_MODES))
        prefs.edit().putString(SITE_MODES, formatSiteModes(siteModes)).apply()
        siteSelectors = siteSelectors + parseSiteSelectors(json.optString(SITE_SELECTORS))
        prefs.edit().putString(SITE_SELECTORS, formatSiteSelectors(siteSelectors)).apply()
    }

    private companion object {
        const val FONT = "font_family"
        const val FONT_SIZE = "font_size_sp"
        const val LINE_SPACING = "line_spacing"
        const val THEME = "theme"
        const val PAGE_TURNING = "page_turning"
        const val AUTO_CONTINUE = "auto_continue"
        const val KEEP_SCREEN_ON = "keep_screen_on"
        const val PAGE_TURN = "page_turn"
        const val BOOK_STYLE = "book_style"
        const val BOOK_SORT = "book_sort"
        const val BOOKS_AS_LIST = "books_as_list"
        const val BOOK_HISTORY_ENABLED = "book_history_enabled"
        const val IN_BOOKS = "in_books"
        const val FULL_SCREEN = "full_screen"
        const val DOWNLOAD_ON_WIFI_ONLY = "download_on_wifi_only"
        const val SITE_MODES = "site_modes"
        const val SITE_SELECTORS = "site_reader_selectors"
        const val HISTORY_ENABLED = "history_enabled"
        const val SEARCH_ENGINE = "search_engine"
    }
}

private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default

/** Reads "site=Mode" lines, skipping any it does not understand. */
internal fun parseSiteModes(text: String): Map<String, BrowseMode> =
    text.lines().mapNotNull { line ->
        val site = line.substringBefore('=', "")
        val mode = BrowseMode.entries.firstOrNull { it.name == line.substringAfter('=') }
        if (site.isEmpty() || mode == null) null else site to mode
    }.toMap()

internal fun formatSiteModes(modes: Map<String, BrowseMode>): String =
    modes.entries.joinToString("\n") { "${it.key}=${it.value.name}" }

/** Reads "site=selector" lines, skipping any it does not understand. A selector may hold "=". */
internal fun parseSiteSelectors(text: String): Map<String, String> =
    text.lines().mapNotNull { line ->
        val site = line.substringBefore('=', "")
        val selector = line.substringAfter('=', "")
        if (site.isEmpty() || selector.isEmpty()) null else site to selector
    }.toMap()

internal fun formatSiteSelectors(selectors: Map<String, String>): String =
    selectors.entries.joinToString("\n") { "${it.key}=${it.value}" }
