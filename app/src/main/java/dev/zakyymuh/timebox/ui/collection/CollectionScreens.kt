package dev.zakyymuh.timebox.ui.collection

import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import dev.zakyymuh.timebox.ui.icons.IconButtonRound
import dev.zakyymuh.timebox.ui.icons.vector
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FabPosition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zakyymuh.timebox.core.collection.Dex
import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.collection.DexForm
import dev.zakyymuh.timebox.core.collection.DexShot
import dev.zakyymuh.timebox.core.collection.DexSort
import dev.zakyymuh.timebox.core.dictionary.Dictionary
import dev.zakyymuh.timebox.core.dictionary.Species
import dev.zakyymuh.timebox.core.dictionary.SpeciesCatalog
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontStyle
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.location.Moves
import dev.zakyymuh.timebox.ui.location.LocationIcon
import dev.zakyymuh.timebox.ui.location.LocationPicker
import dev.zakyymuh.timebox.ui.location.LocationRow
import dev.zakyymuh.timebox.ui.location.MoveDialog
import dev.zakyymuh.timebox.ui.location.MovesSection
import dev.zakyymuh.timebox.ui.location.SelectionBar
import dev.zakyymuh.timebox.ui.location.named
import dev.zakyymuh.timebox.core.motor.Money
import dev.zakyymuh.timebox.core.plants.Encyclopedia
import dev.zakyymuh.timebox.ui.common.AddButton
import dev.zakyymuh.timebox.ui.common.AddButtonClearance
import dev.zakyymuh.timebox.ui.common.Pill
import dev.zakyymuh.timebox.ui.common.RoundButton
import dev.zakyymuh.timebox.ui.common.SoftCard
import dev.zakyymuh.timebox.ui.common.TopBar
import dev.zakyymuh.timebox.ui.plants.Choice
import dev.zakyymuh.timebox.ui.sales.AskingPriceDialog
import androidx.compose.foundation.layout.BoxScope
import dev.zakyymuh.timebox.ui.sales.SoldDialog
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.zakyymuh.timebox.ui.common.DateField
import dev.zakyymuh.timebox.ui.common.softFieldColors
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.theme.Label
import dev.zakyymuh.timebox.ui.theme.Small
import java.time.format.DateTimeFormatter

private val sinceFormat = DateTimeFormatter.ofPattern("d MMM yyyy")

/** "got 3 Mar 2026", telling same-species plants apart; blank when the day isn't known. */
internal fun gotOn(e: DexEntry): String = e.acquired?.let { "got ${it.format(sinceFormat)}" }.orEmpty()

/** A share card's subtitle: the species when the title is something else (a seedling's cross), else nothing. */
internal fun shareSubtitle(e: DexEntry): String =
    e.species.trim().takeIf { it.isNotBlank() && it != e.name.trim() }.orEmpty()

