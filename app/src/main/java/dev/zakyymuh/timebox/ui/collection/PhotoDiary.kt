package dev.zakyymuh.timebox.ui.collection

import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import dev.zakyymuh.timebox.ui.icons.IconButtonRound
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.timebox.core.collection.DexPhotos
import dev.zakyymuh.timebox.core.collection.DexShot
import dev.zakyymuh.timebox.ui.common.RoundButton
import dev.zakyymuh.timebox.ui.common.softFieldColors
import dev.zakyymuh.timebox.ui.sales.StoryShareButton
import dev.zakyymuh.timebox.ui.sales.saleBorder
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.theme.Small

private val PhotoShape = RoundedCornerShape(28.dp)

/**
 * A plant's photos, newest first: swipe through the big photo. Each note sits in a bubble
 * at the top, popping in the first time its photo is shown. Tap a photo to change its
 * note, make it the default picture or delete it; pinch to zoom. The camera adds a photo.
 * Long-press a photo that isn't the [cover] to make it the default. A plant up for sale is [framed] in
 * rose, and [onShare] puts a round share button in the top-right corner; it gets the file of
 * the photo shown (the cover when there are none).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotoDiary(
    shots: List<DexShot>,
    wished: Boolean,
    onAdd: (() -> Unit)?,
    onEditNote: ((DexShot) -> Unit)?,
    cover: String? = null,
    framed: Boolean = false,
    onShare: ((file: String?) -> Unit)? = null,
    /** Long-press a photo for "Make default"; null when there is nothing to choose. */
    onMakeDefault: ((DexShot) -> Unit)? = null,
) {
    // The photo whose long-press menu is open.
    var menuFor by remember { mutableStateOf<Long?>(null) }
    val pager = rememberPagerState { shots.size }
    // Ids whose bubble already popped, so swiping back does not pop it again.
    val popped = remember { mutableSetOf<Long>() }
    // A photo just added is the newest: show it.
    val newest = shots.firstOrNull()?.id
    LaunchedEffect(newest) { if (newest != null) pager.scrollToPage(0) }

    Column {
        Box(if (framed) Modifier.saleBorder(28.dp) else Modifier) {
            if (shots.isEmpty()) {
                DexPhoto(
                    null,
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(PhotoShape).then(if (onAdd != null) Modifier.clickable(onClick = onAdd) else Modifier),
                    wished = wished,
                    side = 1080,
                    emojiSize = 72.sp,
                )
            } else {
                HorizontalPager(state = pager, key = { shots[it].id }, pageSpacing = 12.dp) { page ->
                    val shot = shots[page]
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(PhotoShape)
                            .then(
                                if (onEditNote != null || onMakeDefault != null) {
                                    Modifier.combinedClickable(
                                        onClick = { onEditNote?.invoke(shot) },
                                        onLongClick = if (onMakeDefault != null && shots.size > 1 && shot.file != cover) ({ menuFor = shot.id }) else null,
                                        onLongClickLabel = "Make default",
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        DexPhoto(shot.file, Modifier.matchParentSize().pinchToZoom(), wished = wished, side = 1080, emojiSize = 72.sp, peek = true)
                        DropdownMenu(
                            expanded = menuFor == shot.id,
                            onDismissRequest = { menuFor = null },
                            containerColor = Fresh.Page,
                        ) {
                            DropdownMenuItem(
                                text = { Text("Make default") },
                                leadingIcon = { Glyph(Glyphs.Star, size = 20.dp) },
                                onClick = {
                                    menuFor = null
                                    onMakeDefault?.invoke(shot)
                                },
                            )
                        }
                        if (shot.note.isNotBlank()) {
                            NoteBubble(
                                shot,
                                showing = pager.currentPage == page,
                                popped = popped,
                                // Clear of the share button when there is one.
                                modifier = Modifier.align(Alignment.TopCenter)
                                    .padding(top = 16.dp, start = if (onShare != null) 68.dp else 24.dp, end = if (onShare != null) 68.dp else 24.dp),
                            )
                        }
                    }
                }
            }
            if (onAdd != null) {
                IconButtonRound(
                    Glyphs.AddPhoto,
                    onClick = onAdd,
                    container = Fresh.Page,
                    description = "Add a photo",
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                )
            }
            if (onShare != null) {
                StoryShareButton(
                    onClick = { onShare(shots.getOrNull(pager.currentPage)?.file ?: cover) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                )
            }
        }
        if (shots.isNotEmpty()) {
            val page = pager.currentPage.coerceIn(0, shots.lastIndex)
            if (shots.size > 1) Dots(shots.size, page, Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp))
            Text(
                DexPhotos.caption(shots[page].takenOn, page, shots.size),
                style = Small,
                color = Fresh.InkSoft,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp),
            )
        }
    }
}

/** The note, in a rounded bubble with a white border. It pops in once, then stays still. */
@Composable
private fun NoteBubble(shot: DexShot, showing: Boolean, popped: MutableSet<Long>, modifier: Modifier) {
    val scale = remember(shot.id) { Animatable(if (shot.id in popped) 1f else 0f) }
    LaunchedEffect(shot.id, showing) {
        if (showing && shot.id !in popped) {
            popped += shot.id
            scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 320f))
        }
    }
    Text(
        shot.note,
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = scale.value.coerceIn(0f, 1f)
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            }
            .background(Fresh.Ink.copy(alpha = 0.72f), RoundedCornerShape(50))
            .border(2.dp, Color.White, RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun Dots(count: Int, selected: Int, modifier: Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = modifier) {
        repeat(count) { i ->
            Box(Modifier.size(if (i == selected) 8.dp else 6.dp).background(if (i == selected) Fresh.Ink else Fresh.InkSoft.copy(alpha = 0.35f), CircleShape))
        }
    }
}

