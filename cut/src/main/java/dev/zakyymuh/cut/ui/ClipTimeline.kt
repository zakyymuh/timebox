package dev.zakyymuh.cut.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.timebox.core.cut.Caption
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.TextBox
import dev.zakyymuh.timebox.core.cut.Timeline
import dev.zakyymuh.timebox.ui.theme.Fresh
import kotlin.math.ceil
import kotlin.math.roundToLong

/** At zoom 1, one second of video is this wide. */
private val SECOND = 60.dp
private val HANDLE = 16.dp
private const val MIN_ZOOM = 0.2f
private const val MAX_ZOOM = 8f

private enum class Edge { Start, End }

/** Where the text track starts, under the ruler and the clip row. */
private val LANE_TOP = 94.dp
private val TEXT_BG = Color(0xFFEBE4FF)
private val TEXT_SEL = Color(0xFFDCD2FF)
private val TEXT_INK = Color(0xFF4A2FB8)
private val TEXT_ACCENT = Color(0xFF7A5AF8)
private val LANE_STEP = 34.dp
/** Edge scrolling while carrying: how wide the edge zones are, and the top speed. */
private val EDGE = 56.dp
private val EDGE_SPEED = 700.dp
private val CAP_BG = Color(0xFFD1FADF)
private val CAP_SEL = Color(0xFFB5F0CB)
private val CAP_INK = Color(0xFF05603A)
private val CAP_ACCENT = Color(0xFF12B76A)

/** Which row of the timeline a touch at [y] is on. */
private enum class Lane { Clips, Texts, Captions }

/** The filmstrip frame of [uri] at whole second [second]. */
fun frameKey(uri: String, second: Long) = "$uri@$second"

/**
 * The clip timeline. The playhead stays in the middle and the clips slide under it:
 * drag to scrub, pinch to zoom (down to single frames), tap a clip to select it,
 * drag the selected clip's edge handles to trim, long-press a clip and drag to reorder.
 * Each clip shows one frame per second of its video.
 */
