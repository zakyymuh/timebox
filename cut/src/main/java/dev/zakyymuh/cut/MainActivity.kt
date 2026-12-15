package dev.zakyymuh.cut

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.zakyymuh.cut.ui.CropScreen
import dev.zakyymuh.cut.ui.EditorScreen
import dev.zakyymuh.cut.ui.HomeScreen
import dev.zakyymuh.timebox.ui.theme.Appearance
import dev.zakyymuh.timebox.ui.theme.DailyTheme
import dev.zakyymuh.timebox.ui.theme.Palette

/** CUT's colours: a calm grey room with a soft blue accent. `green` is the accent here. */
val CutLight = Palette(
    page = Color(0xFFE6E7EA),
    card = Color(0xFFF4F4F6),
    ink = Color(0xFF2A2C31),
    inkSoft = Color(0xFF80838B),
    pastel = Color(0xFFE3ECFD),
    green = Color(0xFF5B8DEF),
    greenDeep = Color(0xFF3D6FD6),
    error = Color(0xFFD92D20),
)

val CutDark = Palette(
    page = Color(0xFF1C1D20),
    card = Color(0xFF2A2B2F),
    ink = Color(0xFFEDEDF0),
    inkSoft = Color(0xFF9A9CA3),
    pastel = Color(0xFF25324D),
    green = Color(0xFF7AA3F2),
    greenDeep = Color(0xFFB9CEF8),
    error = Color(0xFFF97066),
)

private enum class Screen { Home, Editor, Crop }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Appearance.start(this, CutLight, CutDark)
        setContent { DailyTheme { CutApp() } }
    }
}

@Composable
private fun CutApp() {
    val editor: EditorViewModel = viewModel()
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }

    val pick = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30),
    ) { uris ->
        if (uris.isNotEmpty()) {
            editor.addClips(uris)
            screen = Screen.Editor
        }
    }
    val pickVideos = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }

    // Without clips there is nothing to edit (e.g. after Android killed the app).
    val shown = if (screen == Screen.Editor && editor.clips.isEmpty() && !editor.adding) Screen.Home else screen

    when (shown) {
        Screen.Home -> {
            LaunchedEffect(Unit) { editor.refreshDrafts() }
            HomeScreen(
                drafts = editor.drafts,
                templates = editor.templates,
                thumbs = editor.draftThumbs,
                onLoadThumb = editor::loadDraftThumb,
                onNew = {
                    editor.newDraft()
                    pickVideos()
                },
                onOpen = { d ->
                    editor.openDraft(d)
                    screen = Screen.Editor
                },
                onRename = editor::renameDraft,
                onDuplicate = editor::duplicateDraft,
                onDelete = editor::deleteDraft,
                onSaveTemplate = editor::saveTemplate,
                onUseTemplate = { t ->
                    editor.newFromTemplate(t)
                    pickVideos()
                },
                onRenameTemplate = editor::renameTemplate,
                onDeleteTemplate = editor::deleteTemplate,
            )
        }
        Screen.Editor -> {
            BackHandler {
                when {
                    editor.captionSheet != CaptionSheet.None -> editor.closeCaptionSheet()
                    editor.editingText -> editor.closeTextSheet()
                    else -> { editor.leave(); screen = Screen.Home }
                }
            }
            EditorScreen(
                editor = editor,
                onBack = { editor.leave(); screen = Screen.Home },
                onAddClips = pickVideos,
                onCrop = { editor.enterCrop(editor.selected); screen = Screen.Crop },
            )
        }
        Screen.Crop -> {
            val index = editor.selected
            val clip = editor.clips.getOrNull(index)
            if (clip == null) {
                screen = Screen.Editor
            } else {
                BackHandler { editor.leaveCrop(); screen = Screen.Editor }
                CropScreen(
                    editor = editor,
                    clip = clip,
                    onCancel = { editor.leaveCrop(); screen = Screen.Editor },
                    onDone = { framing ->
                        editor.leaveCrop()
                        editor.setFraming(index, framing)
                        screen = Screen.Editor
                    },
                )
            }
        }
    }
}
