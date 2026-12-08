package dev.zakyymuh.timebox.ui.plants

import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import dev.zakyymuh.timebox.ui.icons.IconButtonRound
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.plants.Plant
import dev.zakyymuh.timebox.core.plants.PlantCopy
import dev.zakyymuh.timebox.core.plants.PlantRow
import dev.zakyymuh.timebox.core.plants.PlantStatus
import dev.zakyymuh.timebox.core.plants.PlantsOverview
import dev.zakyymuh.timebox.ui.common.Pill
import dev.zakyymuh.timebox.ui.common.AddButton
import dev.zakyymuh.timebox.ui.common.AddButtonClearance
import dev.zakyymuh.timebox.ui.common.RoundButton
import dev.zakyymuh.timebox.ui.common.SectionTitle
import dev.zakyymuh.timebox.ui.common.SoftCard
import dev.zakyymuh.timebox.ui.common.TopBar
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.location.LocationFilter
import dev.zakyymuh.timebox.ui.location.LocationIcon
import dev.zakyymuh.timebox.ui.location.MoveDialog
import dev.zakyymuh.timebox.ui.location.SelectionBar
import dev.zakyymuh.timebox.ui.location.named
import dev.zakyymuh.timebox.ui.theme.Label
import java.time.format.DateTimeFormatter

private val nextDate = DateTimeFormatter.ofPattern("EEEE d MMMM")

/**
 * Shows what matters today, not a calendar: a pastel green card with the big watering
 * button when a plant is due, otherwise when the next watering is. Calendar behind 📅.
 */
