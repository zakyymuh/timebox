package dev.zakyymuh.timebox.ui.collection

import dev.zakyymuh.timebox.ui.icons.Glyph
import dev.zakyymuh.timebox.ui.icons.Glyphs
import dev.zakyymuh.timebox.ui.icons.IconButtonRound
import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.timebox.ServiceLocator
import dev.zakyymuh.timebox.data.Gallery
import dev.zakyymuh.timebox.ui.theme.Fresh
import dev.zakyymuh.timebox.ui.theme.Small

/**
 * A new plant starts with its photo, like a new post: the chosen photo big in a square to
 * frame, the phone's recent photos underneath, the camera first. Next goes on with the
 * photo framed; Skip goes on without one.
 */
@Composable
fun PhotoStep(
    title: String,
    /** False while off screen (the Register page beside Home): nothing is asked for then. */
    active: Boolean,
    /** Floats at the bottom, over the grid: the Collection | Wish switch. */
    kindSwitch: (@Composable () -> Unit)?,
    chosen: Uri?,
    onChoose: (Uri) -> Unit,
    frame: FrameState,
    onClose: () -> Unit,
    onSkip: () -> Unit,
    onNext: (Uri) -> Unit,
) {
    val context = LocalContext.current
    val gallery = remember { Gallery(context) }
    var allowed by remember { mutableStateOf(gallery.allowed()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = gallery.allowed()
    }
    LaunchedEffect(active) {
        if (active && !allowed && !asked) {
            asked = true
            ask.launch(gallery.permissions)
        }
    }
    val recent by produceState(emptyList<Uri>(), allowed) { value = gallery.recent() }
    // Instagram picks the newest photo straight away.
    LaunchedEffect(recent, active) { if (active && chosen == null) recent.firstOrNull()?.let(onChoose) }

    var shot by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) shot?.let(onChoose)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(onChoose)
    }

    Scaffold(containerColor = Fresh.Page) { insets ->
      Box(Modifier.padding(insets).fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
                IconButtonRound(Glyphs.Close, onClick = onClose, container = Fresh.Page, description = "Close")
                Text(title, style = MaterialTheme.typography.titleLarge, color = Fresh.Ink, modifier = Modifier.weight(1f))
                TextButton(onClick = onSkip) { Text("Skip", color = Fresh.InkSoft) }
                TextButton(onClick = { chosen?.let(onNext) }, enabled = chosen != null && (frame.image != null || frame.failed)) {
                    Text("Next", color = if (chosen != null) Fresh.GreenDeep else Fresh.InkSoft, fontWeight = FontWeight.Bold)
                }
            }
            if (chosen != null) {
                SquareFrame(chosen, frame)
            } else {
                EmptyFrame()
            }
            Text(
                if (chosen != null) "Pinch and drag to frame it" else "Take a photo or pick one below",
                style = Small,
                color = Fresh.InkSoft,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp),
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                item(key = "camera") {
                    Tile(Glyphs.Camera, "Camera") {
                        val uri = ServiceLocator.photoStore(context).cameraUri()
                        shot = uri
                        try {
                            camera.launch(uri)
                        } catch (e: ActivityNotFoundException) {
                            Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                item(key = "picker") {
                    Tile(Glyphs.Gallery, if (allowed) "More" else "Gallery") {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }
                if (!allowed) {
                    item(key = "allow") {
                        Tile(Glyphs.Unlock, "Show my photos") { ask.launch(gallery.permissions) }
                    }
                }
                items(recent, key = { it.toString() }) { uri ->
                    Thumb(gallery, uri, picked = uri == chosen) { onChoose(uri) }
                }
                // Room to scroll the last row out from under the switch.
                if (kindSwitch != null) item(key = "room", span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.height(88.dp)) }
            }
        }
        kindSwitch?.let {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)) { it() }
        }
      }
    }
}

/** Before any photo: an empty square with a softly pulsing outline. */
@Composable
private fun EmptyFrame() {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "outline",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .padding(16.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Fresh.Pastel)
            .border(3.dp, Fresh.Green.copy(alpha = pulse), RoundedCornerShape(28.dp)),
    ) {
        Glyph(Glyphs.Camera, tint = Fresh.GreenDeep, size = 64.dp)
    }
}

@Composable
private fun Tile(glyph: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.aspectRatio(1f).background(Fresh.Card).clickable(onClick = onClick),
    ) {
        Glyph(glyph, tint = Fresh.Ink, size = 28.dp)
        Text(label, style = Small, color = Fresh.InkSoft, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun Thumb(gallery: Gallery, uri: Uri, picked: Boolean, onClick: () -> Unit) {
    val bitmap by produceState<ImageBitmap?>(null, uri) { value = gallery.thumbnail(uri, 240)?.asImageBitmap() }
    Box(Modifier.aspectRatio(1f).background(Fresh.Card).clickable(onClick = onClick)) {
        bitmap?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
        if (picked) {
            Box(Modifier.matchParentSize().background(Color.White.copy(alpha = 0.45f)).border(3.dp, Fresh.Green))
        }
    }
}