/** The dex: two tabs, a grid of numbered cards. Wishes are grey until you get them. */
@Composable
fun CollectionScreen(
    viewModel: CollectionViewModel,
    onBack: (() -> Unit)?,
    onOpen: (Long) -> Unit,
    onDictionary: () -> Unit,
    /** Told when picking plants starts and stops, so the page bar can step aside. */
    onSelecting: (Boolean) -> Unit = {},
    /** A tab to show (0 collection, 1 wishlist), e.g. after registering; [onTabShown] once it is. */
    requestTab: Int? = null,
    onTabShown: () -> Unit = {},
) {
    val all by viewModel.lists.collectAsStateWithLifecycle()
    // Page 0 is the collection, page 1 the wishlist; tap a tab to move (a swipe changes app page).
    val pager = rememberPagerState { 2 }
    LaunchedEffect(requestTab) {
        if (requestTab != null) {
            pager.scrollToPage(requestTab)
            onTabShown()
        }
    }
    val wishlist = pager.currentPage == 1
    val scope = rememberCoroutineScope()
    var sort by rememberSaveable { mutableStateOf(DexSort.Date) }
    // The lists open on All; wishes have no place, so the filter is the collection's only.
    var place by rememberSaveable { mutableStateOf<Location?>(null) }
    // ★ shows only starred plants, on either tab, together with the place filter.
    var starredOnly by rememberSaveable { mutableStateOf(false) }
    // Long-press starts picking plants, like a gallery; picked ids, in the order picked.
    var picked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var moving by rememberSaveable { mutableStateOf(false) }
    val selecting = picked.isNotEmpty()
    val context = LocalContext.current
    BackHandler(enabled = selecting) { picked = emptyList() }
    LaunchedEffect(selecting) { onSelecting(selecting) }

    if (moving && selecting) {
        val at = all?.grid?.filter { it.id in picked }?.mapNotNull { it.location }.orEmpty()
        MoveDialog(
            title = if (picked.size == 1) "Move 1 plant" else "Move ${picked.size} plants",
            choices = Location.entries,
            initial = if (at.isNotEmpty() && at.all { it == Location.INDOOR }) Location.FARM else Location.INDOOR,
            today = viewModel.todayDate(),
            onMove = { to, on, note ->
                moving = false
                viewModel.move(picked, to, on, note) { moved ->
                    picked = emptyList()
                    val text = when (moved) {
                        0 -> "They're already at ${to.named}"
                        1 -> "Moved 1 plant to ${to.named}"
                        else -> "Moved $moved plants to ${to.named}"
                    }
                    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { moving = false },
        )
    }

    // New plants and wishes are registered on the page left of Home.
    Scaffold(containerColor = Fresh.Page) { insets ->
        Column(Modifier.padding(insets).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (selecting) {
                    SelectionBar(picked.size, onClose = { picked = emptyList() }, onMove = { moving = true })
                } else {
                    TopBar(title = "My plants", onBack = onBack) {
                        IconButtonRound(Glyphs.Dictionary, onClick = onDictionary, size = 40.dp, description = "Dictionary")
                        Spacer(Modifier.width(8.dp))
                        if (all != null) {
                            // Price is only kept for wishes, so the collection sorts by date or name.
                            val sorts = if (wishlist) DexSort.entries else listOf(DexSort.Date, DexSort.Name)
                            SortMenu(sort = if (sort in sorts) sort else DexSort.Date, sorts = sorts) { sort = it }
                        }
                    }
                }
            }
            val lists = all ?: return@Column
            // A plant up for sale is on the Sales shelf, not here; the count matches the grid.
            val owned = lists.grid
            val wished = lists.wishlist
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            ) {
                Choice("Collection · ${owned.size}", selected = !wishlist) { scope.launch { pager.animateScrollToPage(0) } }
                Choice("Wishlist · ${wished.size}", selected = wishlist) { scope.launch { pager.animateScrollToPage(1) } }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            ) {
                Choice("Starred", selected = starredOnly, icon = if (starredOnly) Glyphs.Star else Glyphs.StarOutline) { starredOnly = !starredOnly }
                // The place chips sit in this same row (a scroll inside a scroll would not measure).
                if (!wishlist) {
                    Choice("All", selected = place == null) { place = null }
                    Location.entries.forEach { at -> Choice(at.named, selected = place == at, icon = at.vector) { place = at } }
                }
            }
            Spacer(Modifier.height(16.dp))

            // While picking, the pages stay put: only collection plants move.
            HorizontalPager(
                state = pager,
                userScrollEnabled = false,
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.Top,
            ) { page ->
                val isWish = page == 1
                val pageSort = if (!isWish && sort == DexSort.Price) DexSort.Date else sort
                val onStar: (DexEntry) -> Unit = { e -> viewModel.setStarred(e.id, !e.starred) }
                if (isWish) {
                    DexGrid(pageSort.apply(Dex.starred(wished, starredOnly)), wishlist = true, onOpen = onOpen, onStar = onStar, starredOnly = starredOnly)
                } else {
                    DexGrid(
                        pageSort.apply(Dex.starred(Moves.filter(owned, place) { it.location }, starredOnly)),
                        wishlist = false,
                        gone = Dex.starred(Moves.filter(lists.gone, place) { it.location }, starredOnly),
                        onStar = onStar,
                        starredOnly = starredOnly,
                        picked = picked,
                        onOpen = { id -> if (selecting) picked = picked.toggled(id) else onOpen(id) },
                        onPick = { id -> picked = picked.toggled(id) },
                    )
                }
            }
        }
    }
}

private fun List<Long>.toggled(id: Long): List<Long> = if (id in this) this - id else this + id

/**
 * One page of the collection screen: the grid, or a hint when it is empty. With [onPick],
 * a long-press picks a plant; [picked] are ringed.
 */
@Composable
private fun DexGrid(
    shown: List<DexEntry>,
    wishlist: Boolean,
    onOpen: (Long) -> Unit,
    picked: List<Long> = emptyList(),
    onPick: ((Long) -> Unit)? = null,
    /** Plants that died: greyed at the bottom, under their own heading; never picked. */
    gone: List<DexEntry> = emptyList(),
    /** The ☆ on each tile. */
    onStar: ((DexEntry) -> Unit)? = null,
    /** Only starred plants are shown, so an empty page says so. */
    starredOnly: Boolean = false,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        if (shown.isEmpty() && gone.isEmpty() && starredOnly) {
            Text(
                "No starred plants here yet.",
                style = MaterialTheme.typography.headlineSmall,
                color = Fresh.InkSoft.copy(alpha = 0.75f),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Tap the star on a plant to keep it here.",
                style = MaterialTheme.typography.bodyMedium,
                color = Fresh.InkSoft.copy(alpha = 0.6f),
            )
        } else if (shown.isEmpty() && gone.isEmpty()) {
            Text(
                if (wishlist) "Plants you dream of go here." else "Every plant you own, with its photo.",
                style = MaterialTheme.typography.headlineSmall,
                color = Fresh.InkSoft.copy(alpha = 0.75f),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Swipe right from Home to register one.",
                style = MaterialTheme.typography.bodyMedium,
                color = Fresh.InkSoft.copy(alpha = 0.6f),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = dev.zakyymuh.timebox.ui.pages.PillBarClearance),
            ) {
                items(shown, key = { it.id }) { entry ->
                    DexCard(
                        entry,
                        picked = entry.id in picked,
                        onLongClick = onPick?.let { pick -> { pick(entry.id) } },
                        onStar = onStar?.takeIf { picked.isEmpty() }?.let { star -> { star(entry) } },
                    ) { onOpen(entry.id) }
                }
                if (gone.isNotEmpty()) {
                    item(key = "gone", span = { GridItemSpan(maxLineSpan) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                            Box(Modifier.weight(1f).height(1.dp).background(Fresh.InkSoft.copy(alpha = 0.25f)))
                            Glyph(Glyphs.Died, tint = Fresh.InkSoft, size = 16.dp, modifier = Modifier.padding(start = 12.dp))
                            Text(
                                "Gone, ${gone.size}",
                                style = Label,
                                color = Fresh.InkSoft,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                            Box(Modifier.weight(1f).height(1.dp).background(Fresh.InkSoft.copy(alpha = 0.25f)))
                        }
                    }
                    items(gone, key = { "gone-${it.id}" }) { entry ->
                        DexCard(entry) { if (picked.isEmpty()) onOpen(entry.id) }
                    }
                }
            }
        }
    }
}

