package com.arvqa.novelreader.books

import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import com.arvqa.novelreader.R
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.util.AbsoluteUrl

private const val PAGES_TAG = "book_pages"
private const val LAYOUT_MS = 400L

/**
 * Runs [restore], which brings back the activity's Fragments after Android closed the app,
 * and drops the book pages among them: they can't be shown again without their open book.
 */
@OptIn(ExperimentalReadiumApi::class)
fun dropRestoredBookPages(fragments: FragmentManager, restore: () -> Unit) {
    fragments.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
    restore()
    fragments.findFragmentByTag(PAGES_TAG)?.let { fragments.beginTransaction().remove(it).commitNowAllowingStateLoss() }
}

/**
 * The pages of [book], turned by a swipe or a tap on the left or right third, the way
 * [settings] says, from [start] or the first page. A tap in the middle shows or hides the
 * controls. [onPlace] is called with each page shown, and [onLink] opens a web link.
 */
@Composable
fun BookReaderScreen(
    book: Publication,
    start: Locator?,
    settings: Settings,
    onPlace: (Locator) -> Unit,
    onLink: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activity = LocalActivity.current as FragmentActivity
    val scope = rememberCoroutineScope()
    val openLink by rememberUpdatedState(onLink)
    val style = settings.bookStyle
    var showBars by remember { mutableStateOf(false) }
    var showContents by remember { mutableStateOf(false) }
    var showStyle by remember { mutableStateOf(false) }
    // Forgotten once the controls close, as reading goes on from the new place.
    var returnTo by remember(showBars) { mutableStateOf<Locator?>(null) }
    val pages = remember(book) {
        BookPages(
            book, start, settings, scope, activity.window,
            onLink = { openLink(it) },
            onMiddleTap = { showBars = !showBars },
            hideControls = { showBars.also { showBars = false } },
        )
    }
    val place by pages.fragment.currentLocator.collectAsState()
    val positions by produceState(emptyList<Locator>(), book) { value = withContext(Dispatchers.IO) { book.positions() } }
    val contents = remember(book) { contentsOf(book) }
    LaunchedEffect(pages) { pages.fragment.currentLocator.collect { if (!pages.isMoving) onPlace(it) } }
    LaunchedEffect(pages, style) { pages.show(style) }
    Brightness(activity.window, style.brightness)
    val view = LocalView.current
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(pages) {
        // Asked before the phone changes the volume, whatever has the focus.
        val keys = View.OnUnhandledKeyEventListener { _, event ->
            val forward = when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> true
                KeyEvent.KEYCODE_VOLUME_UP -> false
                else -> return@OnUnhandledKeyEventListener false
            }
            if (!settings.pageTurning) return@OnUnhandledKeyEventListener false
            // Take the key up too, so the volume does not change.
            if (event.action == KeyEvent.ACTION_DOWN) pages.turn(forward)
            true
        }
        view.addOnUnhandledKeyEventListener(keys)
        onDispose { view.removeOnUnhandledKeyEventListener(keys) }
    }
    BackHandler(onBack = onClose)
    BackHandler(enabled = showBars) { showBars = false }

    Surface(modifier.fillMaxSize(), color = style.theme.paper) {
        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { pages.resized(it) }
                .pointerInput(pages, settings.pageTurn, style.scroll) {
                    // Readium slides the pages itself. For the others, swipes are taken before it sees them.
                    if (settings.pageTurn == PageTurn.Slide || style.scroll) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var toLeft: Boolean? = null
                        var turning = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.first()
                            val moved = change.position - down.position
                            if (toLeft == null) {
                                // A second finger, or a press held long enough to select text, is not a swipe.
                                val held = change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis
                                if (event.changes.size > 1 || held || !change.pressed) return@awaitEachGesture
                                if (moved.getDistance() <= viewConfiguration.touchSlop) continue
                                if (abs(moved.x) <= abs(moved.y)) return@awaitEachGesture
                                toLeft = moved.x < 0
                                turning = pages.startSwipe(toLeft)
                            }
                            event.changes.forEach { it.consume() }
                            // How far it went the way it started; going back counts for nothing.
                            val pulled = ((if (toLeft) -moved.x else moved.x) / size.width).coerceAtLeast(0f)
                            if (turning) pages.curler.drag(pulled)
                            if (event.changes.none { it.pressed }) {
                                val quick = change.uptimeMillis - down.uptimeMillis < 300
                                val over = pulled > if (quick) 0.05f else 0.3f
                                if (turning) pages.curler.release(over) else if (over) pages.endSwipe(toLeft)
                                return@awaitEachGesture
                            }
                        }
                    }
                },
        ) {
            AndroidView(factory = { FragmentContainerView(it).apply { id = R.id.book_pages } }, modifier = Modifier.fillMaxSize())
            pages.curler.curl?.let { PageCurlOverlay(it, style.theme.paper, Modifier.fillMaxSize()) }
            DisposableEffect(pages) {
                // The state is not needed later: a restored book is dropped, see dropRestoredBookPages.
                val fragments = activity.supportFragmentManager
                fragments.beginTransaction().add(R.id.book_pages, pages.fragment, PAGES_TAG).commitNowAllowingStateLoss()
                onDispose {
                    if (!fragments.isDestroyed) fragments.beginTransaction().remove(pages.fragment).commitNowAllowingStateLoss()
                }
            }
        }
        // Over the page, so showing them doesn't move the text.
        if (showBars) {
            Bars(
                title = book.metadata.title.orEmpty(),
                place = place,
                positions = positions,
                chapterOf = { contents.getOrNull(currentEntry(contents.map { entry -> entry.file }, fileOf(book, it.href)))?.title },
                returnTo = returnTo,
                onClose = onClose,
                onContents = { showContents = true },
                onStyle = { showStyle = true },
                onGo = {
                    returnTo = returnTo ?: place
                    pages.fragment.go(it)
                },
                onReturn = {
                    returnTo?.let { pages.fragment.go(it) }
                    returnTo = null
                },
            )
        }
    }
    if (showContents) {
        ContentsSheet(
            contents,
            currentEntry(contents.map { it.file }, fileOf(book, place.href)),
            onPick = {
                returnTo = returnTo ?: place
                pages.fragment.go(it)
                showContents = false
            },
            onDismiss = { showContents = false },
        )
    }
    if (showStyle) BookStyleSheet(settings, onDismiss = { showStyle = false })
}

