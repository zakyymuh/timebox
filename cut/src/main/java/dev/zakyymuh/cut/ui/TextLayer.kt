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
import androidx.compose.runtime.LaunchedEffect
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
 */
@Composable
fun TextLayer(editor: EditorViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val k = wPx / ExportSpec.WIDTH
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
            Box(
                Modifier
                    .offset { IntOffset((cx - bw / 2).roundToInt(), (cy - bh / 2).roundToInt()) }
                    .requiredSize(with(density) { bw.toDp() }, with(density) { bh.toDp() })
                    .then(if (selected) Modifier.border(BorderStroke(1.5.dp, Color.White), RoundedCornerShape(4.dp)) else Modifier)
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
                            editor.updateText(box.id) {
                                it.copy(
                                    x = current.x + pan.x / wPx,
                                    y = current.y + pan.y / hPx,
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
                        detectDragGestures { change, drag ->
                            change.consume()
                            val grow = 1f + (drag.x + drag.y) / (bw + bh).coerceAtLeast(1f)
                            editor.updateText(box.id) { it.copy(size = current.size * grow) }
                        }
                    }
                }
            }
        }
    }
}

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

/** The four bundled fonts, for the "Aa" buttons. */
internal val FONTS = listOf(
    FontFamily(Font(dev.zakyymuh.timebox.shared.R.font.inter_regular, FontWeight.ExtraBold)),
    FontFamily(Font(R.font.bebas_neue)),
    FontFamily(Font(R.font.playfair_italic, FontWeight.Bold, FontStyle.Italic)),
    FontFamily(Font(R.font.caveat, FontWeight.Bold)),
)

internal val COLORS = listOf(0xFFFFFFFF, 0xFF111111, 0xFFFF5A36, 0xFFFDB022, 0xFF6CC24A, 0xFF5B8DEF, 0xFFE879F9)

/** The text sheet: the words at the top, the style options right under them. */
@Composable
fun TextSheet(editor: EditorViewModel, box: TextBox) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(box.id) { runCatching { focus.requestFocus() } }
    val fonts = FONTS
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
        // Row 1: fonts | backgrounds.
        Row(
            Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            fonts.forEachIndexed { i, family ->
                Option(box.font == i, onClick = { editor.updateText(box.id) { it.copy(font = i) } }) {
                    Text("Aa", fontFamily = family, fontSize = if (i == 1 || i == 3) 20.sp else 16.sp, color = Color(0xFF2A2C31))
                }
            }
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
        // Row 2: colours.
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
