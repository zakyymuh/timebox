package dev.zakyymuh.cut.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.ui.compose.ContentFrame
import dev.zakyymuh.cut.EditorViewModel
import dev.zakyymuh.cut.ExportState
import dev.zakyymuh.cut.Exporter
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.Timeline
import dev.zakyymuh.timebox.ui.common.RoundButton
import dev.zakyymuh.timebox.ui.theme.Fresh

/** The one editing screen: preview on top, the clip timeline, then tools for the selected clip. */
@Composable
fun EditorScreen(
    editor: EditorViewModel,
    onBack: () -> Unit,
    onAddClips: () -> Unit,
    onCaptionTest: () -> Unit,
) {
    val context = LocalContext.current
    var trimming by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Fresh.Page)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
            // Top bar. Long-press the title for the hidden caption test.
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(glyph = "‹", onClick = onBack, description = "Back")
                Text(
                    "CUT",
                    color = Fresh.Ink,
                    fontWeight = FontWeight.Black,
                    fontSize = 22.sp,
                    modifier = Modifier
                        .padding(start = 14.dp)
                        .pointerInput(Unit) { detectTapGestures(onLongPress = { onCaptionTest() }) },
                )
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = onAddClips, border = BorderStroke(1.dp, Fresh.InkSoft)) {
                    Text("+ Clips", color = Fresh.Ink)
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = editor::startExport,
                    enabled = editor.clips.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Fresh.Green, contentColor = Color.White),
                ) { Text("Export", fontWeight = FontWeight.Bold) }
            }

            // 9:16 preview, filled like the export.
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .clickable { editor.togglePlay() },
                ) {
                    ContentFrame(editor.player, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (!editor.playing) {
                        Text("▶", color = Color.White.copy(alpha = 0.85f), fontSize = 44.sp, modifier = Modifier.align(Alignment.Center))
                    }
                }
            }

            // Time and split.
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(glyph = if (editor.playing) "❚❚" else "▶", onClick = editor::togglePlay, size = 44.dp, description = "Play")
                Text(
                    "${clock(editor.positionMs)} / ${clock(editor.totalMs)}",
                    color = Fresh.Ink,
                    modifier = Modifier.padding(start = 12.dp).weight(1f),
                )
                if (editor.adding) Text("Adding…", color = Fresh.InkSoft)
            }

            ClipStrip(editor)

            // Tools for the selected clip.
            val clip = editor.clips.getOrNull(editor.selected)
            if (clip != null) {
                if (trimming) TrimPanel(clip, onTrim = editor::trimSelected, onDone = { trimming = false })
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Tool("◀ Move", enabled = editor.selected > 0) { editor.moveSelected(-1) }
                    Tool("Move ▶", enabled = editor.selected < editor.clips.lastIndex) { editor.moveSelected(1) }
                    Tool(if (trimming) "Trim ✓" else "Trim") { trimming = !trimming }
                    Tool("Split") {
                        if (!editor.splitAtPlayhead()) {
                            Toast.makeText(context, "Move the playhead away from the cut to split", Toast.LENGTH_SHORT).show()
                        }
                    }
                    Tool("Delete") {
                        trimming = false
                        editor.deleteSelected()
                    }
                }
            } else {
                Text(
                    "Tap a clip to edit it",
                    color = Fresh.InkSoft,
                    modifier = Modifier.padding(vertical = 18.dp).align(Alignment.CenterHorizontally),
                )
            }
        }

        ExportOverlay(
            state = editor.export,
            onCancel = editor::cancelExport,
            onShare = { Exporter.share(context, it) },
            onClose = editor::closeExport,
        )
    }
}

/** The clips side by side, each as wide as it is long, with the playhead inside the one playing. */
@Composable
private fun ClipStrip(editor: EditorViewModel) {
    val clips = editor.clips
    val playing = Timeline.locate(clips, editor.positionMs)
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        clips.forEachIndexed { i, clip ->
            LaunchedEffect(clip.id) { editor.loadThumb(clip) }
            val width = (clip.lengthMs / 1000f * 40f).coerceIn(56f, 400f).dp
            val chosen = i == editor.selected
            Box(
                Modifier
                    .width(width)
                    .height(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Fresh.Card)
                    .border(if (chosen) 3.dp else 0.dp, if (chosen) Fresh.Green else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { editor.select(i) },
            ) {
                editor.thumbs[clip.id]?.let {
                    Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Text(
                    clock(clip.lengthMs),
                    color = Color.White,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp),
                )
                if (playing?.index == i) {
                    val fraction = (playing.sourceMs - clip.startMs).toFloat() / clip.lengthMs.coerceAtLeast(1)
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(2.dp)
                            .offset(x = width * fraction.coerceIn(0f, 1f))
                            .background(Color.White),
                    )
                }
            }
        }
    }
}

/** Two handles over the whole source: what's between them is what plays. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrimPanel(clip: Clip, onTrim: (Long, Long) -> Unit, onDone: () -> Unit) {
    var range by remember(clip.id, clip.startMs, clip.endMs) {
        mutableStateOf(clip.startMs.toFloat()..clip.endMs.toFloat())
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Fresh.Card)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Trim  ${clock(range.start.toLong())} – ${clock(range.endInclusive.toLong())}",
                color = Fresh.Ink,
                modifier = Modifier.weight(1f),
            )
            Text("Done", color = Fresh.Green, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onDone).padding(6.dp))
        }
        RangeSlider(
            value = range,
            onValueChange = { range = it },
            valueRange = 0f..clip.sourceMs.toFloat(),
            onValueChangeFinished = { onTrim(range.start.toLong(), range.endInclusive.toLong()) },
            colors = SliderDefaults.colors(thumbColor = Fresh.Green, activeTrackColor = Fresh.Green),
        )
    }
}

@Composable
private fun Tool(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        color = if (enabled) Fresh.Ink else Fresh.InkSoft.copy(alpha = 0.5f),
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Fresh.Card)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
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
            .background(Color.Black.copy(alpha = 0.6f))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(32.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Fresh.Page)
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