/**
 * The controls over the page: the book's [title], Contents and Aa at the top, and the slider
 * through the whole book at the bottom. [positions] split the book evenly, whatever the text
 * size, and are empty until counted. After a jump, [returnTo] is the place it left.
 */
@Composable
private fun Bars(
    title: String,
    place: Locator,
    positions: List<Locator>,
    chapterOf: (Locator) -> String?,
    returnTo: Locator?,
    onClose: () -> Unit,
    onContents: () -> Unit,
    onStyle: () -> Unit,
    onGo: (Locator) -> Unit,
    onReturn: () -> Unit,
) {
    Column {
        Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Close the book")
                }
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = onContents) { Text("Contents") }
                TextButton(onClick = onStyle) { Text("Aa") }
            }
        }
        Spacer(Modifier.weight(1f))
        if (positions.size < 2) return@Column
        Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                // Where the finger is, until it lets go.
                var dragged by remember { mutableStateOf<Int?>(null) }
                val at = dragged ?: ((place.locations.position ?: 1) - 1).coerceIn(positions.indices)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(chapterOf(positions[at]).orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${at * 100 / (positions.size - 1)}% · ${at + 1} of ${positions.size}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (returnTo != null) TextButton(onClick = onReturn) { Text("Back to ${returnTo.locations.position ?: "where you were"}") }
                }
                Slider(
                    value = at.toFloat(),
                    onValueChange = { dragged = it.roundToInt() },
                    onValueChangeFinished = {
                        dragged?.let { onGo(positions[it]) }
                        dragged = null
                    },
                    valueRange = 0f..(positions.size - 1).toFloat(),
                )
            }
        }
    }
}

