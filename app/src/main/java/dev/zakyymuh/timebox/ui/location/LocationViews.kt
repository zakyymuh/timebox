package dev.zakyymuh.timebox.ui.location

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import dev.zakyymuh.timebox.ui.icons.IconButtonRound
import dev.zakyymuh.timebox.ui.icons.vector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.location.Move
import dev.zakyymuh.timebox.core.location.Moves
import dev.zakyymuh.timebox.ui.common.DateField
import dev.zakyymuh.timebox.ui.common.Pill
import dev.zakyymuh.timebox.ui.common.RoundButton
import dev.zakyymuh.timebox.ui.common.SectionTitle
import dev.zakyymuh.timebox.ui.common.SoftCard
import dev.zakyymuh.timebox.ui.common.softFieldColors
import dev.zakyymuh.timebox.ui.plants.Choice
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.theme.Small
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val moveDate = DateTimeFormatter.ofPattern("d MMM yyyy")

/** "Indoor", as a chip or a button reads it; the icon is drawn beside it. */
val Location.named: String get() = label

/** All, Indoor, Farm. [selected] null is All. */
@Composable
fun LocationFilter(selected: Location?, onPick: (Location?) -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.horizontalScroll(rememberScrollState()),
    ) {
        Choice("All", selected = selected == null) { onPick(null) }
        Location.entries.forEach { place -> Choice(place.named, selected = selected == place, icon = place.vector) { onPick(place) } }
    }
}

/** The plant's place as one small icon; nothing for a plant with no place (a wish). */
@Composable
fun LocationIcon(location: Location?, modifier: Modifier = Modifier) {
    if (location == null) return
    Glyph(location.vector, modifier, tint = Fresh.InkSoft, size = 16.dp, description = location.label)
}

/**
 * Stands in for the top bar while plants are picked, the way a gallery does: ✕ stops,
 * the count, and Move to… once something is picked.
 */
@Composable
fun SelectionBar(count: Int, onClose: () -> Unit, onMove: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp),
    ) {
        IconButtonRound(Glyphs.Close, onClick = onClose, description = "Stop selecting")
        Spacer(Modifier.width(14.dp))
        Text(
            "$count selected",
            style = MaterialTheme.typography.headlineMedium,
            color = Fresh.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (count > 0) {
            Pill(
                "Move to…",
                color = Fresh.Ink,
                textColor = Fresh.Page,
                modifier = Modifier.clickable(onClick = onMove),
            )
        }
    }
}

/**
 * Where to, the day (today unless changed) and a note. A single move offers only the other
 * place; a bulk move offers both, starting at [initial].
 */
@Composable
fun MoveDialog(
    title: String,
    choices: List<Location>,
    initial: Location,
    today: LocalDate,
    onMove: (to: Location, on: LocalDate, note: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var to by rememberSaveable { mutableStateOf(initial) }
    var on by rememberSaveable { mutableStateOf(today) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Fresh.Page,
        title = { Text(title) },
        text = {
            Column {
                if (choices.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { place -> Choice(place.named, selected = to == place, icon = place.vector) { to = place } }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                DateField("Moved on", on) { on = it }
                Spacer(Modifier.height(10.dp))
                TextField(
                    value = note,
                    onValueChange = { note = it.take(Moves.MAX_NOTE) },
                    placeholder = { Text("Note, e.g. rainy season (optional)", color = Fresh.InkSoft) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    colors = softFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onMove(to, on, note) }) { Text("Move to ${to.named}") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Where it is now, and a button that moves it to the other place. [onMove] null: read only. */
@Composable
fun LocationRow(location: Location, onMove: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clip(CircleShape).background(Fresh.Card).padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Glyph(location.vector, size = 16.dp)
            Spacer(Modifier.width(6.dp))
            Text(location.named, style = Small, color = Fresh.Ink)
        }
        if (onMove != null) {
            Pill(
                "Move to ${location.other.named}",
                color = Fresh.Ink,
                textColor = Fresh.Page,
                modifier = Modifier.clickable(onClick = onMove),
            )
        }
    }
}

/**
 * The move log, newest first. Every line but the registration has a ✕ that takes it back,
 * after asking; [onDelete] null hides them (a sold plant's page is read only).
 */
@Composable
fun MovesSection(name: String, moves: List<Move>, onDelete: ((Move) -> Unit)?, modifier: Modifier = Modifier) {
    if (moves.isEmpty()) return
    var deleting by remember { mutableStateOf<Move?>(null) }
    Column(modifier) {
        SectionTitle("Moves")
        moves.forEach { move ->
            SoftCard(corner = 20.dp, modifier = Modifier.padding(bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(move.location.vector, size = 24.dp, description = move.location.label)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (move.registered) "Registered at ${move.location.label}" else "Moved to ${move.location.label}",
                            style = MaterialTheme.typography.titleMedium,
                            color = Fresh.Ink,
                        )
                        Text(move.movedOn.format(moveDate), style = Small, color = Fresh.InkSoft)
                        if (move.note.isNotBlank()) Text(move.note, style = Small, color = Fresh.InkSoft)
                    }
                    if (onDelete != null && Moves.canDelete(move)) {
                        IconButtonRound(Glyphs.Close, onClick = { deleting = move }, container = Fresh.Page, size = 36.dp, description = "Delete this move")
                    }
                }
            }
        }
    }
    deleting?.let { move ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Fresh.Page,
            title = { Text("Delete this move?") },
            text = { Text("$name goes back to where it was before.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    onDelete?.invoke(move)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** A new plant's place: Indoor or Farm. */
@Composable
fun LocationPicker(selected: Location, onPick: (Location) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Location.entries.forEach { place -> Choice(place.named, selected = selected == place, icon = place.vector) { onPick(place) } }
    }
}