/** Asks for a photo's short note: for a just-picked photo, or to change one ([initial]). Optional. */
@Composable
fun PhotoNoteDialog(
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    initial: String = "",
    title: String = "Add a note",
    confirm: String = "Save photo",
    hint: String? = null,
    /** Shown as "Delete photo" under the note, for a photo already in the diary. */
    onDelete: (() -> Unit)? = null,
    /** Shown as "Make default picture", for a diary photo that is not the cover yet. */
    onMakeDefault: (() -> Unit)? = null,
    /** Shown as a round share button beside the title, for a diary photo. */
    onShare: (() -> Unit)? = null,
) {
    var note by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Fresh.Page,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f))
                onShare?.let { ShareButton(it) }
            }
        },
        text = {
            Column {
                TextField(
                    value = note,
                    onValueChange = { note = it.take(DexPhotos.MAX_NOTE) },
                    placeholder = { Text("e.g. first new leaf!", color = Fresh.InkSoft) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    colors = softFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                hint?.let {
                    Text(it, style = Small, color = Fresh.InkSoft, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                }
                Text(
                    "${note.length}/${DexPhotos.MAX_NOTE}, optional",
                    style = Small,
                    color = Fresh.InkSoft,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                )
                onMakeDefault?.let {
                    TextButton(onClick = it, modifier = Modifier.padding(top = 10.dp)) {
                        Glyph(Glyphs.Star, tint = Fresh.Ink, size = 18.dp)
                        androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 8.dp))
                        Text("Make default picture", color = Fresh.GreenDeep)
                    }
                }
                onDelete?.let {
                    TextButton(onClick = it, modifier = Modifier.padding(top = if (onMakeDefault != null) 0.dp else 10.dp)) {
                        Text("Delete photo", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(note) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A pastel circle with the share mark: three dots joined by two lines. */
@Composable
private fun ShareButton(onClick: () -> Unit) {
    val ink = Fresh.GreenDeep
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Fresh.Pastel)
            .clickable(onClickLabel = "Share this photo", onClick = onClick)
            .semantics { contentDescription = "Share this photo" },
    ) {
        Canvas(Modifier.size(22.dp)) {
            val dot = size.minDimension * 0.15f
            val top = Offset(size.width * 0.78f, size.height * 0.2f)
            val mid = Offset(size.width * 0.22f, size.height * 0.5f)
            val bottom = Offset(size.width * 0.78f, size.height * 0.8f)
            val line = size.minDimension * 0.09f
            drawLine(ink, mid, top, strokeWidth = line, cap = StrokeCap.Round)
            drawLine(ink, mid, bottom, strokeWidth = line, cap = StrokeCap.Round)
            listOf(top, mid, bottom).forEach { drawCircle(ink, radius = dot, center = it) }
        }
    }
}