@Composable
fun PlantsScreen(
    viewModel: PlantsViewModel,
    onBack: () -> Unit,
    onCalendar: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
    onEncyclopedia: () -> Unit,
) {
    val overview by viewModel.overview.collectAsStateWithLifecycle()
    val place by viewModel.place.collectAsStateWithLifecycle()
    val plants by viewModel.plants.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // Long-press starts picking plants to move, like a gallery.
    var picked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var moving by rememberSaveable { mutableStateOf(false) }
    val selecting = picked.isNotEmpty()
    val context = LocalContext.current
    BackHandler(enabled = selecting) { picked = emptyList() }
    val pick: (Long) -> Unit = { id -> picked = if (id in picked) picked - id else picked + id }

    if (moving && selecting) {
        val at = plants.filter { it.id in picked }.map { it.location }
        MoveDialog(
            title = if (picked.size == 1) "Move 1 plant" else "Move ${picked.size} plants",
            choices = Location.entries,
            initial = if (at.isNotEmpty() && at.all { it == Location.INDOOR }) Location.FARM else Location.INDOOR,
            today = viewModel.todayDate.value,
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

    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    LaunchedEffect(viewModel) {
        viewModel.undo.collect { event ->
            val message = when (event) {
                is PlantUndo.Watered -> PlantCopy.watered(event.name)
                is PlantUndo.Checked -> PlantCopy.checked(event.name)
            }
            val result = snackbar.showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) viewModel.undo(event)
        }
    }

    Scaffold(
        containerColor = Fresh.Page,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = { if (!selecting) AddButton("Add a plant", onAdd) },
    ) { insets ->
        Column(
            modifier = Modifier
                .padding(insets)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            if (selecting) {
                SelectionBar(picked.size, onClose = { picked = emptyList() }, onMove = { moving = true })
                // While picking, a plain list of the filter's plants: tap to pick or unpick.
                plants.forEach { plant -> PickLine(plant, plant.id in picked) { pick(plant.id) } }
                Spacer(Modifier.height(AddButtonClearance))
                return@Column
            }
            TopBar(title = "Plants", onBack = onBack) {
                IconButtonRound(Glyphs.Dictionary, onClick = onEncyclopedia, description = "Dictionary")
                Spacer(Modifier.width(8.dp))
                IconButtonRound(Glyphs.Calendar, onClick = onCalendar, description = "Calendar")
            }
            LocationFilter(place, onPick = viewModel::setPlace, modifier = Modifier.padding(bottom = 12.dp))

            // Cards just watered, still playing their animation before they move down.
            val held = remember { mutableStateMapOf<Long, PlantRow>() }
            var moist by remember { mutableStateOf<PlantRow?>(null) }
            val o = overview ?: return@Column
            val today by viewModel.todayDate.collectAsStateWithLifecycle()
            val act = Actions(
                water = viewModel::water,
                edit = onEdit,
                useInterval = viewModel::useInterval,
                today = today,
                pick = pick,
            )
            when {
                o.isEmpty && held.isEmpty() && place != null -> NothingHere(place!!)
                o.isEmpty && held.isEmpty() -> Empty()
                o.due.isNotEmpty() || held.isNotEmpty() -> DueToday(
                    o, act, held,
                    onWater = { row ->
                        held[row.plant.id] = row
                        viewModel.water(row.plant.id)
                    },
                    onMoist = { moist = it },
                )
                else -> NothingDue(o, act)
            }
            moist?.let { row ->
                MoistDialog(
                    row = row,
                    today = today,
                    onSet = { days ->
                        viewModel.snooze(row.plant.id, days)
                        moist = null
                    },
                    onDismiss = { moist = null },
                )
            }
            Spacer(Modifier.height(AddButtonClearance))
        }
    }
}

@Composable
private fun Empty() {
    SoftCard(modifier = Modifier.padding(top = 8.dp)) {
        Text("No plants yet", style = MaterialTheme.typography.titleLarge, color = Fresh.Ink)
        Text(
            "Tap Add a plant below, with how often it needs water.",
            style = MaterialTheme.typography.bodyMedium,
            color = Fresh.InkSoft,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun NothingHere(place: Location) {
    SoftCard(modifier = Modifier.padding(top = 8.dp)) {
        Text("Nothing at ${place.named}", style = MaterialTheme.typography.titleLarge, color = Fresh.Ink)
        Text(
            "Tap All to see every plant.",
            style = MaterialTheme.typography.bodyMedium,
            color = Fresh.InkSoft,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** One plant while picking: its colour, name and place, ringed when picked. */
@Composable
private fun PickLine(plant: Plant, picked: Boolean, onClick: () -> Unit) {
    SoftCard(
        corner = 20.dp,
        color = if (picked) Fresh.Pastel else Fresh.Card,
        onClick = onClick,
        modifier = Modifier
            .padding(bottom = 10.dp)
            .then(if (picked) Modifier.border(3.dp, Fresh.Green, RoundedCornerShape(20.dp)) else Modifier),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlantDot(plant.colour)
            Spacer(Modifier.width(12.dp))
            Text(
                plant.name,
                style = MaterialTheme.typography.titleMedium,
                color = Fresh.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            LocationIcon(plant.location)
            if (picked) {
                Spacer(Modifier.width(10.dp))
                Glyph(Glyphs.Check, tint = Fresh.GreenDeep, description = "Picked")
            }
        }
    }
}

/** Everything a plant card can do, passed around as one. */
private class Actions(
    val water: (Long) -> Unit,
    val edit: (Long) -> Unit,
    val useInterval: (Long, Int) -> Unit,
    val today: java.time.LocalDate,
    /** Long-press: starts picking plants to move. */
    val pick: (Long) -> Unit,
)

@Composable
private fun DueToday(
    o: PlantsOverview,
    act: Actions,
    held: MutableMap<Long, PlantRow>,
    onWater: (PlantRow) -> Unit,
    onMoist: (PlantRow) -> Unit,
) {
    // A watered card keeps its place (its row from just before) until it lets go.
    val cards = (o.due.filter { it.plant.id !in held } + held.values).sortedWith(
        compareByDescending<PlantRow> { (it.status as? PlantStatus.Due)?.daysLate ?: 0 }.thenBy { it.plant.name },
    )
    cards.forEach { row ->
        key(row.plant.id) {
            DueCard(
                row = row,
                watered = row.plant.id in held,
                today = act.today,
                onWater = { onWater(row) },
                onMoist = { onMoist(row) },
                onEdit = act.edit,
                onPick = act.pick,
                onUseInterval = act.useInterval,
                onSettled = { held.remove(row.plant.id) },
            )
        }
    }
    val upcoming = o.upcoming.filter { it.plant.id !in held }
    if (upcoming.isNotEmpty()) {
        SectionTitle("Next")
        upcoming.forEach { PlantLine(it, act) }
    }
}

@Composable
private fun NothingDue(o: PlantsOverview, act: Actions) {
    val next = o.next ?: return
    SoftCard(modifier = Modifier.padding(top = 8.dp)) {
        Text("Next watering", style = Label, color = Fresh.InkSoft)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                PlantName(next, act.edit, onPick = act.pick)
                Text(
                    next.nextDue?.format(nextDate) ?: "",
                    style = Label,
                    color = Fresh.InkSoft,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    PlantCopy.lastWatered(next.lastWatered, act.today),
                    style = Label,
                    color = Fresh.InkSoft,
                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                )
                Pill(PlantCopy.whenLabel(next.status), color = Fresh.Page)
            }
            WaterEarly(next, act.water)
        }
        IntervalTip(next, act)
    }
    val later = o.upcoming.drop(1)
    if (later.isNotEmpty()) {
        SectionTitle("Later")
        later.forEach { PlantLine(it, act) }
    }
}

/** "You usually water every 8 days — Use 8": learned from history, applied only on tap. */
@Composable
private fun IntervalTip(row: PlantRow, act: Actions) = IntervalTip(row, act.useInterval)

@Composable
internal fun IntervalTip(row: PlantRow, useInterval: (Long, Int) -> Unit) {
    val days = row.suggestedInterval ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 14.dp).fillMaxWidth(),
    ) {
        Text(
            PlantCopy.usually(days),
            style = Label,
            color = Fresh.GreenDeep,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Pill(
            text = PlantCopy.use(days),
            color = Fresh.Green,
            textColor = Color.White,
            modifier = Modifier.clickable { useInterval(row.plant.id, days) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlantName(row: PlantRow, onEdit: (Long) -> Unit, color: Color = Fresh.Ink, onPick: ((Long) -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.combinedClickable(
            onLongClickLabel = onPick?.let { "Select" },
            onClick = { onEdit(row.plant.id) },
            onLongClick = onPick?.let { pick -> { pick(row.plant.id) } },
        ),
    ) {
        PlantDot(row.plant.colour, size = 12.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            row.plant.name,
            style = MaterialTheme.typography.titleLarge,
            color = color,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        LocationIcon(row.plant.location)
    }
}

/** One plant that is not due: name, when, last watered, and a small button for watering early. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlantLine(row: PlantRow, act: Actions) {
    SoftCard(
        corner = 20.dp,
        modifier = Modifier
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onLongClickLabel = "Select",
                onClick = { act.edit(row.plant.id) },
                onLongClick = { act.pick(row.plant.id) },
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlantDot(row.plant.colour)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        row.plant.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Fresh.Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    LocationIcon(row.plant.location)
                }
                Text(
                    "${PlantCopy.interval(row.plant.recurrence)} · ${PlantCopy.whenLabel(row.status)}",
                    style = Label,
                    color = Fresh.InkSoft,
                )
                Text(PlantCopy.lastWatered(row.lastWatered, act.today), style = Label, color = Fresh.InkSoft)
            }
            Spacer(Modifier.width(12.dp))
            WaterEarly(row, act.water)
        }
        IntervalTip(row, act)
    }
}

@Composable
private fun WaterEarly(row: PlantRow, onWater: (Long) -> Unit) {
    IconButtonRound(Glyphs.Water, onClick = { onWater(row.plant.id) }, container = Fresh.Page, tint = Fresh.GreenDeep, description = "Watered ${row.plant.name} early")
}
