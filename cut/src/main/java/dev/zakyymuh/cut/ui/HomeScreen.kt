package dev.zakyymuh.cut.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.cut.Draft
import dev.zakyymuh.timebox.ui.theme.Fresh

/** Home: New video, then the drafts as a 3-per-row grid like an Instagram profile. */
@Composable
fun HomeScreen(
    drafts: List<Draft>,
    thumbs: Map<String, ImageBitmap>,
    onLoadThumb: (Draft) -> Unit,
    onNew: () -> Unit,
    onOpen: (Draft) -> Unit,
    onRename: (Draft, String) -> Unit,
    onDuplicate: (Draft) -> Unit,
    onDelete: (Draft) -> Unit,
) {
    var menuFor by remember { mutableStateOf<Draft?>(null) }
    var renaming by remember { mutableStateOf<Draft?>(null) }
    var deleting by remember { mutableStateOf<Draft?>(null) }

    Box(Modifier.fillMaxSize().background(Fresh.Page)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text("CUT", color = Fresh.Ink, fontWeight = FontWeight.Black, fontSize = 34.sp, modifier = Modifier.padding(top = 30.dp))
                    Text("Clips in, one 9:16 video out.", color = Fresh.InkSoft, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 22.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(Fresh.Green)
                            .clickable(onClick = onNew)
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Add, null, tint = Color.White) }
                        Column(Modifier.padding(start = 14.dp)) {
                            Text("New video", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text("Pick clips from the gallery", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
                        Text("Drafts", color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                        if (drafts.isNotEmpty()) Text("${drafts.size} · newest first", color = Fresh.InkSoft, fontSize = 13.sp)
                    }
                }
            }
            if (drafts.isEmpty()) {
                item(span = { GridItemSpan(3) }) {
                    Column(Modifier.fillMaxWidth().padding(top = 50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(Fresh.Card), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ContentCut, null, tint = Fresh.InkSoft, modifier = Modifier.size(30.dp))
                        }
                        Text(
                            "No drafts yet.\nYour edits save here on their own.",
                            color = Fresh.InkSoft,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    }
                }
            }
            items(drafts, key = { it.id }) { d ->
                LaunchedEffect(d.id) { onLoadThumb(d) }
                Tile(d, thumbs[d.id], onOpen = { onOpen(d) }, onLongPress = { menuFor = d })
            }
        }

        menuFor?.let { d ->
            Box(
                Modifier.fillMaxSize().background(Color(0xFF141518).copy(alpha = 0.35f)).pointerInput(Unit) { detectTapGestures { menuFor = null } },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Column(
                    Modifier
                        .safeDrawingPadding()
                        .padding(12.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(Fresh.Card)
                        .padding(8.dp),
                ) {
                    Text(d.name, color = Fresh.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                    Action(Icons.Rounded.Edit, "Rename") { menuFor = null; renaming = d }
                    Action(Icons.Rounded.ContentCopy, "Duplicate") { menuFor = null; onDuplicate(d) }
                    Action(Icons.Rounded.Delete, "Delete draft", danger = true) { menuFor = null; deleting = d }
                }
            }
        }

        renaming?.let { d ->
            var name by remember(d.id) { mutableStateOf(d.name) }
            AlertDialog(
                onDismissRequest = { renaming = null },
                title = { Text("Rename") },
                text = { OutlinedTextField(name, { name = it }, singleLine = true) },
                confirmButton = { TextButton({ onRename(d, name); renaming = null }) { Text("Save", color = Fresh.Green) } },
                dismissButton = { TextButton({ renaming = null }) { Text("Cancel", color = Fresh.Ink) } },
            )
        }
        deleting?.let { d ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text("Delete \"${d.name}\"?") },
                text = { Text("Only the draft goes. Your videos stay in the gallery.") },
                confirmButton = { TextButton({ onDelete(d); deleting = null }) { Text("Delete", color = Fresh.Error) } },
                dismissButton = { TextButton({ deleting = null }) { Text("Cancel", color = Fresh.Ink) } },
            )
        }
    }
}

@Composable
private fun Tile(d: Draft, thumb: ImageBitmap?, onOpen: () -> Unit, onLongPress: () -> Unit) {
    Box(
        Modifier
            .aspectRatio(9f / 16f)
            .background(Color(0xFF3A3D44))
            .pointerInput(d.id) { detectTapGestures(onTap = { onOpen() }, onLongPress = { onLongPress() }) },
    ) {
        if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(13.dp))
            Text(clock(d.lengthMs), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            d.name,
            color = Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(7.dp),
        )
        if (d.exported) Badge("✓", Color.White.copy(alpha = 0.9f), Color(0xFF2A2C31), Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun Badge(text: String, bg: Color, fg: Color, modifier: Modifier) {
    Box(modifier.padding(6.dp).size(18.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) Fresh.Error else Fresh.Ink
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, color = tint, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 14.dp))
    }
}
