package dev.zakyymuh.cut.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import dev.zakyymuh.timebox.core.cut.Fonts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.cut.EditorViewModel
import dev.zakyymuh.cut.R
import dev.zakyymuh.cut.TextRender
import dev.zakyymuh.timebox.core.cut.ExportSpec
import dev.zakyymuh.timebox.core.cut.TextBox
import dev.zakyymuh.timebox.ui.theme.Fresh
import kotlin.math.roundToInt

/**
 * The text boxes showing at the playhead, drawn over the 9:16 preview from the same bitmaps
 * the export uses. Drag to move, pinch to resize, tap to select, double-tap to edit.
 * A dragged box snaps to the frame's centre lines, with a guide line and a tick.
 */
@Composable
fun TextLayer(editor: EditorViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val k = wPx / ExportSpec.WIDTH
        val haptics = LocalHapticFeedback.current
        // The centre lines a dragged box is snapped to right now.
        var guideV by remember { mutableStateOf(false) }
        var guideH by remember { mutableStateOf(false) }
        val snapPx = with(density) { SNAP.toPx() }
        // Derived, so playback only recomposes this when a box appears or goes.
        val showing by remember(editor) {
            derivedStateOf { editor.texts.filter { it.showsAt(editor.positionMs) || it.id == editor.selectedText && editor.editingText } }
        }
        showing.forEach { box ->
            val bmp = TextRender.bitmap(context, box) ?: return@forEach
            val image = remember(bmp) { bmp.asImageBitmap() }
            val bw = bmp.width * k
            val bh = bmp.height * k
            val cx = box.x * wPx
            val cy = box.y * hPx
            val selected = box.id == editor.selectedText
            val current by rememberUpdatedState(box)
            // Where the finger has taken the box, before snapping.
            val raw = remember(box.id) { floatArrayOf(box.x, box.y) }
            Box(
                Modifier
                    .offset { IntOffset((cx - bw / 2).roundToInt(), (cy - bh / 2).roundToInt()) }
                    .requiredSize(with(density) { bw.toDp() }, with(density) { bh.toDp() })
                    .then(if (selected) Modifier.border(BorderStroke(1.5.dp, Color.White), RoundedCornerShape(4.dp)) else Modifier)
                    // Watches each touch: a new drag starts from where the box is, as a new undo step.
                    .pointerInput(box.id) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            raw[0] = current.x
                            raw[1] = current.y
                            editor.endEditSession()
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Final)
                            } while (event.changes.any { it.pressed })
                            guideV = false
                            guideH = false
                            editor.endEditSession()
                        }
                    }
                    .pointerInput(box.id) {
                        detectTapGestures(
                            onTap = { editor.selectText(box.id) },
                            onDoubleTap = {
                                editor.selectText(box.id)
                                editor.editingText = true
                            },
                        )
                    }
                    .pointerInput(box.id) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            editor.selectText(box.id)
                            raw[0] += pan.x / wPx
                            raw[1] += pan.y / hPx
                            val onV = abs(raw[0] - 0.5f) * wPx < snapPx
                            val onH = abs(raw[1] - 0.5f) * hPx < snapPx
                            if (onV && !guideV || onH && !guideH) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            guideV = onV
                            guideH = onH
                            editor.updateText(box.id, key = "drag-${box.id}") {
                                it.copy(
                                    x = if (onV) 0.5f else raw[0],
                                    y = if (onH) 0.5f else raw[1],
                                    size = current.size * zoom,
                                )
                            }
                        }
                    },
            ) {
                Image(image, contentDescription = box.text, modifier = Modifier.fillMaxSize())
            }
            if (selected) {
                // ✕ top-left deletes, ⤡ bottom-right resizes with one finger.
                Corner(Icons.Rounded.Close, "Delete", IntOffset((cx - bw / 2).roundToInt(), (cy - bh / 2).roundToInt())) {
                    Modifier.clickable { editor.deleteText() }
                }
                Corner(Icons.Rounded.OpenInFull, "Resize", IntOffset((cx + bw / 2).roundToInt(), (cy + bh / 2).roundToInt())) {
                    Modifier.pointerInput(box.id) {
                        detectDragGestures(onDragStart = { editor.endEditSession() }, onDragEnd = { editor.endEditSession() }) { change, drag ->
                            change.consume()
                            val grow = 1f + (drag.x + drag.y) / (bw + bh).coerceAtLeast(1f)
                            editor.updateText(box.id, key = "resize-${box.id}") { it.copy(size = current.size * grow) }
                        }
                    }
                }
            }
        }
        if (guideV) Box(Modifier.align(Alignment.Center).fillMaxHeight().width(1.dp).background(GUIDE))
        if (guideH) Box(Modifier.align(Alignment.Center).fillMaxWidth().height(1.dp).background(GUIDE))
    }
}

/** How close (to the centre line) a dragged box has to come to snap onto it. */
private val SNAP = 10.dp
private val GUIDE = Color(0xFFFDE047)

@Composable
private fun Corner(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, at: IntOffset, action: () -> Modifier) {
    val half = with(LocalDensity.current) { 11.dp.roundToPx() }
    Box(
        Modifier
            .offset { IntOffset(at.x - half, at.y - half) }
            .size(22.dp)
            .clip(CircleShape)
            .background(Color.White)
            .then(action()),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = Color(0xFF2A2C31), modifier = Modifier.size(13.dp)) }
}

