package dev.zakyymuh.cut.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import dev.zakyymuh.cut.CaptionSheet
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.layout.ContentScale
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import dev.zakyymuh.cut.EditorViewModel
import dev.zakyymuh.cut.ExportState
import dev.zakyymuh.cut.Exporter
import dev.zakyymuh.timebox.core.cut.Timeline
import dev.zakyymuh.timebox.ui.theme.Fresh

/** The editor: top bar, the 9:16 preview, play and time, the filmstrip timeline, a floating navbar. */
@Composable
fun EditorScreen(
    editor: EditorViewModel,
    onBack: () -> Unit,
    onAddClips: () -> Unit,
    onCrop: () -> Unit,
) {
    val context = LocalContext.current
    var volumeFor by remember { mutableStateOf(-1) }

    Box(Modifier.fillMaxSize().background(Fresh.Page)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                // Top bar. Long-press the title to switch the preview engine (a test).
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconCircle(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
                    Text(
                        "CUT",
                        color = Fresh.Ink,
                        fontWeight = FontWeight.Black,
                        fontSize = 22.sp,
                        modifier = Modifier
                            .padding(start = 14.dp)
                            .weight(1f)
                            .pointerInput(Unit) {
                                detectTapGestures(onLongPress = {
                                    val surface = editor.switchPreview()
                                    Toast.makeText(context, if (surface) "Preview: new (SurfaceView)" else "Preview: classic", Toast.LENGTH_SHORT).show()
                                })
                            },
                    )
                    IconCircle(
                        Icons.Rounded.IosShare,
                        "Export",
                        accent = true,
                        enabled = editor.clips.isNotEmpty(),
                        onClick = editor::startExport,
                    )
                }

                // The 9:16 preview, framed exactly like the export. It takes all the free height.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val boxH = if (maxWidth * 16f / 9f < maxHeight) maxWidth * 16f / 9f else maxHeight
                    val playing = editor.clips.getOrNull(editor.playingIndex)
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .aspectRatio(9f / 16f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black)
                            .clickable { editor.togglePlay() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (editor.engine.framesVideo) {
                            // The player already gives the framed 9:16 picture: show it as it is.
                            ContentFrame(
                                editor.player,
                                Modifier.fillMaxSize(),
                                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                                contentScale = ContentScale.Fit,
                                keepContentOnReset = true,
                            )
                            // A SurfaceView ignores the rounded clip; paint the corners over it.
                            RoundCorners(20.dp, Fresh.Page)
                        } else {
                            FramedVideo(editor.player, playing, playing?.framing ?: dev.zakyymuh.timebox.core.cut.Framing(), boxH, Modifier.fillMaxSize())
                        }
                        if (playing != null && playing.id in editor.missing) {
                            Text("This clip's video was deleted", color = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(10.dp))
                        }
                        val sheetOpen = editor.editingText || editor.captionSheet != CaptionSheet.None
                        if (!editor.playing && !sheetOpen) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(64.dp))
                        }
                        CaptionLayer(editor, Modifier.fillMaxSize())
                        TextLayer(editor, Modifier.fillMaxSize())
                    }
                }

                val editing = editor.editingText && editor.texts.any { it.id == editor.selectedText } ||
                    editor.captionSheet != CaptionSheet.None
                if (!editing) {
                // Small play button and the exact time.
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconCircle(
                        if (editor.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play",
                        size = 32.dp,
                        iconSize = 16.dp,
                        onClick = editor::togglePlay,
                    )
                    PlayheadTime(editor, Modifier.padding(start = 10.dp).weight(1f))
                    if (editor.adding) Text("Adding…", color = Fresh.InkSoft, fontSize = 12.sp)
                }

                // The timeline, with a small floating + on its right to add clips at the end.
                Box(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                    ClipTimeline(
                        clips = editor.clips,
                        position = { editor.positionMs },
                        onScrubEnd = editor::endScrub,
                        selected = editor.selected,
                        frames = editor.frames,
                        onScrubBy = editor::scrubBy,
                        onSelect = editor::select,
                        onMove = editor::moveClip,
                        onTrim = editor::trimSelected,
                        texts = editor.texts,
                        selectedText = editor.selectedText,
                        onSelectText = editor::selectText,
                        onTrimText = editor::trimText,
                        onMoveText = editor::moveText,
                        captions = editor.captions,
                        captionsSelected = editor.captionsSelected,
                        selectedCaption = editor.selectedCaption,
                        onSelectCaption = editor::selectCaptions,
                        onTrimCaption = editor::trimCaption,
                    )
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 38.dp, end = 4.dp)
                            .size(36.dp)
                            .shadow(4.dp, RoundedCornerShape(10.dp))
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .clickable(onClick = onAddClips),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Add, "Add clips", tint = Color(0xFF2A2C31), modifier = Modifier.size(20.dp)) }
                }
                }
            }

            val sheetBox = editor.texts.firstOrNull { it.id == editor.selectedText }
            if (editor.editingText && sheetBox != null) {
                TextSheet(editor, sheetBox)
                return@Column
            }
            when (editor.captionSheet) {
                CaptionSheet.Edit -> { CaptionEditSheet(editor); return@Column }
                CaptionSheet.Style -> { CaptionStyleSheet(editor); return@Column }
                CaptionSheet.None -> Unit
            }

            // Floating navbar.
            val has = editor.clips.isNotEmpty()
            Row(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                    .fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .background(Fresh.Card)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            ) {
                // Undo is always first, in every bar.
                NavItem(Icons.AutoMirrored.Rounded.Undo, "Undo", editor.canUndo) { editor.undo() }
                if (editor.captionsSelected) {
                    NavItem(Icons.AutoMirrored.Rounded.ArrowBack, "Clips", true) { editor.clearCaptionSelection() }
                    NavItem(Icons.Rounded.Edit, "Edit", true) { editor.pause(); editor.captionSheet = CaptionSheet.Edit }
                    NavItem(Icons.Rounded.Palette, "Style", true) { editor.captionSheet = CaptionSheet.Style }
                    NavItem(Icons.Rounded.Refresh, "Listen", true) { editor.generateCaptions() }
                    NavItem(Icons.Rounded.Delete, "Delete", true) { editor.deleteCaptions() }
                    return@Row
                }
                if (editor.selectedText >= 0) {
                    NavItem(Icons.AutoMirrored.Rounded.ArrowBack, "Clips", true) { editor.clearTextSelection() }
                    NavItem(Icons.Rounded.Edit, "Edit", true) { editor.editingText = true }
                    NavItem(Icons.Rounded.ContentCut, "Split", true) {
                        if (!editor.splitText()) Toast.makeText(context, "Move the playhead inside the text to split it", Toast.LENGTH_SHORT).show()
                    }
                    NavItem(Icons.Rounded.ContentCopy, "Copy", true) { editor.copyText() }
                    NavItem(Icons.Rounded.Delete, "Delete", true) { editor.deleteText() }
                    return@Row
                }
                // Split sits near the middle, where the thumb is. Rotate lives in Crop.
                NavItem(Icons.Rounded.Crop, "Crop", has) { if (editor.target() >= 0) onCrop() }
                NavItem(Icons.AutoMirrored.Rounded.VolumeUp, "Volume", has) { volumeFor = editor.target() }
                NavItem(Icons.Rounded.ContentCut, "Split", has) {
                    if (!editor.splitAtPlayhead()) Toast.makeText(context, "Too close to a cut to split here", Toast.LENGTH_SHORT).show()
                }
                NavItem(Icons.Rounded.TextFields, "Text", has) { editor.pause(); editor.addText() }
                NavItem(Icons.Rounded.ClosedCaption, "Captions", has) { editor.captionsTool() }
                NavItem(Icons.Rounded.Delete, "Delete", editor.selected in editor.clips.indices) { editor.deleteSelected() }
            }
        }

        val volumeClip = editor.clips.getOrNull(volumeFor)
        if (volumeClip != null) {
            VolumeSheet(
                index = volumeFor,
                volume = volumeClip.volume,
                muted = volumeClip.muted,
                onChange = { v, m -> editor.setVolume(volumeFor, v, m) },
                onAll = { editor.volumeToAll(volumeFor) },
                onDone = {
                    volumeFor = -1
                    editor.endEditSession()
                },
            )
        }

        ListeningOverlay(editor)

        ExportOverlay(
            state = editor.export,
            onCancel = editor::cancelExport,
            onShare = { Exporter.share(context, it) },
            onClose = editor::closeExport,
        )
    }
}

