package dev.zakyymuh.timebox.ui.dashboard

import androidx.compose.ui.graphics.vector.ImageVector
import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import dev.zakyymuh.timebox.ui.icons.IconButtonRound
import dev.zakyymuh.timebox.ui.icons.vector
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zakyymuh.timebox.core.feed.ActivityPost
import dev.zakyymuh.timebox.core.feed.Feed
import dev.zakyymuh.timebox.core.feed.NextWatering
import dev.zakyymuh.timebox.core.feed.PostKind
import dev.zakyymuh.timebox.core.feed.WaterToday
import dev.zakyymuh.timebox.core.feed.WateringPosts
import dev.zakyymuh.timebox.core.plants.FunFact
import dev.zakyymuh.timebox.core.plants.Plant
import dev.zakyymuh.timebox.ui.collection.DexPhoto
import dev.zakyymuh.timebox.ui.common.SettingsButton
import dev.zakyymuh.timebox.ui.common.SettingsScreen
import dev.zakyymuh.timebox.ui.pages.PillBarClearance
import dev.zakyymuh.timebox.ui.plants.toColor
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.theme.Label
import dev.zakyymuh.timebox.ui.theme.Small
import kotlinx.coroutines.delay
import java.time.LocalDate

private const val REVEAL_STEP_MS = 120L

/** Hidden until [order] < [shown], then fades in and rises a little into place. */
@Composable
private fun Modifier.reveal(order: Int, shown: Int): Modifier {
    val p by animateFloatAsState(
        if (order < shown) 1f else 0f,
        tween(420, easing = FastOutSlowInEasing),
        label = "reveal",
    )
    return graphicsLayer {
        alpha = p
        translationY = (1f - p) * 28.dp.toPx()
    }
}

private val PostShape = RoundedCornerShape(28.dp)

/**
 * Home, like a feed: a row of round "stories" (watering, soil, light, breeding, history),
 * then posts: what to water today, the next watering, the fact of the day, and everything
 * that happened in the collection these two weeks.
 */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenSoil: () -> Unit,
    onOpenLight: () -> Unit,
    onOpenBreeding: () -> Unit,
    onOpenPlants: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenPlant: (Long) -> Unit,
    onOpenEntry: (String) -> Unit,
    onRegister: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    // Posts come in one by one, top first; saved, so coming back doesn't play it again.
    var shown by rememberSaveable { mutableIntStateOf(0) }
    val ready = state.date != null
    val total = 4 + state.posts.size.coerceAtLeast(1)
    LaunchedEffect(ready, total) {
        if (!ready) return@LaunchedEffect
        while (shown < total) {
            delay(REVEAL_STEP_MS)
            shown++
        }
    }
    // Saved: picking light or dark recreates the activity, and Settings should stay open.
    var settings by rememberSaveable { mutableStateOf(false) }

    Scaffold(containerColor = Fresh.Page) { insets ->
        Box(Modifier.padding(insets).fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                ) {
                    Text(
                        "papacti",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Fresh.Ink,
                        modifier = Modifier.weight(1f),
                    )
                    IconButtonRound(Glyphs.Settings, onClick = { settings = true }, description = "Settings", size = 44.dp)
                }

                Stories(onOpenPlants, onOpenSoil, onOpenLight, onOpenBreeding, onOpenHistory, Modifier.reveal(0, shown))

                val date = state.date
                if (date != null) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        state.waterToday?.let { WaterTodayPost(it, onOpenPlants, Modifier.reveal(1, shown)) }
                        state.next?.let { NextWateringPost(it, onOpenPlants, Modifier.reveal(2, shown)) }
                        state.fact?.let { FactPost(it, onOpenEntry, Modifier.reveal(3, shown)) }
                        if (state.posts.isEmpty()) {
                            Post(Glyphs.Seedling, "Nothing new lately", null, onClick = onRegister, modifier = Modifier.reveal(4, shown)) {
                                Text("Register a plant", style = MaterialTheme.typography.titleMedium, color = Fresh.GreenDeep)
                            }
                        } else {
                            state.posts.forEachIndexed { i, post ->
                                ActivityPostCard(post, date, onOpenPlant, Modifier.reveal(4 + i, shown))
                            }
                        }
                    }
                }
                // Clear of the floating page bar.
                Spacer(Modifier.height(PillBarClearance))
            }
            if (settings) SettingsScreen(onClose = { settings = false })
        }
    }
}

/** Round "stories" at the top: the screens that are not pages, one tap away. */
@Composable
private fun Stories(
    onOpenPlants: () -> Unit,
    onOpenSoil: () -> Unit,
    onOpenLight: () -> Unit,
    onOpenBreeding: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = modifier.fillMaxWidth().padding(vertical = 10.dp),
    ) {
        Story(Glyphs.Water, "Watering", onOpenPlants)
        Story(Glyphs.Soil, "Soil", onOpenSoil)
        Story(Glyphs.Light, "Light", onOpenLight)
        Story(Glyphs.Breed, "Breeding", onOpenBreeding)
        Story(Glyphs.History, "History", onOpenHistory)
    }
}

