package dev.zakyymuh.timebox.ui.dictionary

import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import dev.zakyymuh.timebox.ui.icons.IconButtonRound
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zakyymuh.timebox.core.dictionary.Care
import dev.zakyymuh.timebox.core.dictionary.DictionaryRow
import dev.zakyymuh.timebox.core.dictionary.Habitat
import dev.zakyymuh.timebox.core.dictionary.Humidity
import dev.zakyymuh.timebox.core.dictionary.Species
import dev.zakyymuh.timebox.core.plants.Encyclopedia
import dev.zakyymuh.timebox.core.plants.PlantInfo
import dev.zakyymuh.timebox.ui.collection.PlantList
import dev.zakyymuh.timebox.ui.common.RoundButton
import dev.zakyymuh.timebox.ui.common.SectionTitle
import dev.zakyymuh.timebox.ui.common.SoftCard
import dev.zakyymuh.timebox.ui.common.TopBar
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.theme.Label
import dev.zakyymuh.timebox.ui.theme.Small

/** "☀️☀️  🪨🪨🪨  Desert, low humidity": a species' care on one line; the suns and rocks are its ratings. */
internal val Species.careLine: String
    get() = "$sunIcons  $gritIcons  ${habitat.label}, ${humidity.label.lowercase()} humidity"

/**
 * The one species place: every species in the collection A to Z, with its care, then the
 * guides and the encyclopedia write-ups none of them link to. ? explains the icons.
 */