/** The order, e.g. Newest: opens the choice of order. */
@Composable
private fun SortMenu(sort: DexSort, sorts: List<DexSort>, onPick: (DexSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clip(CircleShape).background(Fresh.Card).clickable { open = true }.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Glyph(Glyphs.Sort, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Text(sort.label, style = Small, color = Fresh.Ink)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Fresh.Page) {
            sorts.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            option.label,
                            color = Fresh.Ink,
                            fontWeight = if (option == sort) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                )
            }
        }
    }
}

/**
 * A card: photo, title (genus and species), when it was got or a wish's price. [overlay] is
 * laid over the photo, in its box: the Sales shelf puts the price pill and share button there.
 * With [onStar], a ☆/★ in the photo's corner stars it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DexCard(
    entry: DexEntry,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
    picked: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onStar: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Fresh.Card)
            .then(if (picked) Modifier.border(3.dp, Fresh.Green, RoundedCornerShape(24.dp)) else Modifier)
            .combinedClickable(onLongClickLabel = onLongClick?.let { "Select" }, onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))) {
            DexPhoto(entry.photo, Modifier.matchParentSize(), wished = !entry.owned || entry.died)
            overlay()
            if (onStar != null && !picked) {
                StarButton(entry.starred, onStar, Modifier.align(Alignment.TopEnd).padding(4.dp))
            }
            if (picked) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(Fresh.Green),
                ) {
                    Glyph(Glyphs.Check, tint = Color.White, size = 18.dp, description = "Picked")
                }
            }
        }
        Column(Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
            Text(
                entry.name,
                style = MaterialTheme.typography.titleMedium,
                color = if (entry.owned && !entry.died) Fresh.Ink else Fresh.InkSoft,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.owned) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        gotOn(entry),
                        style = Small,
                        color = Fresh.InkSoft,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    LocationIcon(entry.location)
                }
            }
            if (!entry.owned) {
                // A wish has no place yet, so its tile shows what it will need instead.
                SpeciesCatalog.find(entry.species)?.let { s ->
                    Text("${s.sunIcons} ${s.gritIcons}", style = Small, maxLines = 1)
                }
                Dex.price(entry.priceLow, entry.priceHigh)?.let {
                    Text(it, style = Small, color = Fresh.GreenDeep, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** One plant as a post: its photo diary, actions (star, add a photo, share, move), notes as the caption, and its facts. */
