package dev.zakyymuh.timebox.ui.pages

import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.timebox.ui.theme.Fresh
import kotlinx.coroutines.launch

/** How much room a page leaves at the bottom of its list, clear of the floating bar. */
val PillBarClearance = 112.dp

/** The four pages, left to right. The app opens on [HOME]. */
enum class Page { REGISTER, HOME, COLLECTION, SALE }

/** The pages' slider, plus what other screens ask of it. */
@Stable
class Pages internal constructor(val pager: PagerState) {
    /** A Collection tab to show next (0 collection, 1 wishlist); cleared once shown. */
    var collectionTab by mutableStateOf<Int?>(null)

    /** True while plants are being picked on Collection: the bar steps aside and swipes pause. */
    var selecting by mutableStateOf(false)

    suspend fun show(page: Page) = pager.animateScrollToPage(page.ordinal)
}

@Composable
fun rememberPages(): Pages {
    val pager = rememberPagerState(initialPage = Page.HOME.ordinal) { Page.entries.size }
    return remember(pager) { Pages(pager) }
}

/**
 * Register, Home, Collection and Sale side by side, like Instagram: swipe between them, or
 * tap the floating bar (Home, Collection, Sale; Register is a swipe right from Home). Back
 * on any page but Home goes Home.
 */
@Composable
fun HomePages(
    pages: Pages,
    register: @Composable (active: Boolean) -> Unit,
    home: @Composable () -> Unit,
    collection: @Composable () -> Unit,
    sale: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pager = pages.pager
    BackHandler(enabled = pager.currentPage != Page.HOME.ordinal && !pages.selecting) {
        scope.launch { pages.show(Page.HOME) }
    }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pager,
            userScrollEnabled = !pages.selecting,
            key = { it },
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            when (Page.entries[page]) {
                Page.REGISTER -> register(pager.settledPage == Page.REGISTER.ordinal)
                Page.HOME -> home()
                Page.COLLECTION -> collection()
                Page.SALE -> sale()
            }
        }
        AnimatedVisibility(
            visible = pager.currentPage != Page.REGISTER.ordinal && !pages.selecting,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            PillBar(current = Page.entries[pager.currentPage]) { page -> scope.launch { pages.show(page) } }
        }
    }
}

/** A white rounded pill with Home, Collection and Sale; the page shown sits in a soft circle. */
@Composable
private fun PillBar(current: Page, onPick: (Page) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .shadow(14.dp, CircleShape)
            .clip(CircleShape)
            .background(Fresh.Page)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        listOf(Page.HOME to (Glyphs.Indoor to "Home"), Page.COLLECTION to (Glyphs.Plant to "Collection"), Page.SALE to (Glyphs.Sale to "Sale"))
            .forEach { (page, look) ->
                val (glyph, name) = look
                val on = page == current
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(if (on) Fresh.Pastel else Color.Transparent)
                        .clickable { onPick(page) }
                        .semantics {
                            contentDescription = name
                            selected = on
                        },
                ) {
                    Glyph(glyph, tint = if (on) Fresh.GreenDeep else Fresh.Ink, size = 24.dp, modifier = Modifier.clearAndSetSemantics {})
                }
            }
    }
}