@Composable
fun ClipTimeline(
    clips: List<Clip>,
    /** Read only while drawing and in gestures, so playback repaints the timeline without recomposing it. */
    position: () -> Long,
    selected: Int,
    frames: Map<String, ImageBitmap>,
    onScrubBy: (Long) -> Unit,
    onSelect: (Int) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onTrim: (startMs: Long, endMs: Long) -> Unit,
    onScrubEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
    texts: List<TextBox> = emptyList(),
    selectedText: Long = -1,
    onSelectText: (Long) -> Unit = {},
    onTrimText: (id: Long, startMs: Long, endMs: Long) -> Unit = { _, _, _ -> },
    onMoveText: (id: Long, startMs: Long) -> Unit = { _, _ -> },
    captions: List<Caption> = emptyList(),
    captionsSelected: Boolean = false,
    selectedCaption: Long = -1,
    onSelectCaption: (Long) -> Unit = {},
    onTrimCaption: (id: Long, startMs: Long, endMs: Long) -> Unit = { _, _, _ -> },
) {
    // Read and written by the gestures between frames, so a pinch compounds smoothly.
    val zoomRef = remember { floatArrayOf(1f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var dragging by remember { mutableIntStateOf(-1) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var trimEdge by remember { mutableIntStateOf(-1) }
    var trimDelta by remember { mutableLongStateOf(0L) }
    val positionNow by rememberUpdatedState(position)
    val list by rememberUpdatedState(clips)
    val chosen by rememberUpdatedState(selected)
    val textList by rememberUpdatedState(texts)
    val chosenText by rememberUpdatedState(selectedText)
    var draggingText by remember { mutableLongStateOf(-1L) }
    // The finger during a long-press drag, and the timeline's width, for edge scrolling.
    var fingerX by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val positionNowForScroll by rememberUpdatedState(position)
    val scrubNow by rememberUpdatedState(onScrubBy)
    // A dragged clip or text near an edge scrolls the timeline, faster nearer the edge, and
    // stays under the finger.
    val carrying = dragging >= 0 || draggingText >= 0
    LaunchedEffect(carrying) {
        if (!carrying) return@LaunchedEffect
        var last = 0L
        var owedMs = 0f
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else (now - last) / 1_000_000_000f
                last = now
                val edge = with(density) { EDGE.toPx() }
                val depth = when {
                    fingerX < edge -> -(edge - fingerX) / edge
                    fingerX > widthPx - edge -> (fingerX - (widthPx - edge)) / edge
                    else -> 0f
                }.coerceIn(-1f, 1f)
                if (depth == 0f || dt == 0f) {
                    owedMs = 0f
                    return@withFrameNanos
                }
                val pxPerMs = with(density) { SECOND.toPx() } * zoomRef[0] / 1000f
                owedMs += depth * with(density) { EDGE_SPEED.toPx() } * dt / pxPerMs
                val step = owedMs.toLong()
                if (step == 0L) return@withFrameNanos
                owedMs -= step
                val before = positionNowForScroll()
                scrubNow(step)
                dragX += (positionNowForScroll() - before) * pxPerMs
            }
        }
    }
    var textTrimEdge by remember { mutableIntStateOf(-1) }
    var capTrimEdge by remember { mutableIntStateOf(-1) }
    val capList by rememberUpdatedState(captions)
    val chosenCap by rememberUpdatedState(selectedCaption)
    // The text lane is under the clips; the captions lane under that (or in its place).
    val capTop = if (texts.isEmpty()) LANE_TOP else LANE_TOP + LANE_STEP
    val capTopNow by rememberUpdatedState(capTop)
    fun laneAt(y: Float, density: androidx.compose.ui.unit.Density): Lane = with(density) {
        when {
            capList.isNotEmpty() && y >= capTopNow.toPx() -> Lane.Captions
            textList.isNotEmpty() && y >= LANE_TOP.toPx() -> Lane.Texts
            else -> Lane.Clips
        }
    }
    val measurer = rememberTextMeasurer()

    val ink = Fresh.Ink
    val soft = Fresh.InkSoft
    val card = Fresh.Card
    val accent = Fresh.Green

    Canvas(
        modifier
            .fillMaxWidth()
            .height(92.dp + LANE_STEP * ((if (texts.isEmpty()) 0 else 1) + (if (captions.isEmpty()) 0 else 1)))
            .clipToBounds()
            // Watches (never consumes) every touch, to say when a scrub ends.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                    } while (event.changes.any { it.pressed })
                    onScrubEnd()
                }
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoomBy, _ ->
                    val z = (zoomRef[0] * zoomBy).coerceIn(MIN_ZOOM, MAX_ZOOM)
                    if (zoomBy != 1f) {
                        zoomRef[0] = z
                        zoom = z
                    }
                    val pxPerMs = SECOND.toPx() * z / 1000f
                    if (pan.x != 0f) onScrubBy((-pan.x / pxPerMs).roundToLong())
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { at ->
                    val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                    val ms = positionNow() + ((at.x - size.width / 2f) / pxPerMs).roundToLong()
                    when (laneAt(at.y, this)) {
                        Lane.Captions -> onSelectCaption(capList.firstOrNull { it.showsAt(ms) }?.id ?: -1L)
                        Lane.Texts -> textList.lastOrNull { it.showsAt(ms) }?.let { onSelectText(it.id) }
                        Lane.Clips -> if (ms in 0 until Timeline.totalMs(list)) Timeline.locate(list, ms)?.let { onSelect(it.index) }
                    }
                }
            }
            .pointerInput(Unit) {
                fun indexAt(x: Float): Int? {
                    val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                    val ms = positionNow() + ((x - size.width / 2f) / pxPerMs).roundToLong()
                    return Timeline.locate(list, ms.coerceIn(0, Timeline.totalMs(list)))?.index
                }
                var startX = 0f
                detectDragGesturesAfterLongPress(
                    onDragStart = { at ->
                        startX = at.x
                        fingerX = at.x
                        widthPx = size.width.toFloat()
                        dragX = 0f
                        val lane = laneAt(at.y, this)
                        if (lane == Lane.Captions) {
                            // Caption lines keep their order; long-press does nothing there.
                        } else if (lane == Lane.Texts) {
                            val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                            val ms = positionNow() + ((at.x - size.width / 2f) / pxPerMs).roundToLong()
                            draggingText = textList.lastOrNull { it.showsAt(ms) }?.id ?: -1L
                            if (draggingText >= 0) onSelectText(draggingText)
                        } else {
                            dragging = indexAt(at.x) ?: -1
                            if (dragging >= 0) onSelect(dragging)
                        }
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        dragX += amount.x
                        fingerX = change.position.x
                    },
                    onDragEnd = {
                        if (draggingText >= 0) {
                            val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                            textList.firstOrNull { it.id == draggingText }?.let { t ->
                                onMoveText(t.id, t.startMs + (dragX / pxPerMs).roundToLong())
                            }
                            draggingText = -1
                            dragX = 0f
                        }
                        val from = dragging
                        // Where the finger is now, on the timeline as it is now (it may have scrolled).
                        val to = indexAt(fingerX)
                        dragging = -1
                        dragX = 0f
                        if (from >= 0 && to != null && to != from) onMove(from, to)
                    },
                    onDragCancel = {
                        draggingText = -1
                        dragging = -1
                        dragX = 0f
                    },
                )
            }
            // Last, so it sees a touch first: a touch on a trim handle is a trim, nothing else.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val lane = laneAt(down.position.y, this)
                    if (lane == Lane.Captions) {
                        val i = capList.indexOfFirst { it.id == chosenCap }
                        val c = capList.getOrNull(i) ?: return@awaitEachGesture
                        val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                        val left = size.width / 2f + (c.startMs - positionNow()) * pxPerMs
                        val right = left + (c.endMs - c.startMs) * pxPerMs
                        val reach = 12.dp.toPx() + 8.dp.toPx()
                        val edge = when {
                            down.position.x in (left - 8.dp.toPx())..(left + reach) -> Edge.Start
                            down.position.x in (right - reach)..(right + 8.dp.toPx()) -> Edge.End
                            else -> return@awaitEachGesture
                        }
                        down.consume()
                        capTrimEdge = edge.ordinal
                        trimDelta = 0L
                        var moved = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            moved += change.positionChange().x
                            change.consume()
                            trimDelta = (moved / pxPerMs).roundToLong()
                        }
                        val d = trimDelta
                        capTrimEdge = -1
                        trimDelta = 0L
                        if (edge == Edge.Start) onTrimCaption(c.id, c.startMs + d, c.endMs) else onTrimCaption(c.id, c.startMs, c.endMs + d)
                        return@awaitEachGesture
                    }
                    if (lane == Lane.Texts) {
                        val t = textList.firstOrNull { it.id == chosenText } ?: return@awaitEachGesture
                        val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                        val left = size.width / 2f + (t.startMs - positionNow()) * pxPerMs
                        val right = left + t.lengthMs * pxPerMs
                        val reach = 12.dp.toPx() + 8.dp.toPx()
                        val edge = when {
                            down.position.x in (left - 8.dp.toPx())..(left + reach) -> Edge.Start
                            down.position.x in (right - reach)..(right + 8.dp.toPx()) -> Edge.End
                            else -> return@awaitEachGesture
                        }
                        down.consume()
                        textTrimEdge = edge.ordinal
                        trimDelta = 0L
                        var moved = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            moved += change.positionChange().x
                            change.consume()
                            trimDelta = (moved / pxPerMs).roundToLong()
                        }
                        val d = trimDelta
                        textTrimEdge = -1
                        trimDelta = 0L
                        if (edge == Edge.Start) onTrimText(t.id, t.startMs + d, t.endMs) else onTrimText(t.id, t.startMs, t.endMs + d)
                        return@awaitEachGesture
                    }
                    val index = chosen
                    val clip = list.getOrNull(index) ?: return@awaitEachGesture
                    val pxPerMs = SECOND.toPx() * zoomRef[0] / 1000f
                    val left = size.width / 2f + (Timeline.startOf(list, index) - positionNow()) * pxPerMs
                    val right = left + clip.lengthMs * pxPerMs
                    val reach = HANDLE.toPx() + 8.dp.toPx()
                    val edge = when {
                        down.position.x in (left - 8.dp.toPx())..(left + reach) -> Edge.Start
                        down.position.x in (right - reach)..(right + 8.dp.toPx()) -> Edge.End
                        else -> return@awaitEachGesture
                    }
                    down.consume()
                    trimEdge = edge.ordinal
                    trimDelta = 0L
                    var moved = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        moved += change.positionChange().x
                        change.consume()
                        trimDelta = (moved / pxPerMs).roundToLong()
                    }
                    val (start, end) = trimmed(clip, edge, trimDelta)
                    trimEdge = -1
                    trimDelta = 0L
                    if (start != clip.startMs || end != clip.endMs) onTrim(start, end)
                }
            },
    ) {
        val positionMs = position()
        val pxPerMs = SECOND.toPx() * zoom / 1000f
        val center = size.width / 2f
        val total = Timeline.totalMs(clips)
        fun x(ms: Long) = center + (ms - positionMs) * pxPerMs

        // Ruler: ticks at least 10 dp apart, labels at least 64 dp apart.
        val rulerH = 18.dp.toPx()
        val tickStep = listOf(33L, 100L, 250L, 500L, 1000L, 2000L, 5000L, 10_000L).first { it * pxPerMs >= 10.dp.toPx() }
        val labelStep = listOf(100L, 500L, 1000L, 2000L, 5000L, 10_000L, 30_000L, 60_000L).first { it * pxPerMs >= 64.dp.toPx() }
        val firstMs = ((positionMs - (center / pxPerMs).toLong()).coerceAtLeast(0) / tickStep) * tickStep
        val lastMs = (positionMs + (center / pxPerMs).toLong()).coerceAtMost(total)
        var t = firstMs
        while (t <= lastMs) {
            val tx = x(t)
            val major = t % labelStep == 0L
            drawLine(soft, Offset(tx, rulerH - if (major) 7.dp.toPx() else 4.dp.toPx()), Offset(tx, rulerH), 1.dp.toPx())
            if (major) {
                drawText(measurer, fine(t, labelStep < 1000), Offset(tx + 3.dp.toPx(), 0f), TextStyle(color = soft, fontSize = 10.sp))
            }
            t += tickStep
        }

        // Clip blocks, each a filmstrip.
        val top = rulerH + 8.dp.toPx()
        val blockH = 60.dp.toPx()
        val radius = CornerRadius(10.dp.toPx())
        var start = 0L
        clips.forEachIndexed { i, clip ->
            // A held trim handle shows the clip as it will be.
            val (shownStart, shownEnd) =
                if (i == selected && trimEdge >= 0) trimmed(clip, Edge.entries[trimEdge], trimDelta) else clip.startMs to clip.endMs
            val leftShift = if (i == selected && trimEdge == Edge.Start.ordinal) (shownStart - clip.startMs) * pxPerMs else 0f
            val lift = if (i == dragging) dragX else 0f
            val x0 = x(start) + 1.dp.toPx() + lift + leftShift
            val w = ((shownEnd - shownStart) * pxPerMs - 2.dp.toPx()).coerceAtLeast(2f)
            val y = top - if (i == dragging) 6.dp.toPx() else 0f
            start += clip.lengthMs
            if (x0 > size.width || x0 + w < 0) return@forEachIndexed

            val shape = Path().apply { addRoundRect(RoundRect(x0, y, x0 + w, y + blockH, radius)) }
            clipPath(shape) {
                drawRect(card, Offset(x0, y), Size(w, blockH))
                filmstrip(clip, shownStart, shownEnd, x0, y, blockH, pxPerMs, frames)
                if (i == dragging) drawRect(Color.White.copy(alpha = 0.25f), Offset(x0, y), Size(w, blockH))
            }
            if (w > 64.dp.toPx()) {
                val padX = if (i == selected) HANDLE.toPx() + 6.dp.toPx() else 6.dp.toPx()
                val laid = measurer.measure("${i + 1} · ${fine(shownEnd - shownStart)}", TextStyle(color = Color.White, fontSize = 10.sp))
                drawRoundRect(
                    Color.Black.copy(alpha = 0.5f),
                    Offset(x0 + padX - 4.dp.toPx(), y + 4.dp.toPx()),
                    Size(laid.size.width + 8.dp.toPx(), laid.size.height.toFloat()),
                    CornerRadius(4.dp.toPx()),
                )
                drawText(laid, topLeft = Offset(x0 + padX, y + 4.dp.toPx()))
            }
            if (i == selected) handles(x0, y, w, blockH, accent)
        }

        // The text track: purple pills under the clips.
        val laneY = LANE_TOP.toPx()
        val laneH = 26.dp.toPx()
        val pillR = CornerRadius(7.dp.toPx())
        texts.forEach { t ->
            var ts = t.startMs
            var te = t.endMs
            if (t.id == selectedText && textTrimEdge >= 0) {
                if (textTrimEdge == Edge.Start.ordinal) ts = (ts + trimDelta).coerceIn(0, te - 300) else te = (te + trimDelta).coerceIn(ts + 300, total)
            }
            val shift = if (t.id == draggingText) dragX else 0f
            val px0 = x(ts) + 1.dp.toPx() + shift
            val pw = ((te - ts) * pxPerMs - 2.dp.toPx()).coerceAtLeast(2f)
            if (px0 > size.width || px0 + pw < 0) return@forEach
            val sel = t.id == selectedText
            drawRoundRect(if (sel) TEXT_SEL else TEXT_BG, Offset(px0, laneY), Size(pw, laneH), pillR)
            val label = t.text.replace('\n', ' ').ifBlank { "Text" }
            val laid = measurer.measure(label, TextStyle(color = TEXT_INK, fontSize = 11.sp), maxLines = 1)
            clipRect(px0, laneY, px0 + pw, laneY + laneH) {
                drawText(laid, topLeft = Offset(px0 + if (sel) 16.dp.toPx() else 8.dp.toPx(), laneY + (laneH - laid.size.height) / 2))
            }
            if (sel) {
                drawRoundRect(TEXT_ACCENT, Offset(px0, laneY), Size(pw, laneH), pillR, style = Stroke(2.dp.toPx()))
                val hw = 12.dp.toPx()
                drawPath(Path().apply { addRoundRect(RoundRect(px0, laneY, px0 + hw, laneY + laneH, topLeftCornerRadius = pillR, bottomLeftCornerRadius = pillR)) }, TEXT_ACCENT)
                drawPath(Path().apply { addRoundRect(RoundRect(px0 + pw - hw, laneY, px0 + pw, laneY + laneH, topRightCornerRadius = pillR, bottomRightCornerRadius = pillR)) }, TEXT_ACCENT)
            }
        }

        // The captions track: green pills, one per line.
        val capY = capTop.toPx()
        captions.forEachIndexed { i, c ->
            var cs = c.startMs
            var ce = c.endMs
            if (c.id == selectedCaption && capTrimEdge >= 0) {
                // The same limits as Captions.trim: between the neighbours, at least 300 ms.
                val lo = captions.getOrNull(i - 1)?.endMs ?: 0L
                val hi = captions.getOrNull(i + 1)?.startMs ?: total
                if (capTrimEdge == Edge.Start.ordinal) cs = (cs + trimDelta).coerceIn(lo, maxOf(lo, ce - 300))
                else ce = (ce + trimDelta).coerceIn(minOf(cs + 300, hi), hi)
            }
            val px0 = x(cs) + 1.dp.toPx()
            val pw = ((ce - cs) * pxPerMs - 2.dp.toPx()).coerceAtLeast(2f)
            if (px0 > size.width || px0 + pw < 0) return@forEachIndexed
            val sel = c.id == selectedCaption
            drawRoundRect(if (captionsSelected) CAP_SEL else CAP_BG, Offset(px0, capY), Size(pw, laneH), pillR)
            val laid = measurer.measure(c.text.ifBlank { "…" }, TextStyle(color = CAP_INK, fontSize = 11.sp), maxLines = 1)
            clipRect(px0, capY, px0 + pw, capY + laneH) {
                drawText(laid, topLeft = Offset(px0 + if (sel) 16.dp.toPx() else 6.dp.toPx(), capY + (laneH - laid.size.height) / 2))
            }
            if (sel) {
                drawRoundRect(CAP_ACCENT, Offset(px0, capY), Size(pw, laneH), pillR, style = Stroke(2.dp.toPx()))
                val hw = 12.dp.toPx()
                drawPath(Path().apply { addRoundRect(RoundRect(px0, capY, px0 + hw, capY + laneH, topLeftCornerRadius = pillR, bottomLeftCornerRadius = pillR)) }, CAP_ACCENT)
                drawPath(Path().apply { addRoundRect(RoundRect(px0 + pw - hw, capY, px0 + pw, capY + laneH, topRightCornerRadius = pillR, bottomRightCornerRadius = pillR)) }, CAP_ACCENT)
            }
        }

        // The playhead, fixed in the middle.
        drawLine(ink, Offset(center, rulerH), Offset(center, size.height), 2.dp.toPx())
        drawCircle(ink, 4.dp.toPx(), Offset(center, rulerH))
    }
}