@Composable
fun DexDetailScreen(
    viewModel: DexDetailViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenEntry: (String) -> Unit,
    onOpenSpecies: (String) -> Unit,
    onOpenPlant: (Long) -> Unit,
    onBreed: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val shots by viewModel.shots.collectAsStateWithLifecycle()
    val origin by viewModel.origin.collectAsStateWithLifecycle()
    val children by viewModel.children.collectAsStateWithLifecycle()
    val moves by viewModel.moves.collectAsStateWithLifecycle()
    val diedIds by viewModel.diedIds.collectAsStateWithLifecycle()
    var repotting by rememberSaveable { mutableStateOf(false) }
    var dying by rememberSaveable { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }
    // The $ dialog, the asking-price dialog on the shelf, and the Sold pop-up.
    var listing by rememberSaveable { mutableStateOf(false) }
    var pricing by rememberSaveable { mutableStateOf(false) }
    var selling by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // The picked photos are framed square, then wait here while their note is asked for.
    var picked by remember { mutableStateOf<List<Uri>?>(null) }
    var framed by remember { mutableStateOf<List<Pair<Uri, android.graphics.RectF?>>?>(null) }
    var editing by remember { mutableStateOf<DexShot?>(null) }
    var deleting by remember { mutableStateOf<DexShot?>(null) }
    val pick = rememberPhotosPicker { uris -> picked = uris }
    picked?.let { uris ->
        FrameDialog(uris, onDone = { picked = null; framed = it }, onCancel = { picked = null })
    }
    framed?.let { uris ->
        PhotoNoteDialog(
            title = if (uris.size > 1) "Add a note · ${uris.size} photos" else "Add a note",
            hint = if (uris.size > 1) "It goes on every one; tap a photo later to change its own." else null,
            confirm = if (uris.size > 1) "Save ${uris.size} photos" else "Save photo",
            onSave = { note ->
                framed = null
                viewModel.addPhotos(uris, note) { failed ->
                    if (failed > 0) {
                        val text = if (failed == uris.size) "Couldn't read that photo" else "Couldn't read $failed of the photos"
                        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { framed = null },
        )
    }
    editing?.let { shot ->
        PhotoNoteDialog(
            initial = shot.note,
            title = if (shot.note.isBlank()) "Add a note" else "Change the note",
            confirm = "Save",
            onSave = { note ->
                editing = null
                viewModel.setNote(shot.id, note)
            },
            onDismiss = { editing = null },
            onShare = state.entry?.let { e ->
                {
                    scope.launch { ShareCard.sharePlant(context, shot.file, e.name, shareSubtitle(e)) }
                }
            },
            onDelete = {
                editing = null
                deleting = shot
            },
            onMakeDefault = if (shot.file != state.entry?.photo) {
                {
                    editing = null
                    viewModel.setCover(shot.id)
                }
            } else {
                null
            },
        )
    }
    deleting?.let { shot ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Fresh.Page,
            title = { Text("Delete this photo?") },
            text = { Text("It's removed from your phone too. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    viewModel.deletePhoto(shot.id)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }

    val parent = state.entry
    if (repotting && parent != null) {
        var removeOld by rememberSaveable { mutableStateOf(false) }
        CountDialog(
            title = "Repot ${parent.name}",
            text = "How many plants came out? Each joins your collection as ${parent.name}'s child.",
            confirm = { "Add $it" },
            onConfirm = { count ->
                repotting = false
                viewModel.repot(count, removeOld) { added ->
                    Toast.makeText(context, "$added plants added from ${parent.name}", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { repotting = false },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { removeOld = !removeOld },
            ) {
                Checkbox(
                    checked = removeOld,
                    onCheckedChange = { removeOld = it },
                    colors = CheckboxDefaults.colors(checkedColor = Fresh.GreenDeep),
                )
                Column {
                    Text("The old pot is empty now", style = MaterialTheme.typography.bodyMedium, color = Fresh.Ink)
                    Text("Removes ${parent.name} and its photos; the new plants keep its name.", style = Small, color = Fresh.InkSoft)
                }
            }
        }
    }

    // In the collection: $ puts it on the Sales shelf, and it leaves the grid, so go back there.
    val listable = state.entry?.takeIf { it.inGrid }
    if (listing && listable != null) {
        AskingPriceDialog(
            title = "Put ${listable.name} up for sale",
            asking = listable.askingPrice,
            confirm = "Put up for sale",
            onSave = { asking ->
                listing = false
                viewModel.setForSale(true, asking)
                onBack()
            },
            onDismiss = { listing = false },
        )
    }
    // On the shelf: change the asking price, or sell it.
    val shelved = state.entry?.takeIf { it.inCollection && it.forSale }
    if (pricing && shelved != null) {
        AskingPriceDialog(
            title = "Asking price for ${shelved.name}",
            asking = shelved.askingPrice,
            confirm = "Save",
            onSave = { asking ->
                pricing = false
                viewModel.setForSale(true, asking)
            },
            onDismiss = { pricing = false },
        )
    }
    if (selling && shelved != null) {
        SoldDialog(
            name = shelved.name,
            asking = shelved.askingPrice,
            onSold = { negotiated ->
                selling = false
                viewModel.sold(negotiated) { kept ->
                    if (kept) {
                        onBack()
                    } else {
                        Toast.makeText(context, "Couldn't save that sale", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { selling = false },
        )
    }

    val movable = state.entry?.takeIf { it.inCollection }
    val here = movable?.location
    if (moving && movable != null && here != null) {
        MoveDialog(
            title = "Move ${movable.name}",
            choices = listOf(here.other),
            initial = here.other,
            today = viewModel.todayDate(),
            onMove = { to, on, note ->
                moving = false
                viewModel.move(to, on, note)
            },
            onDismiss = { moving = false },
        )
    }

    val living = state.entry?.takeIf { it.inCollection }
    if (dying && living != null) {
        DiedDialog(
            name = living.name,
            today = viewModel.todayDate(),
            onSave = { on, note ->
                dying = false
                viewModel.markDied(on, note)
            },
            onDismiss = { dying = false },
        )
    }

    // Deleted from the edit screen: nothing left to show here.
    LaunchedEffect(state) { if (state.loaded && state.entry == null) onBack() }

    Scaffold(containerColor = Fresh.Page) { insets ->
        Column(
            Modifier.padding(insets).padding(horizontal = 16.dp).fillMaxSize().verticalScroll(rememberScrollState()),
        ) {
            val e = state.entry
            // Up for sale: on the Sales shelf, with no Edit, Repot, Breed or sale button.
            val onShelf = e != null && e.inCollection && e.forSale
            TopBar(title = "", onBack = onBack)
            if (e == null) return@Column

            // The plant as one post: header, photo, actions, caption, then its facts, one per line.
            Column(Modifier.fillMaxWidth().clip(PostShape).background(Fresh.Card)) {
                PostHeader(e, onEdit = if (!e.readOnly && !onShelf) onEdit else null)
                Box(Modifier.padding(horizontal = 8.dp)) {
                    PhotoDiary(
                        shots ?: emptyList(),
                        wished = !e.owned,
                        onAdd = null,
                        onEditNote = if (e.readOnly) null else { shot -> editing = shot },
                        cover = e.photo,
                        framed = onShelf,
                        onShare = if (onShelf) {
                            { file -> scope.launch { ShareCard.sharePlantForSale(context, file, e.name, e.askingPrice, shareSubtitle(e)) } }
                        } else {
                            null
                        },
                    )
                }
                PostActions(
                    starred = e.starred,
                    onStar = { viewModel.setStarred(!e.starred) },
                    onAddPhoto = pick.takeUnless { e.readOnly },
                    onShare = if (onShelf) {
                        null
                    } else {
                        { scope.launch { ShareCard.sharePlant(context, e.photo, e.name, shareSubtitle(e)) } }
                    },
                    onMove = if (e.inCollection && e.location != null) ({ moving = true }) else null,
                    onDictionary = e.species.takeIf { it.isNotBlank() }?.let { sp -> { onOpenSpecies(Dictionary.keyOf(sp)) } },
                )
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 18.dp)) {
                    if (e.note.isNotBlank()) {
                        Text(e.note, style = MaterialTheme.typography.bodyLarge, color = Fresh.Ink, modifier = Modifier.padding(bottom = 14.dp))
                    }
                    PostFacts(
                        e,
                        onPrice = if (onShelf) ({ pricing = true }) else null,
                        onUndoDied = { viewModel.undoDied() },
                        onSpecies = { onOpenSpecies(Dictionary.keyOf(e.species)) },
                    )
                    origin?.let { OriginLine(it, onOpenPlant, Modifier.padding(top = 12.dp), died = diedIds) }
                    val info = Encyclopedia.matching(e.name) ?: e.species.takeIf { it.isNotBlank() }?.let(Encyclopedia::matching)
                    if (info != null) {
                        FactLine(Glyphs.Dictionary, "Read about ${info.name}", link = true, onClick = { onOpenEntry(info.id) }, modifier = Modifier.padding(top = 10.dp))
                    }
                }
            }

            PlantList("Children", children, onOpenPlant, Modifier.padding(top = 24.dp))

            MovesSection(
                e.name,
                moves,
                onDelete = if (e.readOnly) null else { move -> viewModel.deleteMove(move.id) },
                modifier = Modifier.padding(top = 4.dp),
            )

            if (onShelf) {
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = { selling = true },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Fresh.Ink, contentColor = Fresh.Page),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    Text("Sold", style = MaterialTheme.typography.labelLarge)
                }
                // Quiet on purpose, but still a real button with a full touch target.
                TextButton(
                    onClick = { viewModel.setForSale(false, e.askingPrice) },
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp).heightIn(min = 44.dp),
                ) {
                    Text("Cancel sale", color = Fresh.InkSoft, fontSize = 14.sp)
                }
            }
            if (e.inGrid) {
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { repotting = true },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = Fresh.Ink, contentColor = Fresh.Page),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        Glyph(Glyphs.Plant, tint = Fresh.Page, size = 20.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Repot", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onBreed,
                        shape = CircleShape,
                        border = BorderStroke(1.5.dp, Fresh.Ink),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        Glyph(Glyphs.Breed, tint = Fresh.Ink, size = 20.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Breed", style = MaterialTheme.typography.labelLarge, color = Fresh.Ink)
                    }
                    // Put it up for sale: a fixed circle beside the two wide buttons.
                    OutlinedButton(
                        onClick = { listing = true },
                        shape = CircleShape,
                        border = BorderStroke(1.5.dp, Fresh.Green),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(56.dp),
                    ) {
                        Glyph(Glyphs.Sale, tint = Fresh.Ink, description = "Put up for sale")
                    }
                }
            }
            if (e.inCollection) {
                // Quiet, at the very end: a plant that died keeps its page.
                TextButton(
                    onClick = { dying = true },
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp).heightIn(min = 44.dp),
                ) {
                    Glyph(Glyphs.Died, tint = Fresh.InkSoft, size = 18.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Mark as died", color = Fresh.InkSoft, fontSize = 14.sp)
                }
            }
            if (!e.owned) {
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = {
                        viewModel.gotIt()
                        Toast.makeText(context, "Welcome home, ${e.name}! 🎉", Toast.LENGTH_SHORT).show()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Fresh.Ink, contentColor = Fresh.Page),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    Text("Got it! 🎉", style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

private val PostShape = RoundedCornerShape(28.dp)

/** The post's head: the plant's title, where it stands now, and Edit. */
@Composable
private fun PostHeader(e: DexEntry, onEdit: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Fresh.Ink)
            val soldOn = e.soldOn
            val diedOn = e.diedOn
            Text(
                when {
                    soldOn != null -> "Sold"
                    diedOn != null -> "Died"
                    e.forSale -> "For sale"
                    e.owned -> e.location?.label ?: "In your collection"
                    else -> "On your wishlist"
                },
                style = Small,
                color = Fresh.InkSoft,
            )
        }
        if (onEdit != null) {
            IconButtonRound(Glyphs.Edit, onClick = onEdit, description = "Edit", container = Fresh.Card, size = 44.dp)
        }
    }
}

/** Under the photo, like a post's row of actions: star, add a photo, share and move; the dictionary at the end. */
@Composable
private fun PostActions(
    starred: Boolean,
    onStar: () -> Unit,
    onAddPhoto: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onMove: (() -> Unit)?,
    onDictionary: (() -> Unit)?,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
        PostAction(
            if (starred) Glyphs.Star else Glyphs.StarOutline,
            if (starred) "Remove star" else "Star",
            tint = if (starred) StarGold else Fresh.Ink,
            onClick = onStar,
        )
        onAddPhoto?.let { PostAction(Glyphs.AddPhoto, "Add a photo", onClick = it) }
        onShare?.let { PostAction(Glyphs.Share, "Share", onClick = it) }
        onMove?.let { PostAction(Glyphs.Move, "Move", onClick = it) }
        Spacer(Modifier.weight(1f))
        onDictionary?.let { PostAction(Glyphs.Dictionary, "Open in the dictionary", onClick = it) }
    }
}

@Composable
private fun PostAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tint: Color = Fresh.Ink, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Glyph(icon, tint = tint, size = 26.dp)
    }
}

/**
 * The plant's facts, each said once on its own line: since when and where, or sold, died or
 * wished; its price; and its care, which opens the species.
 */
@Composable
private fun PostFacts(e: DexEntry, onPrice: (() -> Unit)?, onUndoDied: () -> Unit, onSpecies: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val soldOn = e.soldOn
        val diedOn = e.diedOn
        when {
            soldOn != null -> FactLine(Glyphs.Sold, "Sold on ${soldOn.format(sinceFormat)}")
            diedOn != null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FactLine(Glyphs.Died, "Died on ${diedOn.format(sinceFormat)}", modifier = Modifier.weight(1f))
                    TextButton(onClick = onUndoDied) { Text("Undo", color = Fresh.GreenDeep) }
                }
                if (e.diedNote.isNotBlank()) Text(e.diedNote, style = MaterialTheme.typography.bodyMedium, color = Fresh.InkSoft, modifier = Modifier.padding(start = 30.dp))
            }
            e.owned -> {
                val place = e.location
                val since = e.acquired?.format(sinceFormat)
                FactLine(
                    place?.vector ?: Glyphs.Plant,
                    when {
                        place != null && since != null -> "${place.label} since $since"
                        place != null -> place.label
                        since != null -> "Yours since $since"
                        else -> "In your collection"
                    },
                )
            }
            else -> Dex.price(e.priceLow, e.priceHigh)?.let { FactLine(Glyphs.Sale, "Seen for $it") }
        }
        if (onPrice != null) {
            val since = e.forSaleSince?.format(sinceFormat)
            FactLine(
                Glyphs.Sale,
                (e.askingPrice?.let { "For sale at ${Money.rupiah(it)}" } ?: "For sale, no price set") + (since?.let { ", since $it" } ?: ""),
                link = true,
                onClick = onPrice,
            )
        }
        SpeciesCatalog.find(e.species)?.let { s ->
            FactLine(Glyphs.Light, "${s.sunIcons}  ${s.gritIcons}  ${s.habitat.label}", onClick = onSpecies)
        }
    }
}

/** One fact: a small icon and its words; [link] shows it in green when it opens something. */
@Composable
private fun FactLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    link: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 32.dp),
    ) {
        Glyph(icon, tint = if (link) Fresh.GreenDeep else Fresh.InkSoft, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (link) Fresh.GreenDeep else Fresh.Ink)
    }
}

