package dev.zakyymuh.timebox.ui.collection

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableStateOf
import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.collection.DexOrigin
import dev.zakyymuh.timebox.core.collection.Lineage
import dev.zakyymuh.timebox.ui.common.SoftCard
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.theme.Label
import dev.zakyymuh.timebox.ui.theme.Small

/**
 * "Repotted from Kikko" or "From a cross of Kikko and Hakuun", a line in a plant's post. A
 * parent still in the collection opens its page; one that left shows its kept name, greyed.
 */
@Composable
fun OriginLine(origin: DexOrigin, onOpenPlant: (Long) -> Unit, modifier: Modifier = Modifier, died: Set<Long> = emptySet()) {
    Column(modifier) {
        Text(
            if (origin.fatherName == null) "Repotted from" else "From a cross of",
            style = Small,
            color = Fresh.InkSoft,
        )
        ParentLink(origin.motherName.withDied(origin.motherId, died), origin.motherId, onOpenPlant)
        origin.fatherName?.let { father ->
            Text("and", style = Small, color = Fresh.InkSoft)
            ParentLink(father.withDied(origin.fatherId, died), origin.fatherId, onOpenPlant)
        }
    }
}

/** "Kikko (died)" for a parent that died. */
private fun String.withDied(id: Long?, died: Set<Long>): String = if (id != null && id in died) "$this (died)" else this

@Composable
private fun ParentLink(name: String, id: Long?, onOpenPlant: (Long) -> Unit) {
    Text(
        text = name,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = if (id != null) Fresh.GreenDeep else Fresh.InkSoft,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .then(if (id != null) Modifier.clickable(onClickLabel = "Open $name") { onOpenPlant(id) } else Modifier)
            .padding(vertical = 4.dp),
    )
}

/** A titled list of plants, each opening its page. Nothing shows when [plants] is empty. */
@Composable
fun PlantList(title: String, plants: List<DexEntry>, onOpenPlant: (Long) -> Unit, modifier: Modifier = Modifier) {
    if (plants.isEmpty()) return
    Column(modifier) {
        Text("$title, ${plants.size}", style = Label, color = Fresh.InkSoft, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            plants.forEach { p ->
                SoftCard(corner = 20.dp, onClick = { onOpenPlant(p.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DexPhoto(p.photo, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)), side = 160, emojiSize = 20.sp, peek = true)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (p.died) "${p.name} (died)" else p.name, style = MaterialTheme.typography.titleMedium, color = Fresh.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            gotOn(p).takeIf { it.isNotBlank() }?.let { Text(it, style = Label, color = Fresh.InkSoft) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The children folded into one row: "Children", then up to three small photos overlapping
 * each other and "+N" for the rest. Tapping it opens the list, plain rows with no card.
 */
@Composable
fun ChildrenStack(plants: List<DexEntry>, onOpenPlant: (Long) -> Unit, modifier: Modifier = Modifier) {
    if (plants.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .clickable(onClickLabel = if (open) "Hide children" else "Show children") { open = !open }
                .heightIn(min = 48.dp).padding(horizontal = 4.dp),
        ) {
            Text("Children", style = MaterialTheme.typography.titleMedium, color = Fresh.Ink)
            Spacer(Modifier.width(12.dp))
            Box {
                plants.take(3).forEachIndexed { i, p ->
                    DexPhoto(
                        p.photo,
                        Modifier.padding(start = (i * 22).dp).size(34.dp)
                            .border(2.dp, Fresh.Page, CircleShape).clip(CircleShape),
                        side = 120,
                        emojiSize = 14.sp,
                        peek = true,
                    )
                }
            }
            if (plants.size > 3) {
                Text("+${plants.size - 3}", style = Small, color = Fresh.InkSoft, modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.weight(1f))
            Glyph(if (open) Glyphs.Collapse else Glyphs.Expand, tint = Fresh.Ink)
        }
        if (open) {
            plants.forEach { p ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .clickable { onOpenPlant(p.id) }.padding(horizontal = 4.dp, vertical = 6.dp),
                ) {
                    DexPhoto(p.photo, Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)), side = 160, emojiSize = 18.sp, peek = true)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (p.died) "${p.name} (died)" else p.name, style = MaterialTheme.typography.bodyLarge, color = Fresh.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        gotOn(p).takeIf { it.isNotBlank() }?.let { Text(it, style = Small, color = Fresh.InkSoft) }
                    }
                }
            }
        }
    }
}

/**
 * Asks how many plants to add, 1 to [Lineage.MAX_COUNT], starting at [initial]. [extra]
 * sits under the count, e.g. a choice to remove the old pot.
 */
@Composable
fun CountDialog(
    title: String,
    text: String,
    confirm: (Int) -> String,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
    initial: Int = 5,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    var count by rememberSaveable { mutableIntStateOf(Lineage.count(initial)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Fresh.Page,
        title = { Text(title) },
        text = {
            Column {
                Text(text, style = MaterialTheme.typography.bodyMedium, color = Fresh.InkSoft)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                ) {
                    StepButton("−", enabled = count > 1) { count = Lineage.count(count - 1) }
                    Text(
                        "$count",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = Fresh.Ink,
                        modifier = Modifier.padding(horizontal = 28.dp),
                    )
                    StepButton("+", enabled = count < Lineage.MAX_COUNT) { count = Lineage.count(count + 1) }
                }
                extra()
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(count) }) { Text(confirm(count)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.headlineSmall,
        color = if (enabled) Fresh.Ink else Fresh.InkSoft.copy(alpha = 0.4f),
        modifier = Modifier
            .clip(CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 6.dp),
    )
}
