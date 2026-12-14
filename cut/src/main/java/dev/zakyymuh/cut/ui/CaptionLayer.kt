package dev.zakyymuh.cut.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.cut.CaptionRender
import dev.zakyymuh.cut.EditorViewModel
import dev.zakyymuh.cut.Listening
import dev.zakyymuh.timebox.core.cut.Captions
import dev.zakyymuh.timebox.core.cut.ExportSpec
import dev.zakyymuh.timebox.ui.theme.Fresh
import kotlin.math.roundToInt

private val INK = Color(0xFF2A2C31)
private val HIGHLIGHTS = listOf(0xFFFDE047, 0xFF6CC24A, 0xFF5B8DEF, 0xFFFF5A36, 0xFFE879F9, 0xFFFFFFFF)

/** The caption line at the playhead, drawn from the same bitmap the export uses. Tap selects captions. */
@Composable
fun CaptionLayer(editor: EditorViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val k = wPx / ExportSpec.WIDTH
        // Derived, so playback only recomposes this when the line or the spoken word changes.
        val now by remember(editor) {
            derivedStateOf {
                val ms = editor.positionMs
                Captions.at(editor.captions, ms)?.let { it to it.spokenAt(ms) }
            }
        }
        val (line, spoken) = now ?: return@BoxWithConstraints
        val style = editor.captionStyle
        val bmp = CaptionRender.bitmap(context, line, spoken, style) ?: return@BoxWithConstraints
        val image = remember(bmp) { bmp.asImageBitmap() }
        val bw = bmp.width * k
        val bh = bmp.height * k
        val cy = style.y * hPx
        Box(
            Modifier
                .offset { IntOffset(((wPx - bw) / 2).roundToInt(), (cy - bh / 2).roundToInt()) }
                .requiredSize(with(density) { bw.toDp() }, with(density) { bh.toDp() })
                .then(if (editor.captionsSelected) Modifier.border(BorderStroke(1.5.dp, Color.White), RoundedCornerShape(4.dp)) else Modifier)
                .pointerInput(line.id) { detectTapGestures { editor.selectCaptions(line.id) } },
        ) {
            Image(image, contentDescription = line.text, modifier = Modifier.fillMaxSize())
        }
    }
}

/** "Listening to your clips…" while Moonshine works, or why it couldn't. */
@Composable
fun ListeningOverlay(editor: EditorViewModel) {
    val state = editor.listening
    if (state == Listening.Idle) return
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(28.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Fresh.Card)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(Fresh.Pastel),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ClosedCaption, null, tint = Fresh.Green, modifier = Modifier.size(32.dp)) }
            Text("Auto captions · English", color = Fresh.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            when (state) {
                is Listening.Busy -> {
                    Text(state.step, color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 4.dp))
                    val p = state.progress
                    if (p != null) {
                        LinearProgressIndicator(progress = { p }, color = Fresh.Green, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp).fillMaxWidth())
                        val total = editor.totalMs
                        Text("${clock((p * total).toLong())} of ${clock(total)} · offline · on this phone", color = Fresh.InkSoft, fontSize = 13.sp)
                    } else {
                        LinearProgressIndicator(color = Fresh.Green, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp).fillMaxWidth())
                    }
                    OutlinedButton(onClick = editor::cancelListening, modifier = Modifier.padding(top = 12.dp)) { Text("Cancel", color = Fresh.Ink) }
                }
                is Listening.Failed -> {
                    Text("No captions", color = Fresh.Error, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 4.dp))
                    Text(state.message, color = Fresh.Ink, modifier = Modifier.padding(vertical = 12.dp))
                    OutlinedButton(onClick = editor::closeListening) { Text("Close", color = Fresh.Ink) }
                }
                Listening.Idle -> Unit
            }
        }
    }
}

/**
 * Edit: every line with its start time. Tap a line to jump there and retype it in place;
 * its time is shared evenly between the new words. Split here cuts at the cursor.
 */