/** Lights [window] at [level] while a book is open, or as the phone does when null. */
@Composable
private fun Brightness(window: Window, level: Float?) {
    fun light(brightness: Float) {
        window.attributes = window.attributes.apply { screenBrightness = brightness }
    }
    DisposableEffect(level) {
        // At 0 some phones turn the screen off.
        light(level?.coerceAtLeast(0.01f) ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        onDispose { light(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
}

/** The Readium page view of [book], and turning its pages. */
@OptIn(ExperimentalReadiumApi::class)
private class BookPages(
    private val book: Publication,
    start: Locator?,
    private val settings: Settings,
    private val scope: CoroutineScope,
    window: Window,
    private val onLink: (String) -> Unit,
    private val onMiddleTap: () -> Unit,
    hideControls: () -> Boolean,
) : EpubNavigatorFragment.Listener, EpubNavigatorFragment.PaginationListener, InputListener {
    val fragment = EpubNavigatorFactory(book).createFragmentFactory(
        initialLocator = start,
        initialPreferences = settings.bookStyle.preferences(),
        listener = this,
        paginationListener = this,
        // The screen already keeps the page clear of the camera cutout.
        configuration = EpubNavigatorFragment.Configuration { shouldApplyInsetsPadding = false },
    ).instantiate(EpubNavigatorFragment::class.java.classLoader!!, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment

    val curler = PageCurler(scope, window, view = { fragment.publicationView }, go = { forward -> go(forward, animated = false) }, hideControls = hideControls)

    /** Whether the page shown is its chapter's first or last. A page of a fixed-layout book is always both. */
    private var firstInChapter = true
    private var lastInChapter = book.metadata.layout == Layout.FIXED

    private var shown = settings.bookStyle
    private var size = IntSize.Zero

    /** The place to go back to once the page has a new layout, which would otherwise show other text. */
    private var kept by mutableStateOf<Locator?>(null)
    private var returning: Job? = null

    /** Whether the page is being laid out again, so the place it reports isn't the reader's. */
    val isMoving get() = kept != null

    init {
        fragment.addInputListener(this)
    }

    /** Shows the book in [style], at the same place. */
    fun show(style: BookStyle) {
        // The brightness is the window's, so a change to it leaves the page alone.
        val changed = style.copy(brightness = null) != shown.copy(brightness = null)
        shown = style
        if (!changed) return
        keepPlace()
        fragment.submitPreferences(style.preferences())
    }

    /** The page has a new [size], as after turning the phone. */
    fun resized(size: IntSize) {
        if (this.size != IntSize.Zero && this.size != size) keepPlace()
        this.size = size
    }

    private fun keepPlace() {
        val place = kept ?: fragment.currentLocator.value
        kept = place
        returning?.cancel()
        returning = scope.launch {
            // Readium doesn't say when the new layout is done.
            delay(LAYOUT_MS)
            fragment.go(place)
            delay(LAYOUT_MS)
            kept = null
        }
    }

    private val rightToLeft get() = fragment.overflow.value.readingProgression == ReadingProgression.RTL

    private fun go(forward: Boolean, animated: Boolean) {
        if (forward) fragment.goForward(animated) else fragment.goBackward(animated)
    }

    /** False on the book's last page, or its first when not [forward]. */
    private fun canGo(forward: Boolean): Boolean {
        val lastWay = if (forward) book.readingOrder.last() else book.readingOrder.first()
        val inLastChapter = fragment.currentLocator.value.href.removeFragment().isEquivalent(lastWay.url())
        return !(inLastChapter && if (forward) lastInChapter else firstInChapter)
    }

    /** Turns the page as a tap or a volume key does. */
    fun turn(forward: Boolean) {
        if (settings.bookStyle.scroll) {
            scrollOn(forward)
        } else if (settings.pageTurn != PageTurn.Curl) {
            go(forward, animated = settings.pageTurn == PageTurn.Slide)
        } else if (canGo(forward) && curler.start(forward, toLeft = forward != rightToLeft)) {
            curler.release(over = true)
        }
    }

    /** Scrolls by most of a screen, or on to the next or previous chapter at the end of this one. */
    private fun scrollOn(forward: Boolean) {
        scope.launch {
            val moved = fragment.evaluateJavascript(
                "(function(){var e=document.scrollingElement,b=e.scrollTop;" +
                    "e.scrollTop=b${if (forward) "+" else "-"}window.innerHeight*0.9;return Math.abs(e.scrollTop-b)>1})()",
            )
            if (moved != "true") go(forward, animated = false)
        }
    }

    /** Lifts the page for a swipe [toLeft]. False when it doesn't curl; then [endSwipe] turns it. */
    fun startSwipe(toLeft: Boolean): Boolean {
        val forward = toLeft != rightToLeft
        return settings.pageTurn == PageTurn.Curl && canGo(forward) && curler.start(forward, toLeft)
    }

    fun endSwipe(toLeft: Boolean) {
        if (settings.pageTurn == PageTurn.None) go(forward = toLeft != rightToLeft, animated = false)
    }

    override fun onTap(event: TapEvent): Boolean {
        val width = fragment.publicationView.width
        when {
            !settings.pageTurning -> onMiddleTap()
            event.point.x < width / 3f -> turn(forward = rightToLeft)
            event.point.x > width * 2 / 3f -> turn(forward = !rightToLeft)
            else -> onMiddleTap()
        }
        return true
    }

    override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) {
        val leftmost = pageIndex <= 0
        val rightmost = pageIndex >= totalPages - 1
        firstInChapter = if (rightToLeft) rightmost else leftmost
        lastInChapter = if (rightToLeft) leftmost else rightmost
    }

    override fun onExternalLinkActivated(url: AbsoluteUrl) {
        if (url.isHttp) onLink(url.toString())
    }
}