/** The playhead time. Its own composable, so the per-frame update redraws only this text. */
@Composable
private fun PlayheadTime(editor: EditorViewModel, modifier: Modifier) {
    Text(
        "${fine(editor.positionMs)} / ${fine(editor.totalMs)}",
        color = Fresh.Ink,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
}

/** Fills the corners outside a [radius] rounded rectangle with [color]. */
@Composable
private fun RoundCorners(radius: Dp, color: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val r = radius.toPx()
        val corners = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(0f, 0f, size.width, size.height))
            addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r)))
        }
        drawPath(corners, color)
    }
}

/** A round icon button. */
@Composable
fun IconCircle(
    icon: ImageVector,
    description: String,
    accent: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (accent && enabled) Fresh.Green else Fresh.Card)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            description,
            tint = when {
                !enabled -> Fresh.InkSoft.copy(alpha = 0.5f)
                accent -> Color.White
                else -> Fresh.Ink
            },
            modifier = Modifier.size(iconSize),
        )
    }
}

/** An icon with a small label under it. */
@Composable
fun LabeledIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconCircle(icon, label, onClick = onClick)
        Text(label, color = Fresh.InkSoft, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun RowScope.NavItem(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val tint = if (enabled) Fresh.Ink else Fresh.InkSoft.copy(alpha = 0.45f)
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
        Text(label, color = tint, fontSize = 10.5.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 5.dp))
    }
}