private val StarGold = Color(0xFFE0A100)

/**
 * Add or edit: photo, name, species and genus, the day you got it, and notes. A new plant
 * starts on its photo, like a new post, then goes on to the rest with the photo small at the
 * top. A delete goes [onDeleted]: back to the list.
 */
@Composable
fun DexEditScreen(
    viewModel: DexEditViewModel,
    onDone: () -> Unit,
    onDeleted: () -> Unit,
    /**
     * The Register page: a Collection | Wish switch, [onSaved] after Save (with whether it was
     * a plant of your own) and [onDone] for ✕, which drops what was started.
     */
    register: Boolean = false,
    onSaved: ((owned: Boolean) -> Unit)? = null,
    /** False while the Register page is off screen: it asks for nothing then. */
    active: Boolean = true,
) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    val owned by viewModel.owned.collectAsStateWithLifecycle()
    val photo by viewModel.photo.collectAsStateWithLifecycle()
    val acquired by viewModel.acquired.collectAsStateWithLifecycle()
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val location by viewModel.location.collectAsStateWithLifecycle()
    val genus by viewModel.genus.collectAsStateWithLifecycle()
    val species by viewModel.species.collectAsStateWithLifecycle()
    val canSave = viewModel.canSave(form, genus)
    var confirmDelete by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val unreadable: (Boolean) -> Unit = { ok ->
        if (!ok) Toast.makeText(context, "Couldn't read that photo", Toast.LENGTH_SHORT).show()
    }

    // Something new starts on the photo step, like a new post.
    val photoFirst = viewModel.isNew
    var onPhotoStep by rememberSaveable { mutableStateOf(photoFirst) }
    var chosen by rememberSaveable { mutableStateOf<Uri?>(null) }
    val frame = remember { FrameState() }
    val save = { viewModel.save { onSaved?.invoke(owned) ?: onDone() } }
    if (photoFirst && onPhotoStep) {
        PhotoStep(
            title = if (owned) "New plant" else "New wish",
            active = active,
            kindSwitch = if (register) { { KindSwitch(owned, viewModel::setOwned) } } else null,
            chosen = chosen,
            onChoose = { chosen = it },
            frame = frame,
            onClose = onDone,
            onSkip = { onPhotoStep = false },
            onNext = { uri ->
                viewModel.changePhoto(uri, frame.square(), unreadable)
                onPhotoStep = false
            },
        )
        return
    }
    BackHandler(enabled = photoFirst) { onPhotoStep = true }

    // Elsewhere a picked photo is framed square first.
    var framing by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberPhotoPicker { uri -> framing = uri }
    framing?.let { uri ->
        FrameDialog(
            listOf(uri),
            onDone = { framed ->
                framing = null
                framed.firstOrNull()?.let { (u, square) -> viewModel.changePhoto(u, square, unreadable) }
            },
            onCancel = { framing = null },
        )
    }

    val speciesFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(photoFirst) {
        if (photoFirst) {
            runCatching { speciesFocus.requestFocus() }
            keyboard?.show()
        }
    }

    Scaffold(containerColor = Fresh.Page) { insets ->
        Column(
            Modifier.padding(insets).padding(horizontal = 20.dp).fillMaxSize().verticalScroll(rememberScrollState()),
        ) {
            TopBar(
                title = when {
                    !viewModel.isNew -> "Edit"
                    owned -> "New plant"
                    else -> "New wish"
                },
                onBack = if (photoFirst) { { onPhotoStep = true } } else onDone,
                actions = {
                    if (photoFirst) {
                        TextButton(onClick = save, enabled = canSave) {
                            Text("Save", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (canSave) Fresh.GreenDeep else Fresh.InkSoft)
                        }
                    }
                },
            )
            if (!loaded) return@Column
            if (register) {
                KindSwitch(owned, viewModel::setOwned, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp))
            }

            if (photoFirst) {
                // The photo small at the top left, the species beside it, like a post's caption.
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier.size(92.dp).clip(RoundedCornerShape(16.dp)).clickable { onPhotoStep = true },
                    ) {
                        DexPhoto(photo, Modifier.matchParentSize(), wished = !owned, side = 480, emojiSize = 32.sp, peek = true)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        SpeciesBox(species, viewModel::setSpecies, Modifier.focusRequester(speciesFocus))
                    }
                }
                NameSuggestions(species, genus, form.species, viewModel::pickSpecies)
                Spacer(Modifier.height(12.dp))
                GenusBox(genus, viewModel::setGenus)
                FullName(form.species)
            } else {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(24.dp)).clickable(onClick = pick),
                    contentAlignment = Alignment.Center,
                ) {
                    DexPhoto(photo, Modifier.matchParentSize(), wished = !owned, side = 1080, emojiSize = 56.sp, peek = true)
                    if (photo == null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)
                                .clip(CircleShape).background(Fresh.Page).padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Glyph(Glyphs.AddPhoto, size = 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Add a photo", style = Small, color = Fresh.Ink)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                SpeciesBox(species, viewModel::setSpecies)
                NameSuggestions(species, genus, form.species, viewModel::pickSpecies)
                Spacer(Modifier.height(12.dp))
                GenusBox(genus, viewModel::setGenus)
                FullName(form.species)
            }
            if (owned) {
                Spacer(Modifier.height(10.dp))
                DateField("Got it on", acquired, viewModel::setAcquired)
                Spacer(Modifier.height(14.dp))
                Text("Lives at", style = Label, color = Fresh.InkSoft, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                if (viewModel.isNew) {
                    LocationPicker(location ?: Location.INDOOR, viewModel::setLocation)
                } else {
                    // Moving is on the plant's page, so every move is logged with its day.
                    location?.let { LocationRow(it, onMove = null) }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                PriceFields(form) { viewModel.update(it) }
            }
            Spacer(Modifier.height(10.dp))
            TextField(
                value = form.note,
                onValueChange = { viewModel.update(form.copy(note = it.take(DexForm.MAX_NOTE))) },
                placeholder = {
                    Text(
                        if (owned) "Notes: where it's from, price, how it's doing…" else "Notes: where to find it, price…",
                        color = Fresh.InkSoft,
                    )
                },
                minLines = 3,
                shape = RoundedCornerShape(20.dp),
                colors = softFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(28.dp))
            Button(
                onClick = save,
                enabled = canSave,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Fresh.Ink,
                    contentColor = Fresh.Page,
                    disabledContainerColor = Fresh.Card,
                    disabledContentColor = Fresh.InkSoft,
                ),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text("Save", style = MaterialTheme.typography.labelLarge)
            }
            if (!viewModel.isNew) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(if (owned) "Remove from collection" else "Remove from wishlist", color = Fresh.Error)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Remove ${form.name.trim()}?") },
            text = { Text("Its photos and notes go too. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; viewModel.delete(onDeleted) }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** When it died, and what happened (optional). It stays, greyed, at the bottom of the collection. */
@Composable
private fun DiedDialog(name: String, today: java.time.LocalDate, onSave: (java.time.LocalDate, String) -> Unit, onDismiss: () -> Unit) {
    var on by rememberSaveable { mutableStateOf(today) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Fresh.Page,
        title = { Text("Mark $name as died?") },
        text = {
            Column {
                Text(
                    "It leaves your collection but keeps its page, photos and history. You can undo this.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Fresh.InkSoft,
                )
                Spacer(Modifier.height(12.dp))
                DateField("Died on", on) { picked -> on = minOf(picked, today) }
                Spacer(Modifier.height(10.dp))
                TextField(
                    value = note,
                    onValueChange = { note = it.take(Dex.MAX_DIED_NOTE) },
                    placeholder = { Text("What happened? e.g. root rot (optional)", color = Fresh.InkSoft) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    colors = softFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(on, note) }) { Text("Mark as died") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Collection | Wish: what the Register page is adding. A floating rounded pill. */
@Composable
internal fun KindSwitch(owned: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(Fresh.Page)
            .padding(4.dp),
    ) {
        listOf(true to "Collection", false to "Wish").forEach { (mine, label) ->
            val on = owned == mine
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (on) Fresh.Page else Fresh.Ink,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (on) Fresh.Ink else Color.Transparent)
                    .clickable { onChange(mine) }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

/** The star, outlined or filled: on a tile's photo, or beside the title on a plant's page ([onPage]). */
@Composable
private fun StarButton(starred: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onPage: Boolean = false) {
    Box(
        modifier
            .size(if (onPage) 48.dp else 36.dp)
            .clip(CircleShape)
            .then(if (onPage) Modifier else Modifier.background(Color.Black.copy(alpha = 0.28f)))
            .clickable(onClickLabel = if (starred) "Remove star" else "Star", onClick = onClick)
            .semantics { contentDescription = if (starred) "Starred" else "Not starred" },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(
            if (starred) Glyphs.Star else Glyphs.StarOutline,
            size = if (onPage) 28.dp else 22.dp,
            tint = when {
                starred -> StarGold
                onPage -> Fresh.InkSoft
                else -> Color.White
            },
        )
    }
}

/** A labelled box with its hint always showing underneath, so it's clear what goes where. */
@Composable
private fun LabelledBox(label: String, value: String, example: String, hint: String, onChange: (String) -> Unit, modifier: Modifier) {
    Text(label, style = Label, color = Fresh.InkSoft, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
    TextField(
        value = value,
        onValueChange = onChange,
        placeholder = { Text(example, color = Fresh.InkSoft, fontStyle = FontStyle.Italic) },
        singleLine = true,
        shape = RoundedCornerShape(20.dp),
        colors = softFieldColors(),
        textStyle = LocalTextStyle.current.copy(fontStyle = FontStyle.Italic),
        modifier = modifier.fillMaxWidth(),
    )
    Text(hint, style = Small, color = Fresh.InkSoft, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
}

/** The species: the second word of the name, which says which plant in its genus. */
@Composable
private fun SpeciesBox(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    LabelledBox(
        label = "Species · optional",
        value = value,
        example = "e.g. asterias",
        hint = "Which plant it is. Written second, in lower case.",
        onChange = onChange,
        modifier = modifier,
    )
}

/** The genus: the first word of the name, the group the plant belongs to. */
@Composable
private fun GenusBox(value: String, onChange: (String) -> Unit) {
    LabelledBox(
        label = "Genus · needed",
        value = value,
        example = "e.g. Astrophytum",
        hint = "Its group. Written first, with a capital.",
        onChange = onChange,
        modifier = Modifier,
    )
}

/** The species papacti knows that fit both boxes; tapping one fills both. Anything else can still be typed. */
@Composable
private fun NameSuggestions(species: String, genus: String, full: String, onPick: (Species) -> Unit) {
    val suggestions = SpeciesCatalog.suggestions(species, genus)
    if (suggestions.isEmpty() || suggestions.any { SpeciesCatalog.normalize(it.name) == SpeciesCatalog.normalize(full) }) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
    ) {
        suggestions.forEach { s ->
            Pill(
                s.name,
                color = Fresh.Pastel,
                textColor = Fresh.GreenDeep,
                modifier = Modifier.clickable { onPick(s) },
            )
        }
    }
}

/** The whole name as it is written and saved, genus first. */
@Composable
private fun FullName(full: String) {
    if (full.isBlank()) return
    Text(
        full,
        style = MaterialTheme.typography.titleMedium,
        fontStyle = FontStyle.Italic,
        color = Fresh.GreenDeep,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp),
    )
}

/**
 * The price you last saw a wish for: one price, or a range (fill both). Digits only; shown
 * back formatted underneath so a missing zero is easy to spot.
 */
@Composable
private fun PriceFields(form: DexForm, onChange: (DexForm) -> Unit) {
    Text("Price seen (optional)", style = Label, color = Fresh.InkSoft, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        PriceField(form.priceLow, "Rp, e.g. 150000", Modifier.weight(1f)) { onChange(form.copy(priceLow = it)) }
        Text("–", style = MaterialTheme.typography.titleMedium, color = Fresh.InkSoft)
        PriceField(form.priceHigh, "up to (optional)", Modifier.weight(1f)) { onChange(form.copy(priceHigh = it)) }
    }
    Dex.price(form.priceLow, form.priceHigh)?.let {
        Text(it, style = Small, color = Fresh.GreenDeep, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
    }
}

@Composable
private fun PriceField(value: Long?, hint: String, modifier: Modifier, onChange: (Long?) -> Unit) {
    TextField(
        value = value?.toString() ?: "",
        onValueChange = { text -> onChange(text.filter(Char::isDigit).take(9).toLongOrNull()) },
        placeholder = { Text(hint, color = Fresh.InkSoft, style = Small) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(20.dp),
        colors = softFieldColors(),
        modifier = modifier,
    )
}