/** Where [clip] would start and end with its [edge] moved by [deltaMs], within the rules. */
private fun trimmed(clip: Clip, edge: Edge, deltaMs: Long): Pair<Long, Long> {
    val min = minOf(Timeline.MIN_CLIP_MS, clip.sourceMs)
    return when (edge) {
        Edge.Start -> (clip.startMs + deltaMs).coerceIn(0, clip.endMs - min) to clip.endMs
        Edge.End -> clip.startMs to (clip.endMs + deltaMs).coerceIn(clip.startMs + min, clip.sourceMs)
    }
}

/** One frame per second; zoomed out every few seconds, zoomed in the frame repeats across its second. */
private fun DrawScope.filmstrip(
    clip: Clip,
    startMs: Long,
    endMs: Long,
    x0: Float,
    y: Float,
    h: Float,
    pxPerMs: Float,
    frames: Map<String, ImageBitmap>,
) {
    val secondPx = 1000f * pxPerMs
    val step = ceil(28.dp.toPx() / secondPx).toLong().coerceAtLeast(1)
    var s = (startMs / 1000 / step) * step
    while (s * 1000 < endMs) {
        val tileX = x0 + (s * 1000 - startMs) * pxPerMs
        val tileW = secondPx * step
        if (tileX + tileW >= 0 && tileX <= size.width) {
            val image = frames[frameKey(clip.uri, s)]
            if (image != null && image.height > 0) {
                val imgW = image.width * h / image.height
                clipRect(tileX, y, tileX + tileW, y + h) {
                    if (tileW >= imgW) {
                        val copies = ceil(tileW / imgW).toInt()
                        for (k in 0 until copies) {
                            drawImage(
                                image,
                                dstOffset = IntOffset((tileX + k * imgW).toInt(), y.toInt()),
                                dstSize = IntSize(imgW.toInt() + 1, h.toInt()),
                            )
                        }
                    } else {
                        // Narrower than the frame: show its middle.
                        val srcW = (image.width * tileW / imgW).toInt().coerceAtLeast(1)
                        drawImage(
                            image,
                            srcOffset = IntOffset((image.width - srcW) / 2, 0),
                            srcSize = IntSize(srcW, image.height),
                            dstOffset = IntOffset(tileX.toInt(), y.toInt()),
                            dstSize = IntSize(tileW.toInt() + 1, h.toInt()),
                        )
                    }
                }
            }
        }
        s += step
    }
}