/**
 * "Aa" in [font] at [weight], drawn with the same typeface and weight as the export, so the
 * button shows exactly what you'll get.
 */
@Composable
internal fun FontSample(font: Int, weight: Int, color: Color = Color(0xFF2A2C31)) {
    val context = LocalContext.current
    val paint = remember(font, weight, color) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = TextRender.typeface(context, font, weight)
            fontVariationSettings = TextRender.weight(font, weight)
            this.color = color.toArgb()
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }
    Canvas(Modifier.size(34.dp)) {
        paint.textSize = (if (font == Fonts.BEBAS || font == Fonts.CAVEAT || font == Fonts.OSWALD) 20.sp else 17.sp).toPx()
        val baseline = size.height / 2f - (paint.ascent() + paint.descent()) / 2f
        drawIntoCanvas { it.nativeCanvas.drawText("Aa", size.width / 2f, baseline, paint) }
    }
}

/** The seven fonts, in their display order. */
@Composable
internal fun FontRow(chosen: Int, weight: Int, onPick: (Int) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Fonts.ORDER.forEach { f ->
            Option(chosen == f, onClick = { onPick(f) }) { FontSample(f, if (Fonts.hasWeights(f)) weight else 0) }
        }
    }
}

/** Regular, Medium, Bold; greyed out for a font with one weight. */
@Composable
internal fun WeightPicker(font: Int, chosen: Int, onPick: (Int) -> Unit) {
    val on = Fonts.hasWeights(font)
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold).forEachIndexed { i, w ->
            val picked = on && chosen == i
            Box(
                Modifier
                    .size(40.dp, 34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (picked) Fresh.Pastel else Color.Transparent)
                    .clickable(enabled = on) { onPick(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text("B", fontWeight = w, fontSize = 16.sp, color = if (!on) Fresh.InkSoft.copy(alpha = 0.4f) else if (picked) Fresh.Green else Color(0xFF2A2C31))
            }
        }
    }
}

internal val COLORS = listOf(0xFFFFFFFF, 0xFF111111, 0xFFFF5A36, 0xFFFDB022, 0xFF6CC24A, 0xFF5B8DEF, 0xFFE879F9)

/** The text sheet: the words at the top, the style options right under them. */
@Composable
fun TextSheet(editor: EditorViewModel, box: TextBox) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(box.id) { runCatching { focus.requestFocus() } }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(Fresh.Card)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Text("Text", color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            IconCircle(Icons.Rounded.Check, "Done", accent = true, size = 36.dp, iconSize = 18.dp, onClick = editor::closeTextSheet)
        }
        BasicTextField(
            value = box.text,
            onValueChange = { v -> editor.updateText(box.id) { it.copy(text = v) } },
            textStyle = TextStyle(color = Color(0xFF2A2C31), fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(Fresh.Green),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(2.dp, Fresh.Green, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            decorationBox = { inner ->
                if (box.text.isEmpty()) Text("Type here", color = Fresh.InkSoft, fontSize = 16.sp)
                inner()
            },
        )
        // Row 1: the seven fonts.
        Box(Modifier.padding(top = 14.dp)) {
            FontRow(box.font, box.weight) { f -> editor.updateText(box.id) { it.copy(font = f) } }
        }
        // Row 2: weight | backgrounds.
        Row(
            Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WeightPicker(box.font, box.weight) { w -> editor.updateText(box.id) { it.copy(weight = w) } }
            Box(Modifier.width(1.dp).height(26.dp).background(Color(0xFFD5D7DB)))
            Option(box.background == 0, onClick = { editor.updateText(box.id) { it.copy(background = 0) } }) {
                Text("A", fontWeight = FontWeight.ExtraBold, color = Color(0xFF2A2C31))
            }
            Option(box.background == 1, fill = Color(0xFF2A2C31), onClick = { editor.updateText(box.id) { it.copy(background = 1) } }) {
                Text("A", fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
            Option(box.background == 2, onClick = { editor.updateText(box.id) { it.copy(background = 2) } }) {
                Text(
                    "A",
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF2A2C31),
                    modifier = Modifier.background(Color(0xFFE6E7EA), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp),
                )
            }
        }
        // Row 3: colours.
        Row(
            Modifier.padding(top = 12.dp, bottom = 4.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            COLORS.forEach { c ->
                val on = box.color == c
                Box(
                    Modifier
                        .size(28.dp)
                        .then(if (on) Modifier.border(2.5.dp, Fresh.Green, CircleShape).padding(4.dp) else Modifier)
                        .clip(CircleShape)
                        .background(Color(c))
                        .border(1.dp, Color.Black.copy(alpha = 0.08f), CircleShape)
                        .clickable { editor.updateText(box.id) { it.copy(color = c) } },
                )
            }
            // Custom: steps through a hue wheel on each tap.
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)))
                    .clickable {
                        val hsv = FloatArray(3)
                        android.graphics.Color.colorToHSV(box.color.toInt(), hsv)
                        hsv[0] = (hsv[0] + 24f) % 360f
                        hsv[1] = 0.75f
                        hsv[2] = 1f
                        val next = android.graphics.Color.HSVToColor(hsv).toLong() and 0xFFFFFFFFL
                        editor.updateText(box.id) { it.copy(color = next) }
                    },
            )
        }
    }
}

@Composable
internal fun Option(on: Boolean, fill: Color = Color.White, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (on && fill == Color.White) Fresh.Pastel else fill)
            .then(if (on) Modifier.border(2.dp, Fresh.Green, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
