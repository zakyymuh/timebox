package dev.zakyymuh.timebox.ui.collection

import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zakyymuh.timebox.ServiceLocator
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.theme.Small
import kotlin.math.roundToInt

private const val MAX_ZOOM = 5f

/** How large the photo is decoded for framing: sharp enough on any phone screen. */
private const val FRAMING_SIDE = 1600

/**
 * Where a photo sits in its square frame: how far it is zoomed and moved. The photo always
 * covers the whole square, so there is never an empty edge to save.
 */
@Stable
class FrameState {
    var image by mutableStateOf<ImageBitmap?>(null)
        internal set
    var moving by mutableStateOf(false)
        internal set

    /** True when the photo could not be read: there is nothing to frame. */
    var failed by mutableStateOf(false)
        internal set
    internal var box by mutableFloatStateOf(0f)
    internal var zoom by mutableFloatStateOf(1f)
    internal var offset by mutableStateOf(Offset.Zero)

    internal fun show(next: ImageBitmap?, unreadable: Boolean = false) {
        image = next
        failed = unreadable
        zoom = 1f
        offset = Offset.Zero
    }

    private fun scale(img: ImageBitmap): Float = box / minOf(img.width, img.height) * zoom

    internal fun move(pan: Offset, by: Float) {
        val img = image ?: return
        zoom = (zoom * by).coerceIn(1f, MAX_ZOOM)
        val s = scale(img)
        val maxX = (img.width * s - box) / 2f
        val maxY = (img.height * s - box) / 2f
        offset = Offset((offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY))
    }

    /** The photo's top-left corner and size on screen, inside the square. */
    internal fun placement(): Pair<Offset, IntSize>? {
        val img = image ?: return null
        if (box <= 0f) return null
        val s = scale(img)
        val w = img.width * s
        val h = img.height * s
        return Offset(box / 2f - w / 2f + offset.x, box / 2f - h / 2f + offset.y) to IntSize(w.roundToInt(), h.roundToInt())
    }

    /** The framed square as fractions of the upright photo; null before it has loaded. */
    fun square(): RectF? {
        val (corner, size) = placement() ?: return null
        val left = -corner.x / size.width
        val top = -corner.y / size.height
        return RectF(left, top, left + box / size.width, top + box / size.height)
    }
}

/**
 * [uri] in a square: pinch to zoom, drag to place it. A 3×3 grid shows while it moves.
 */
@Composable
fun SquareFrame(uri: Uri, state: FrameState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(uri) {
        state.show(null)
        val loaded = ServiceLocator.photoStore(context).upright(uri, FRAMING_SIDE)?.asImageBitmap()
        state.show(loaded, unreadable = loaded == null)
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(Color.Black)
            .onSizeChanged { state.box = it.width.toFloat() }
            .pointerInput(state) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    state.moving = true
                    do {
                        val event = awaitPointerEvent()
                        state.move(event.calculatePan(), event.calculateZoom())
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    state.moving = false
                }
            },
    ) {
        val image = state.image
        if (image == null) {
            Text(
                if (state.failed) "Couldn't read this photo" else "…",
                color = Color.White,
                style = if (state.failed) Small else MaterialTheme.typography.titleLarge,
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val (corner, size) = state.placement() ?: return@Canvas
                drawImage(
                    image,
                    dstOffset = IntOffset(corner.x.roundToInt(), corner.y.roundToInt()),
                    dstSize = size,
                    filterQuality = FilterQuality.Medium,
                )
                if (state.moving) {
                    val line = Color.White.copy(alpha = 0.55f)
                    for (i in 1..2) {
                        val x = this.size.width * i / 3f
                        val y = this.size.height * i / 3f
                        drawLine(line, Offset(x, 0f), Offset(x, this.size.height), strokeWidth = 1.dp.toPx())
                        drawLine(line, Offset(0f, y), Offset(this.size.width, y), strokeWidth = 1.dp.toPx())
                    }
                }
            }
        }
    }
}

/**
 * Frames each of [uris] square in turn, full screen, then hands back every photo with its
 * square. Cancel drops them all.
 */
@Composable
fun FrameDialog(uris: List<Uri>, onDone: (List<Pair<Uri, RectF?>>) -> Unit, onCancel: () -> Unit) {
    var index by remember(uris) { mutableIntStateOf(0) }
    val squares = remember(uris) { mutableStateListOf<RectF?>().apply { repeat(uris.size) { add(null) } } }
    val state = remember(uris, index) { FrameState() }
    val last = index == uris.lastIndex
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(Fresh.Page).systemBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                TextButton(onClick = onCancel) { Text("Cancel", color = Fresh.InkSoft) }
                Text(
                    if (uris.size > 1) "Frame it · ${index + 1} of ${uris.size}" else "Frame it",
                    style = MaterialTheme.typography.titleMedium,
                    color = Fresh.Ink,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                TextButton(
                    enabled = state.image != null || state.failed,
                    onClick = {
                        squares[index] = state.square()
                        if (last) onDone(uris.zip(squares.toList())) else index++
                    },
                ) {
                    Text(if (last) "Done" else "Next →", color = Fresh.GreenDeep, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.weight(1f))
            SquareFrame(uris[index], state)
            Text(
                "Pinch and drag to frame it",
                style = Small,
                color = Fresh.InkSoft,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp),
            )
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(24.dp))
        }
    }
}