@Composable
fun DictionaryScreen(
    viewModel: DictionaryViewModel,
    onBack: () -> Unit,
    onOpenSpecies: (String) -> Unit,
    onOpenEntry: (String) -> Unit,
) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    var info by rememberSaveable { mutableStateOf(false) }
    if (info) CareInfoDialog { info = false }

    Page {
        TopBar(title = "Dictionary", onBack = onBack) {
            IconButtonRound(Glyphs.Help, onClick = { info = true }, size = 40.dp, description = "What the icons mean")
        }
        val all = rows ?: return@Page
        SectionTitle("Your species, ${all.size}", Modifier.padding(top = 0.dp))
        if (all.isEmpty()) {
            Text(
                "Give your plants a species and they show up here, with how to keep them.",
                style = MaterialTheme.typography.bodyMedium,
                color = Fresh.InkSoft,
            )
        }
        all.forEach { row -> SpeciesCard(row) { onOpenSpecies(row.key) } }

        val (plants, guides) = Encyclopedia.entries.partition { it.keywords.isNotEmpty() }
        SectionTitle("Guides")
        EntryCards(guides, onOpenEntry)
        val linked = all.mapNotNull { linkedEntry(it)?.id }.toSet()
        val more = plants.filter { it.id !in linked }
        if (more.isNotEmpty()) {
            SectionTitle("More to read")
            EntryCards(more, onOpenEntry)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** A species' encyclopedia write-up: the one it names, or one its name matches. */
private fun linkedEntry(row: DictionaryRow): PlantInfo? =
    row.species?.encyclopediaId?.let(Encyclopedia::byId) ?: Encyclopedia.matching(row.name)

@Composable
private fun SpeciesCard(row: DictionaryRow, onClick: () -> Unit) {
    SoftCard(corner = 20.dp, onClick = onClick, modifier = Modifier.padding(bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.titleMedium, color = Fresh.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    row.species?.careLine ?: "Not in papacti yet",
                    style = Label,
                    color = if (row.species != null) Fresh.GreenDeep else Fresh.InkSoft,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (row.counts.isNotBlank()) {
                    Text(row.counts, style = Small, color = Fresh.InkSoft, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Glyph(Glyphs.Forward, tint = Fresh.InkSoft)
        }
    }
}

@Composable
private fun EntryCards(entries: List<PlantInfo>, onOpen: (String) -> Unit) {
    entries.forEach { entry ->
        SoftCard(corner = 20.dp, onClick = { onOpen(entry.id) }, modifier = Modifier.padding(bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium, color = Fresh.Ink)
                    Text(entry.summary, style = MaterialTheme.typography.bodyMedium, color = Fresh.InkSoft, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.width(12.dp))
                Glyph(Glyphs.Forward, tint = Fresh.InkSoft)
            }
        }
    }
}

/** One species: its care, your plants of it, and its write-up if there is one. */
@Composable
fun SpeciesScreen(
    viewModel: SpeciesViewModel,
    onBack: () -> Unit,
    onOpenPlant: (Long) -> Unit,
    onOpenEntry: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var info by rememberSaveable { mutableStateOf(false) }
    if (info) CareInfoDialog { info = false }

    Page {
        TopBar(title = "Species", onBack = onBack) {
            IconButtonRound(Glyphs.Help, onClick = { info = true }, size = 40.dp, description = "What the icons mean")
        }
        if (!state.loaded) return@Page
        val row = state.row
        if (row == null) {
            Text("No plant has this species any more.", style = MaterialTheme.typography.bodyLarge, color = Fresh.InkSoft)
            return@Page
        }
        Text(row.name, style = MaterialTheme.typography.headlineLarge, color = Fresh.Ink)
        if (row.counts.isNotBlank()) Text(row.counts, style = Label, color = Fresh.InkSoft, modifier = Modifier.padding(top = 4.dp))

        val s = row.species
        if (s == null) {
            SoftCard(corner = 20.dp, modifier = Modifier.padding(top = 16.dp)) {
                Text("Not in papacti yet", style = MaterialTheme.typography.titleMedium, color = Fresh.Ink)
                Text(
                    "There are no care notes for this species yet. Check the spelling on the plant's Edit page: the species field suggests the ones papacti knows.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Fresh.InkSoft,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        } else {
            Text(s.note, style = MaterialTheme.typography.bodyLarge, color = Fresh.Ink, modifier = Modifier.padding(top = 14.dp))
            CareCard(Glyphs.Light, "Sun  ${s.sunIcons}", Care.sun(s.sun))
            CareCard(Glyphs.Soil, "Soil, ${s.mineral}% mineral  ${s.gritIcons}", "${s.mix}.\n${Care.grit(s.grit)}")
            CareCard(Glyphs.Habitat, s.habitat.label, s.habitat.about)
            CareCard(Glyphs.Water, "${s.humidity.label} humidity", humidityAbout(s.humidity))
            if (s.genusLevel) {
                Text(
                    "Care for the ${s.genus} family as a whole; a named species may differ a little.",
                    style = Small,
                    color = Fresh.InkSoft,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }

        PlantList("Your plants", state.plants, onOpenPlant, Modifier.padding(top = 20.dp))

        linkedEntry(row)?.let { entry ->
            SoftCard(color = Fresh.Pastel, corner = 20.dp, onClick = { onOpenEntry(entry.id) }, modifier = Modifier.padding(top = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(Glyphs.Dictionary, tint = Fresh.GreenDeep)
                    Spacer(Modifier.width(10.dp))
                    Text("Read about ${entry.name}", style = MaterialTheme.typography.titleMedium, color = Fresh.GreenDeep)
                }
                Text("Forms, fun facts and sources", style = Label, color = Fresh.GreenDeep.copy(alpha = 0.75f))
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

private fun humidityAbout(h: Humidity): String = when (h) {
    Humidity.LOW -> "Dry air suits it. In Jakarta's humid air give it good airflow and let the soil dry fully."
    Humidity.MEDIUM -> "Ordinary room or garden air is fine."
    Humidity.HIGH -> "Likes moist air while growing: outdoors in the shade, or grouped with other plants."
}

@Composable
private fun CareCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String) {
    SoftCard(color = Fresh.Pastel, corner = 20.dp, modifier = Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, tint = Fresh.GreenDeep, size = 20.dp)
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = Fresh.GreenDeep)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Fresh.GreenDeep, modifier = Modifier.padding(top = 6.dp))
    }
}

/** The ? card: what the suns, rocks, types and humidity mean. */
@Composable
private fun CareInfoDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Fresh.Page,
        title = { Text("Information") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                InfoHeading("Sun")
                Care.sunLevels.forEach { (icons, text) -> InfoLine(icons, text) }
                InfoHeading("Soil")
                Care.gritLevels.forEach { (icons, text) -> InfoLine(icons, text) }
                InfoHeading("Type")
                Habitat.entries.forEach { InfoLine(it.label, it.about) }
                InfoHeading("Humidity")
                Humidity.entries.forEach { InfoLine(it.label, humidityAbout(it)) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close", color = Fresh.GreenDeep) } },
    )
}

@Composable
private fun InfoHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = Fresh.Ink, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
}

@Composable
private fun InfoLine(lead: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(lead, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = Fresh.Ink)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Fresh.InkSoft)
    }
}

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) {
    Scaffold(containerColor = Fresh.Page) { insets ->
        Column(
            Modifier.padding(insets).padding(horizontal = 20.dp).fillMaxSize().verticalScroll(rememberScrollState()),
            content = content,
        )
    }
}