/** CapCut-style trim handles on both edges of the selected clip. */
private fun DrawScope.handles(x0: Float, y: Float, w: Float, h: Float, accent: Color) {
    val hw = HANDLE.toPx()
    val r = CornerRadius(10.dp.toPx())
    drawRoundRect(accent, Offset(x0, y), Size(w, h), r, style = Stroke(2.dp.toPx()))
    drawPath(Path().apply { addRoundRect(RoundRect(x0, y, x0 + hw, y + h, topLeftCornerRadius = r, bottomLeftCornerRadius = r)) }, accent)
    drawPath(Path().apply { addRoundRect(RoundRect(x0 + w - hw, y, x0 + w, y + h, topRightCornerRadius = r, bottomRightCornerRadius = r)) }, accent)
    val grip = Size(3.dp.toPx(), 20.dp.toPx())
    val gy = y + (h - grip.height) / 2
    drawRoundRect(Color.White, Offset(x0 + (hw - grip.width) / 2, gy), grip, CornerRadius(2.dp.toPx()))
    drawRoundRect(Color.White, Offset(x0 + w - hw + (hw - grip.width) / 2, gy), grip, CornerRadius(2.dp.toPx()))
}

/** 7_430 → "0:07.43" (or "0:07" without [hundredths]). */
fun fine(ms: Long, hundredths: Boolean = true): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val base = "%d:%02d".format(s / 60, s % 60)
    return if (hundredths) base + ".%02d".format((ms % 1000).coerceAtLeast(0) / 10) else base
}
