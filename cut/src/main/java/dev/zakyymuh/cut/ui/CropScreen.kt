package dev.zakyymuh.cut.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Rotate90DegreesCcw
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import dev.zakyymuh.cut.EditorViewModel
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.Frame
import dev.zakyymuh.timebox.core.cut.Framing
import dev.zakyymuh.timebox.ui.theme.Fresh

/**
 * The player, framed the way the export will be: [clip] turned and moved so its 9:16 window
 * is a [boxHeight]-tall box in the middle of this composable. A TextureView, because a
 * SurfaceView can't be rotated.
 */
@Composable
fun FramedVideo(player: Player, clip: Clip?, framing: Framing, boxHeight: Dp, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (clip == null) {
            ContentFrame(
                player,
                Modifier.height(boxHeight).aspectRatio(9f / 16f),
                surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                // Between clips the player briefly has no tracks; keep the last frame up rather
                // than flashing the black shutter.
                keepContentOnReset = true,
                contentScale = ContentScale.Crop,
            )
            return@Box
        }
        val win = Frame.window(clip.width, clip.height, framing)
        val density = LocalDensity.current
        val k = with(density) { boxHeight.toPx() } / win.boxH.toFloat()
        val w = with(density) { (clip.width * k).toDp() }
        val h = with(density) { (clip.height * k).toDp() }
        ContentFrame(
            player,
            Modifier
                .wrapContentSize(unbounded = true)
                .requiredSize(w, h)
                .graphicsLayer {
                    rotationZ = -win.degrees
                    translationX = -k * win.centerX.toFloat()
                    translationY = k * win.centerY.toFloat()
                },
            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
                // Between clips the player briefly has no tracks; keep the last frame up rather
                // than flashing the black shutter.
                keepContentOnReset = true,
            contentScale = ContentScale.Fit,
        )
    }
}

/** Full screen: a fixed 9:16 box, the video dragged and pinched under it, an angle dial. */
@Composable
fun CropScreen(editor: EditorViewModel, clip: Clip, onCancel: () -> Unit, onDone: (Framing) -> Unit) {
    var framing by remember(clip.id) { mutableStateOf(clip.framing) }
    var rawAngle by remember(clip.id) { mutableFloatStateOf(clip.framing.angle) }
    LaunchedEffect(clip.id) { editor.showClipForCrop(editor.clips.indexOfFirst { it.id == clip.id }) }

    Column(Modifier.fillMaxSize().background(Fresh.Page).safeDrawingPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconCircle(Icons.Rounded.Close, "Cancel", onClick = onCancel)
            Text(
                "Crop & rotate",
                color = Fresh.Ink,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            IconCircle(Icons.Rounded.Check, "Done", accent = true, onClick = { onDone(framing) })
        }

        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0xFF2B2D31)),
        ) {
            val boxH = min(maxHeight - 48.dp, (maxWidth - 48.dp) * 16f / 9f)
            val boxPx = with(LocalDensity.current) { boxH.toPx() }
            val current by rememberUpdatedState(framing)
            FramedVideo(
                editor.cropPlayer,
                clip,
                framing,
                boxH,
                Modifier.fillMaxSize().pointerInput(clip.id) {
                    detectTransformGestures { _, pan, zoomBy, _ ->
                        var f = current.copy(zoom = (current.zoom * zoomBy).coerceIn(1f, Frame.MAX_ZOOM))
                        val k = boxPx / Frame.window(clip.width, clip.height, f).boxH.toFloat()
                        // Finger right moves the video right, so the window moves left on it.
                        f = Frame.panBy(clip.width, clip.height, f, (-pan.x / k).toDouble(), (pan.y / k).toDouble())
                        framing = f
                    }
                },
            )
            // Dim everything outside the box, then the box, a thirds grid and corners.
            Canvas(Modifier.fillMaxSize()) {
                val bh = boxH.toPx()
                val bw = bh * 9f / 16f
                val box = Rect(Offset((size.width - bw) / 2, (size.height - bh) / 2), Size(bw, bh))
                drawPath(
                    Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(Rect(Offset.Zero, size))
                        addRect(box)
                    },
                    Color(0xFF141518).copy(alpha = 0.6f),
                )
                drawRect(Color.White, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
                val thin = Color.White.copy(alpha = 0.45f)
                for (i in 1..2) {
                    drawLine(thin, Offset(box.left + bw * i / 3, box.top), Offset(box.left + bw * i / 3, box.bottom), 1.dp.toPx())
                    drawLine(thin, Offset(box.left, box.top + bh * i / 3), Offset(box.right, box.top + bh * i / 3), 1.dp.toPx())
                }
                val c = 18.dp.toPx()
                val sw = 4.dp.toPx()
                for ((x, dx) in listOf(box.left to 1f, box.right to -1f)) for ((y, dy) in listOf(box.top to 1f, box.bottom to -1f)) {
                    drawLine(Color.White, Offset(x, y), Offset(x + dx * c, y), sw)
                    drawLine(Color.White, Offset(x, y), Offset(x, y + dy * c), sw)
                }
            }
        }

        Text(
            "%s%.1f°".format(if (framing.angle > 0) "+" else "", framing.angle),
            color = Fresh.Ink,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp, bottom = 4.dp),
        )
        AngleDial(rawAngle) {
            rawAngle = it
            framing = framing.copy(angle = Frame.angle(it))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
        ) {
            // Counterclockwise is positive, as Media3 turns.
            LabeledIcon(Icons.Rounded.Rotate90DegreesCcw, "90° left") {
                framing = framing.copy(quarterTurns = (framing.quarterTurns + 1).mod(4), panX = 0f, panY = 0f)
            }
            LabeledIcon(Icons.Rounded.Rotate90DegreesCw, "90° right") {
                framing = framing.copy(quarterTurns = (framing.quarterTurns + 3).mod(4), panX = 0f, panY = 0f)
            }
            LabeledIcon(Icons.Rounded.RestartAlt, "Reset") {
                framing = Framing()
                rawAngle = 0f
            }
        }
    }
}

/** A ruler from -45° to +45° that slides under a fixed needle. */
@Composable
private fun AngleDial(angle: Float, onChange: (Float) -> Unit) {
    val now by rememberUpdatedState(angle)
    val ink = Fresh.Ink
    val soft = Fresh.InkSoft
    val accent = Fresh.Green
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, dx ->
                    change.consume()
                    onChange((now - dx / 8.dp.toPx()).coerceIn(-Frame.MAX_ANGLE, Frame.MAX_ANGLE))
                }
            },
    ) {
        val perDeg = 8.dp.toPx()
        val mid = size.width / 2
        for (d in -45..45) {
            val x = mid + (d - angle) * perDeg
            if (x < 0 || x > size.width) continue
            val major = d % 5 == 0
            val len = if (major) 18.dp.toPx() else 10.dp.toPx()
            drawLine(if (major) ink else soft, Offset(x, size.height - 8.dp.toPx() - len), Offset(x, size.height - 8.dp.toPx()), 1.dp.toPx())
        }
        drawLine(accent, Offset(mid, 4.dp.toPx()), Offset(mid, size.height - 4.dp.toPx()), 2.dp.toPx())
    }
}
