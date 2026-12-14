package dev.zakyymuh.cut.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.Timeline
import dev.zakyymuh.timebox.ui.theme.Fresh
import kotlin.math.roundToLong

/** At zoom 1, one second of video is this wide. */
private val SECOND = 60.dp

const val MIN_ZOOM = 0.2f
const val MAX_ZOOM = 8f

/**
 * The clip timeline. The playhead stays in the middle and the clips slide under it:
 * drag to scrub, pinch to zoom (down to single frames), tap a block to select it,
 * long-press a block and drag it to reorder.
 */
@Composable
fun ClipTimeline(
    clips: List<Clip>,
    positionMs: Long,
    selected: Int,
    zoom: Float,
    onZoom: (Float) -> Unit,
    onScrubBy: (Long) -> Unit,
    onSelect: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Read and written by the gestures between frames, so a pinch compounds smoothly.
    val zoomRef = remember { floatArrayOf(1f) }
    zoomRef[0] = zoom
    var dragging by remember { mutableIntStateOf(-1) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val pos by rememberUpdatedState(positionMs)
    val list by rememberUpdatedState(clips)
    val measurer = rememberTextMeasurer()

    val ink = Fresh.Ink
    val soft = Fresh.InkSoft
    val card = Fresh.Card
    val pastel = Fresh.Pastel
    val accent = Fresh.Green

    Canvas(
        modifier
            .fillMaxWidth()
            .height(104.dp)
            .clipToBounds()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoomBy, _ ->
                    val z = (zoomRef[0] * zoomBy).coerceIn(MIN_ZOOM, MAX_ZOOM)
                    if (zoomBy != 1f) {
                        zoomRef[0] = z
                        onZoom(z)
                    }
                    val pxPerMs = SECOND.toPx() * z / 1000f
                    if (pan.x != 0f) onScrubBy((-pan.x / pxPerMs).roundToLong())
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { at ->
                    val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                    val ms = pos + ((at.x - size.width / 2f) / pxPerMs).roundToLong()
                    if (ms in 0 until Timeline.totalMs(list)) Timeline.locate(list, ms)?.let { onSelect(it.index) }
                }
            }
            .pointerInput(Unit) {
                fun indexAt(x: Float): Int? {
                    val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                    val ms = pos + ((x - size.width / 2f) / pxPerMs).roundToLong()
                    return Timeline.locate(list, ms.coerceIn(0, Timeline.totalMs(list)))?.index
                }
                var startX = 0f
                detectDragGesturesAfterLongPress(
                    onDragStart = { at ->
                        startX = at.x
                        dragX = 0f
                        dragging = indexAt(at.x) ?: -1
                        if (dragging >= 0) onSelect(dragging)
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        dragX += amount.x
                    },
                    onDragEnd = {
                        val from = dragging
                        val to = indexAt(startX + dragX)
                        dragging = -1
                        dragX = 0f
                        if (from >= 0 && to != null && to != from) onMove(from, to)
                    },
                    onDragCancel = {
                        dragging = -1
                        dragX = 0f
                    },
                )
            },
    ) {
        val pxPerMs = SECOND.toPx() * zoom / 1000f
        val center = size.width / 2f
        val total = Timeline.totalMs(clips)
        fun x(ms: Long) = center + (ms - positionMs) * pxPerMs

        // Ruler: ticks at least 10 dp apart, labels at least 64 dp apart.
        val rulerH = 22.dp.toPx()
        val tickStep = listOf(33L, 100L, 250L, 500L, 1000L, 2000L, 5000L, 10_000L).first { it * pxPerMs >= 10.dp.toPx() }
        val labelStep = listOf(100L, 500L, 1000L, 2000L, 5000L, 10_000L, 30_000L, 60_000L).first { it * pxPerMs >= 64.dp.toPx() }
        val firstMs = ((positionMs - (center / pxPerMs).toLong()).coerceAtLeast(0) / tickStep) * tickStep
        val lastMs = (positionMs + (center / pxPerMs).toLong()).coerceAtMost(total)
        var t = firstMs
        while (t <= lastMs) {
            val tx = x(t)
            val major = t % labelStep == 0L
            drawLine(soft, Offset(tx, rulerH - if (major) 8.dp.toPx() else 4.dp.toPx()), Offset(tx, rulerH), 1.dp.toPx())
            if (major) {
                drawText(measurer, fine(t, labelStep < 1000), Offset(tx + 3.dp.toPx(), 0f), TextStyle(color = soft, fontSize = 10.sp))
            }
            t += tickStep
        }

        // Clip blocks.
        val top = rulerH + 8.dp.toPx()
        val blockH = 56.dp.toPx()
        val radius = CornerRadius(10.dp.toPx())
        var start = 0L
        clips.forEachIndexed { i, clip ->
            val lift = if (i == dragging) dragX else 0f
            val x0 = x(start) + 2.dp.toPx() + lift
            val w = (clip.lengthMs * pxPerMs - 4.dp.toPx()).coerceAtLeast(2f)
            val y = top - if (i == dragging) 6.dp.toPx() else 0f
            drawRoundRect(if (i == selected) pastel else card, Offset(x0, y), Size(w, blockH), radius, alpha = if (i == dragging) 0.85f else 1f)
            if (i == selected || i == dragging) {
                drawRoundRect(accent, Offset(x0, y), Size(w, blockH), radius, style = Stroke(2.dp.toPx()))
            }
            if (w > 44.dp.toPx()) {
                drawText(
                    measurer,
                    "${i + 1} · ${fine(clip.lengthMs, true)}",
                    Offset(x0 + 8.dp.toPx(), y + 8.dp.toPx()),
                    TextStyle(color = ink, fontSize = 12.sp),
                )
            }
            start += clip.lengthMs
        }

        // The playhead, fixed in the middle.
        drawLine(accent, Offset(center, rulerH), Offset(center, size.height), 2.dp.toPx())
        drawCircle(accent, 4.dp.toPx(), Offset(center, rulerH))
    }
}

/** 7_430 → "0:07.43" (or "0:07" without [hundredths]). */
fun fine(ms: Long, hundredths: Boolean = true): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val base = "%d:%02d".format(s / 60, s % 60)
    return if (hundredths) base + ".%02d".format((ms % 1000).coerceAtLeast(0) / 10) else base
}
