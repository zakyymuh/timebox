package dev.zakyymuh.cut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.cut.CaptionTest
import dev.zakyymuh.cut.EditorViewModel
import dev.zakyymuh.timebox.ui.common.RoundButton
import dev.zakyymuh.timebox.ui.theme.Fresh

/**
 * Hidden (long-press the CUT title). Answers batch 1's open question: does Moonshine give
 * per-word timings on this phone? If not, captions use the sherpa-onnx fallback.
 */
@Composable
fun CaptionTestScreen(editor: EditorViewModel, onBack: () -> Unit) {
    val clip = editor.clips.getOrNull(editor.selected) ?: editor.clips.firstOrNull()
    Column(Modifier.fillMaxSize().background(Fresh.Page).safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 20.dp)) {
            RoundButton(glyph = "‹", onClick = onBack, description = "Back")
            Text("Caption test", color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(start = 14.dp))
        }
        Text(
            if (clip == null) "Add a clip first." else "Transcribes the selected clip (${clock(clip.lengthMs)}) with Moonshine Small. " +
                "The first run downloads the model, about 164 MB.",
            color = Fresh.InkSoft,
            lineHeight = 22.sp,
        )
        val state = editor.captionTest
        Button(
            onClick = editor::runCaptionTest,
            enabled = clip != null && state !is CaptionTest.Busy,
            colors = ButtonDefaults.buttonColors(containerColor = Fresh.Green, contentColor = Color.White),
            modifier = Modifier.padding(top = 20.dp, bottom = 20.dp),
        ) { Text("Run test") }

        when (state) {
            CaptionTest.Idle -> Unit
            is CaptionTest.Busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = Fresh.Green, modifier = Modifier.padding(end = 12.dp))
                Text(state.step, color = Fresh.Ink)
            }
            is CaptionTest.Failed -> Text("Failed: ${state.message}", color = Fresh.Error)
            is CaptionTest.Result -> {
                Text(
                    state.summary,
                    color = if (state.wordsOk) Fresh.Ink else Fresh.Error,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.lines) { line ->
                        Text(
                            line,
                            color = Fresh.Ink,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Fresh.Card)
                                .padding(16.dp),
                        )
                    }
                }
            }
        }
    }
}