/** Per-clip volume: mute, 0–200%, apply to all. */
@Composable
private fun VolumeSheet(
    index: Int,
    volume: Float,
    muted: Boolean,
    onChange: (Float, Boolean) -> Unit,
    onAll: () -> Unit,
    onDone: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF141518).copy(alpha = 0.3f))
            .pointerInput(Unit) { detectTapGestures { onDone() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Fresh.Card)
                .pointerInput(Unit) { detectTapGestures { } }
                .safeDrawingPadding()
                .padding(horizontal = 22.dp, vertical = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 18.dp)) {
                Text("Volume", color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("  ·  Clip ${index + 1}", color = Fresh.InkSoft, fontSize = 14.sp, modifier = Modifier.weight(1f))
                IconCircle(Icons.Rounded.Check, "Done", accent = true, size = 36.dp, iconSize = 18.dp, onClick = onDone)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconCircle(
                    if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    if (muted) "Unmute" else "Mute",
                    onClick = { onChange(volume, !muted) },
                )
                Slider(
                    value = volume,
                    onValueChange = { onChange(it, false) },
                    valueRange = 0f..2f,
                    colors = SliderDefaults.colors(thumbColor = Fresh.Green, activeTrackColor = Fresh.Green),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                Text(
                    if (muted) "Muted" else "${(volume * 100).toInt()}%",
                    color = Fresh.Ink,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(56.dp),
                )
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("100%") { onChange(1f, false) }
                Chip("Apply to all clips", onClick = onAll)
            }
            Spacer(Modifier.padding(bottom = 8.dp))
        }
    }
}

@Composable
private fun Chip(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Fresh.Ink,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Fresh.Page)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun ExportOverlay(
    state: ExportState,
    onCancel: () -> Unit,
    onShare: (android.net.Uri) -> Unit,
    onClose: () -> Unit,
) {
    if (state == ExportState.Idle) return
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(32.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Fresh.Card)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (state) {
                is ExportState.Running -> {
                    Text("Exporting… ${state.percent}%", color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    LinearProgressIndicator(
                        progress = { state.percent / 100f },
                        color = Fresh.Green,
                        modifier = Modifier.padding(vertical = 16.dp).fillMaxWidth(),
                    )
                    Text("1080×1920 · keep CUT open", color = Fresh.InkSoft)
                    OutlinedButton(onClick = onCancel, modifier = Modifier.padding(top = 12.dp)) { Text("Cancel", color = Fresh.Ink) }
                }
                is ExportState.Done -> {
                    Text("Saved to Movies/CUT", color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onClose) { Text("Done", color = Fresh.Ink) }
                        Button(
                            onClick = { onShare(state.uri) },
                            colors = ButtonDefaults.buttonColors(containerColor = Fresh.Green, contentColor = Color.White),
                        ) { Text("Share") }
                    }
                }
                is ExportState.Failed -> {
                    Text("Export failed", color = Fresh.Error, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(state.message, color = Fresh.Ink, modifier = Modifier.padding(vertical = 12.dp))
                    OutlinedButton(onClick = onClose) { Text("Close", color = Fresh.Ink) }
                }
                ExportState.Idle -> Unit
            }
        }
    }
}

/** 7_500 → "0:07". */
fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
