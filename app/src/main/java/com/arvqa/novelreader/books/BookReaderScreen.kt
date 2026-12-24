package com.arvqa.novelreader.books

import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import com.arvqa.novelreader.R
import com.arvqa.novelreader.settings.PageTurn
import com.arvqa.novelreader.settings.Settings
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Layout
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl

private const val PAGES_TAG = "book_pages"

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
 * bar. [onPlace] is called with each page shown, and [onLink] opens a web link.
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
    var showBar by remember { mutableStateOf(true) }
    val pages = remember(book) {
        BookPages(book, start, settings, scope, activity.window, onLink = { openLink(it) }, onMiddleTap = { showBar = !showBar })
    }
    LaunchedEffect(pages) { pages.fragment.currentLocator.collect { onPlace(it) } }
    BackHandler(onBack = onClose)

    Surface(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(pages, settings.pageTurn) {
                    // Readium slides the pages itself. For the others, swipes are taken before it sees them.
                    if (settings.pageTurn == PageTurn.Slide) return@pointerInput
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
            pages.curler.curl?.let { PageCurlOverlay(it, Modifier.fillMaxSize()) }
            DisposableEffect(pages) {
                // The state is not needed later: a restored book is dropped, see dropRestoredBookPages.
                val fragments = activity.supportFragmentManager
                fragments.beginTransaction().add(R.id.book_pages, pages.fragment, PAGES_TAG).commitNowAllowingStateLoss()
                onDispose {
                    if (!fragments.isDestroyed) fragments.beginTransaction().remove(pages.fragment).commitNowAllowingStateLoss()
                }
            }
        }
        // Over the page, so showing it doesn't move the text. Hidden while a page curls.
        if (showBar && pages.curler.curl == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Surface(tonalElevation = 3.dp, shadowElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                            IconButton(onClick = onClose) {
                                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Close the book")
                            }
                            Text(book.metadata.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        ) {
                            Text("Page turn")
                            PageTurn.entries.forEach { turn ->
                                FilterChip(selected = settings.pageTurn == turn, onClick = { settings.pageTurn = turn }, label = { Text(turn.name) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The Readium page view of [book], and turning its pages. */
@OptIn(ExperimentalReadiumApi::class)
private class BookPages(
    private val book: Publication,
    start: Locator?,
    private val settings: Settings,
    scope: CoroutineScope,
    window: Window,
    private val onLink: (String) -> Unit,
    private val onMiddleTap: () -> Unit,
) : EpubNavigatorFragment.Listener, EpubNavigatorFragment.PaginationListener, InputListener {
    val fragment = EpubNavigatorFactory(book).createFragmentFactory(
        initialLocator = start,
        listener = this,
        paginationListener = this,
        // The screen already keeps the page clear of the camera cutout.
        configuration = EpubNavigatorFragment.Configuration { shouldApplyInsetsPadding = false },
    ).instantiate(EpubNavigatorFragment::class.java.classLoader!!, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment

    val curler = PageCurler(scope, window, view = { fragment.publicationView }, go = { forward -> go(forward, animated = false) })

    /** Whether the page shown is its chapter's first or last. A page of a fixed-layout book is always both. */
    private var firstInChapter = true
    private var lastInChapter = book.metadata.layout == Layout.FIXED

    init {
        fragment.addInputListener(this)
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
        val right = when {
            event.point.x < width / 3f -> false
            event.point.x > width * 2 / 3f -> true
            else -> {
                onMiddleTap()
                return true
            }
        }
        val forward = right != rightToLeft
        if (settings.pageTurn != PageTurn.Curl) {
            go(forward, animated = settings.pageTurn == PageTurn.Slide)
        } else if (canGo(forward) && curler.start(forward, toLeft = right)) {
            curler.release(over = true)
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