@Composable
private fun Story(glyph: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(4.dp)
            .semantics { contentDescription = "Open $label" },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(60.dp)
                .border(2.5.dp, Brush.linearGradient(listOf(Fresh.Green, Fresh.Pastel, Fresh.GreenDeep)), CircleShape)
                .padding(5.dp)
                .clip(CircleShape)
                .background(Fresh.Card),
        ) {
            Glyph(glyph, tint = Fresh.GreenDeep, size = 26.dp)
        }
        Text(label, style = Small, color = Fresh.Ink, modifier = Modifier.padding(top = 4.dp))
    }
}

/** One post: a round icon, a bold title and how long ago in the header, then [content]. */
@Composable
private fun Post(
    icon: ImageVector,
    title: String,
    age: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(PostShape)
            .background(Fresh.Card)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Fresh.Page), contentAlignment = Alignment.Center) {
                Glyph(icon, tint = Fresh.GreenDeep, size = 20.dp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Fresh.Ink)
                subtitle?.let { Text(it, style = Small, color = Fresh.InkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            age?.let { Text(it, style = Small, color = Fresh.InkSoft) }
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun WaterTodayPost(today: WaterToday, onOpen: () -> Unit, modifier: Modifier) {
    Post(Glyphs.Water, "Water today", null, onClick = onOpen, modifier = modifier) {
        when {
            today.due.isEmpty() && today.watered.isEmpty() ->
                Text("Nothing to water today", style = MaterialTheme.typography.bodyLarge, color = Fresh.Ink)
            today.allDone -> {
                Text("All watered today", style = MaterialTheme.typography.bodyLarge, color = Fresh.GreenDeep)
                Spacer(Modifier.height(6.dp))
                today.watered.forEach { ScheduleLine(it, faded = true) }
            }
            else -> {
                today.due.forEach { ScheduleLine(it) }
                today.watered.forEach { ScheduleLine(it, faded = true, done = true) }
            }
        }
    }
}

@Composable
private fun NextWateringPost(next: NextWatering, onOpen: () -> Unit, modifier: Modifier) {
    Post(Glyphs.Calendar, "Next watering", null, onClick = onOpen, modifier = modifier, subtitle = WateringPosts.whenLine(next)) {
        next.plants.forEach { ScheduleLine(it) }
    }
}

/** A schedule item: its colour, its place and its name. */
@Composable
private fun ScheduleLine(plant: Plant, faded: Boolean = false, done: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(plant.colour.toColor()))
        Spacer(Modifier.width(10.dp))
        Glyph(plant.location.vector, tint = Fresh.InkSoft, size = 16.dp, description = plant.location.label)
        Spacer(Modifier.width(6.dp))
        Text(
            plant.name,
            style = MaterialTheme.typography.bodyLarge,
            color = if (faded) Fresh.InkSoft else Fresh.Ink,
        )
        if (done) {
            Spacer(Modifier.width(6.dp))
            Glyph(Glyphs.Check, tint = Fresh.GreenDeep, size = 16.dp, description = "Watered")
        }
    }
}

@Composable
private fun FactPost(fact: FunFact, onOpenEntry: (String) -> Unit, modifier: Modifier) {
    Post(Glyphs.Fact, fact.entry.name, null, onClick = { onOpenEntry(fact.entry.id) }, modifier = modifier, subtitle = "Fun fact of the day") {
        Text(fact.text, style = MaterialTheme.typography.bodyLarge, color = Fresh.Ink)
    }
}

/** Something that happened: one plant, or a carousel of the plants it happened to that day. */
@Composable
private fun ActivityPostCard(post: ActivityPost, today: LocalDate, onOpenPlant: (Long) -> Unit, modifier: Modifier) {
    val count = post.items.size
    Post(
        post.kind.vector,
        if (count > 1) "${post.kind.title}, $count" else post.kind.title,
        Feed.age(post.date, today),
        onClick = null,
        modifier = modifier,
    ) {
        val pager = rememberPagerState { count }
        HorizontalPager(state = pager, pageSpacing = 12.dp) { page ->
            val item = post.items[page]
            val entry = item.entry
            Column(Modifier.then(if (entry != null) Modifier.clickable { onOpenPlant(entry.id) } else Modifier)) {
                DexPhoto(
                    entry?.photo,
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)),
                    wished = post.kind == PostKind.DIED,
                    side = 1080,
                    emojiSize = 64.sp,
                    peek = true,
                )
                Spacer(Modifier.height(10.dp))
                Text(item.name, style = MaterialTheme.typography.titleLarge, color = Fresh.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.line.isNotBlank() && post.kind != PostKind.NEW) {
                    Text(
                        item.line,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (post.kind == PostKind.SOLD || post.kind == PostKind.FOR_SALE) Fresh.GreenDeep else Fresh.Ink,
                    )
                }
                entry?.let { Feed.caption(it) }?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = Label,
                        color = Fresh.InkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (count > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp),
            ) {
                repeat(count) { i ->
                    val on = i == pager.currentPage
                    Box(Modifier.size(if (on) 8.dp else 6.dp).clip(CircleShape).background(if (on) Fresh.Ink else Fresh.InkSoft.copy(alpha = 0.35f)))
                }
            }
        }
    }
}