@Composable
fun CaptionEditSheet(editor: EditorViewModel) {
    val lines = editor.captions
    // A line is always open: the one at the playhead, else the next one, else the first.
    var active by remember {
        mutableLongStateOf(
            (Captions.at(lines, editor.positionMs) ?: lines.firstOrNull { it.startMs >= editor.positionMs } ?: lines.firstOrNull())?.id ?: -1L,
        )
    }
    // Bumped by split and merge, so the open field reloads its words.
    var rev by remember { mutableIntStateOf(0) }
    // The line being retyped. It reloads when another line opens, or after split or merge.
    var field by remember(active, rev) {
        val text = lines.firstOrNull { it.id == active }?.text.orEmpty()
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    val listState = rememberLazyListState()
    val activeIndex = lines.indexOfFirst { it.id == active }
    // Keep the open line in view (also after a split or merge moves it).
    LaunchedEffect(active, rev) {
        if (activeIndex >= 0) listState.animateScrollToItem(activeIndex)
    }
    SheetCard {
        SheetHeader("Captions", "${lines.size} lines", editor::closeCaptionSheet)
        // The line tools stay here, above the list, so the keyboard never hides them.
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallChip(Icons.Rounded.ContentCut, "Split here", enabled = activeIndex >= 0) {
                // Split before the first word that the cursor isn't past.
                val before = field.text.substring(0, field.selection.start.coerceIn(0, field.text.length))
                val at = before.split(Regex("\\s+")).count { it.isNotEmpty() }
                if (editor.splitCaption(active, at)) rev++
            }
            SmallChip(Icons.Rounded.VerticalAlignTop, "Merge ↑", enabled = activeIndex > 0) {
                active = editor.mergeCaptionUp(active)
                rev++
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(lines, key = { _, c -> c.id }) { _, c ->
                val on = c.id == active
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .then(if (on) Modifier.border(2.dp, Fresh.Green, RoundedCornerShape(12.dp)) else Modifier)
                        .clickable {
                            active = c.id
                            editor.pause()
                            editor.seekTo(c.startMs)
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Row {
                        Text(
                            fine(c.startMs).dropLast(1),
                            color = Fresh.InkSoft,
                            fontSize = 11.5.sp,
                            modifier = Modifier.width(48.dp).padding(top = 2.dp),
                        )
                        if (!on) {
                            Text(c.text.ifBlank { "…" }, color = INK, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        } else {
                            val focus = remember { FocusRequester() }
                            LaunchedEffect(c.id) { runCatching { focus.requestFocus() } }
                            BasicTextField(
                                value = field,
                                onValueChange = {
                                    field = it
                                    editor.retypeCaption(c.id, it.text)
                                },
                                textStyle = TextStyle(color = INK, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                                cursorBrush = SolidColor(Fresh.Green),
                                modifier = Modifier.weight(1f).focusRequester(focus),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Style for all captions: font or a dark box, colours, highlight, position, words per line. */
@Composable
fun CaptionStyleSheet(editor: EditorViewModel) {
    val st = editor.captionStyle
    fun set(change: (dev.zakyymuh.timebox.core.cut.CaptionStyle) -> dev.zakyymuh.timebox.core.cut.CaptionStyle) =
        editor.changeCaptionStyle(change(editor.captionStyle))
    SheetCard {
        SheetHeader("Caption style", null, editor::closeCaptionSheet)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FONTS.forEachIndexed { i, family ->
                Option(st.font == i, onClick = { set { it.copy(font = i) } }) {
                    Text("Aa", fontFamily = family, fontSize = if (i == 1 || i == 3) 20.sp else 16.sp, color = INK)
                }
            }
            Box(Modifier.width(1.dp).height(26.dp).background(Color(0xFFD5D7DB)))
            Option(st.box, fill = INK, onClick = { set { it.copy(box = !it.box) } }) {
                Text("A", fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
        }
        Label("Text · Highlight")
        Dots(COLORS, st.color) { c -> set { it.copy(color = c) } }
        Dots(HIGHLIGHTS, st.highlight) { c -> set { it.copy(highlight = c, highlightOn = true) } }
        Row(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Highlight the spoken word", color = INK, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(
                checked = st.highlightOn,
                onCheckedChange = { on -> set { it.copy(highlightOn = on) } },
                colors = SwitchDefaults.colors(checkedTrackColor = Fresh.Green, checkedThumbColor = Color.White),
            )
        }
        Label("Position · words per line")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
            Segmented(listOf("Top", "Middle", "Bottom"), st.position, Modifier.weight(1f)) { p -> set { it.copy(position = p) } }
            Segmented(listOf("2–3", "3–5", "6+"), st.perLine, Modifier.weight(1f)) { n -> set { it.copy(perLine = n) } }
        }
    }
}

@Composable
private fun SheetCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(Fresh.Card)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) { content() }
}

@Composable
private fun SheetHeader(title: String, note: String?, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
        Text(title, color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(if (note != null) "  ·  $note" else "", color = Fresh.InkSoft, fontSize = 14.sp, modifier = Modifier.weight(1f))
        IconCircle(Icons.Rounded.Check, "Done", accent = true, size = 36.dp, iconSize = 18.dp, onClick = onDone)
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(),
        color = Fresh.InkSoft,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(top = 14.dp, bottom = 8.dp, start = 2.dp),
    )
}

@Composable
private fun Dots(colors: List<Long>, chosen: Long, onPick: (Long) -> Unit) {
    Row(
        Modifier.padding(bottom = 8.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        colors.forEach { c ->
            Box(
                Modifier
                    .size(28.dp)
                    .then(if (c == chosen) Modifier.border(2.5.dp, Fresh.Green, CircleShape).padding(4.dp) else Modifier)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(1.dp, Color.Black.copy(alpha = 0.08f), CircleShape)
                    .clickable { onPick(c) },
            )
        }
    }
}

@Composable
private fun Segmented(options: List<String>, chosen: Int, modifier: Modifier, onPick: (Int) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(Fresh.Page).padding(3.dp)) {
        options.forEachIndexed { i, label ->
            Text(
                label,
                color = if (i == chosen) INK else Fresh.InkSoft,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (i == chosen) Color.White else Color.Transparent)
                    .clickable { onPick(i) }
                    .padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun SmallChip(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = if (enabled) INK else Fresh.InkSoft.copy(alpha = 0.5f)
    Row(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (enabled) Fresh.Pastel else Fresh.Page)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(14.dp))
        Text(label, color = ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
    }
}
