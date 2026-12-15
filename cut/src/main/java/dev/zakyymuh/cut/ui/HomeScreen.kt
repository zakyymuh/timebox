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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import dev.zakyymuh.cut.Template
import dev.zakyymuh.cut.TextRender
import dev.zakyymuh.timebox.core.cut.ExportSpec
import kotlin.math.roundToInt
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

/**
 * Home: New video, then two rows that scroll right: the drafts (newest first) and the
 * templates. Long-press a tile for its menu.
 */
@Composable
fun HomeScreen(
    drafts: List<Draft>,
    templates: List<Template>,
    thumbs: Map<String, ImageBitmap>,
    onLoadThumb: (Draft) -> Unit,
    onNew: () -> Unit,
    onOpen: (Draft) -> Unit,
    onRename: (Draft, String) -> Unit,
    onDuplicate: (Draft) -> Unit,
    onDelete: (Draft) -> Unit,
    onSaveTemplate: (Draft, String) -> Unit,
    onUseTemplate: (Template) -> Unit,
    onRenameTemplate: (Template, String) -> Unit,
    onDeleteTemplate: (Template) -> Unit,
) {
    var menuFor by remember { mutableStateOf<Draft?>(null) }
    var renaming by remember { mutableStateOf<Draft?>(null) }
    var deleting by remember { mutableStateOf<Draft?>(null) }
    var templating by remember { mutableStateOf<Draft?>(null) }
    var templateMenu by remember { mutableStateOf<Template?>(null) }
    var renamingTemplate by remember { mutableStateOf<Template?>(null) }
    var deletingTemplate by remember { mutableStateOf<Template?>(null) }

    Box(Modifier.fillMaxSize().background(Fresh.Page)) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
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
            }

            RowTitle("Drafts", if (drafts.isNotEmpty()) "${drafts.size}" else null)
            if (drafts.isEmpty()) {
                Hint(Icons.Rounded.ContentCut, "No drafts yet. Your edits save here on their own.")
            } else {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(drafts, key = { it.id }) { d ->
                        LaunchedEffect(d.id) { onLoadThumb(d) }
                        Tile(d, thumbs[d.id], onOpen = { onOpen(d) }, onLongPress = { menuFor = d })
                    }
                }
            }

            RowTitle("Templates", if (templates.isNotEmpty()) "${templates.size}" else null)
            if (templates.isEmpty()) {
                Hint(Icons.Rounded.Bookmarks, "Long-press a draft → Save as template.")
            } else {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(templates, key = { it.id }) { t ->
                        TemplateTile(t, onUse = { onUseTemplate(t) }, onLongPress = { templateMenu = t })
                    }
                }
            }
        }

        menuFor?.let { d ->
            Menu(d.name, onDismiss = { menuFor = null }) {
                Action(Icons.Rounded.Edit, "Rename") { menuFor = null; renaming = d }
                Action(Icons.Rounded.ContentCopy, "Duplicate") { menuFor = null; onDuplicate(d) }
                Action(Icons.Rounded.Bookmarks, "Save as template") { menuFor = null; templating = d }
                Action(Icons.Rounded.Delete, "Delete draft", danger = true) { menuFor = null; deleting = d }
            }
        }
        templateMenu?.let { t ->
            Menu(t.name, onDismiss = { templateMenu = null }) {
                Action(Icons.Rounded.Edit, "Rename") { templateMenu = null; renamingTemplate = t }
                Action(Icons.Rounded.Delete, "Delete template", danger = true) { templateMenu = null; deletingTemplate = t }
            }
        }

        renaming?.let { d -> NameDialog("Rename", d.name, onDone = { onRename(d, it) }, onClose = { renaming = null }) }
        templating?.let { d -> NameDialog("Save as template", d.name, onDone = { onSaveTemplate(d, it) }, onClose = { templating = null }) }
        renamingTemplate?.let { t -> NameDialog("Rename", t.name, onDone = { onRenameTemplate(t, it) }, onClose = { renamingTemplate = null }) }
        deleting?.let { d ->
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text("Delete \"${d.name}\"?") },
                text = { Text("Only the draft goes. Your videos stay in the gallery.") },
                confirmButton = { TextButton({ onDelete(d); deleting = null }) { Text("Delete", color = Fresh.Error) } },
                dismissButton = { TextButton({ deleting = null }) { Text("Cancel", color = Fresh.Ink) } },
            )
        }
        deletingTemplate?.let { t ->
            AlertDialog(
                onDismissRequest = { deletingTemplate = null },
                title = { Text("Delete \"${t.name}\"?") },
                text = { Text("Only the template goes. Drafts made from it stay.") },
                confirmButton = { TextButton({ onDeleteTemplate(t); deletingTemplate = null }) { Text("Delete", color = Fresh.Error) } },
                dismissButton = { TextButton({ deletingTemplate = null }) { Text("Cancel", color = Fresh.Ink) } },
            )
        }
    }
}

private val TILE_W = 96.dp

@Composable
private fun RowTitle(title: String, count: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, color = Fresh.Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (count != null) Text(count, color = Fresh.InkSoft, fontSize = 13.sp)
    }
}

@Composable
private fun Hint(icon: ImageVector, text: String) {
    Row(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Fresh.Card)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Fresh.InkSoft, modifier = Modifier.size(22.dp))
        Text(text, color = Fresh.InkSoft, fontSize = 13.5.sp, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Menu(title: String, onDismiss: () -> Unit, actions: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0xFF141518).copy(alpha = 0.35f)).pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .safeDrawingPadding()
                .padding(12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Fresh.Card)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(8.dp),
        ) {
            Text(title, color = Fresh.InkSoft, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
            actions()
        }
    }
}

@Composable
private fun NameDialog(title: String, start: String, onDone: (String) -> Unit, onClose: () -> Unit) {
    var name by remember(start) { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        confirmButton = { TextButton({ onDone(name); onClose() }) { Text("Save", color = Fresh.Green) } },
        dismissButton = { TextButton(onClose) { Text("Cancel", color = Fresh.Ink) } },
    )
}

/** A template: its first text, drawn as it will look, on a dark 9:16 tile. */
@Composable
private fun TemplateTile(t: Template, onUse: () -> Unit, onLongPress: () -> Unit) {
    val context = LocalContext.current
    BoxWithConstraints(
        Modifier
            .width(TILE_W)
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF2A2C31))
            .pointerInput(t.id) { detectTapGestures(onTap = { onUse() }, onLongPress = { onLongPress() }) },
    ) {
        val density = LocalDensity.current
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val first = t.texts.filter { it.text.isNotBlank() }.minByOrNull { it.startMs }
        val bmp = first?.let { TextRender.bitmap(context, it) }
        if (first != null && bmp != null) {
            val k = wPx / ExportSpec.WIDTH
            val bw = bmp.width * k
            val bh = bmp.height * k
            val image = remember(bmp) { bmp.asImageBitmap() }
            Image(
                image,
                null,
                modifier = Modifier
                    .offset { IntOffset((first.x * wPx - bw / 2).roundToInt(), (first.y * hPx - bh / 2).roundToInt()) }
                    .requiredSize(with(density) { bw.toDp() }, with(density) { bh.toDp() }),
            )
        } else {
            Icon(Icons.Rounded.Bookmarks, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.align(Alignment.Center).size(26.dp))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
        Text(
            t.name,
            color = Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(7.dp),
        )
    }
}

@Composable
private fun Tile(d: Draft, thumb: ImageBitmap?, onOpen: () -> Unit, onLongPress: () -> Unit) {
    Box(
        Modifier
            .width(TILE_W)
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(12.dp))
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
