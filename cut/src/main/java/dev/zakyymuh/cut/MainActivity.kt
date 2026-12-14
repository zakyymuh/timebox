package dev.zakyymuh.cut

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.zakyymuh.cut.ui.CaptionTestScreen
import dev.zakyymuh.cut.ui.EditorScreen
import dev.zakyymuh.cut.ui.HomeScreen
import dev.zakyymuh.timebox.ui.theme.Appearance
import dev.zakyymuh.timebox.ui.theme.DailyTheme
import dev.zakyymuh.timebox.ui.theme.Palette

/** CUT's colours: a dark editing room with a hot coral accent (the icon's scissors). */
val CutLight = Palette(
    page = Color(0xFFFFFFFF),
    card = Color(0xFFF2F2F4),
    ink = Color(0xFF17171A),
    inkSoft = Color(0xFF6B6B73),
    pastel = Color(0xFFFFE1D9),
    green = Color(0xFFFF5A36),
    greenDeep = Color(0xFFB8321A),
    error = Color(0xFFD92D20),
)

val CutDark = Palette(
    page = Color(0xFF17171A),
    card = Color(0xFF242428),
    ink = Color(0xFFEDEDF0),
    inkSoft = Color(0xFF9A9AA3),
    pastel = Color(0xFF4A2219),
    green = Color(0xFFFF6A47),
    greenDeep = Color(0xFFFFB9A6),
    error = Color(0xFFF97066),
)

private enum class Screen { Home, Editor, CaptionTest }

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
        Screen.Home -> HomeScreen(
            hasEdit = editor.clips.isNotEmpty(),
            onNew = {
                editor.clear()
                pickVideos()
            },
            onContinue = { screen = Screen.Editor },
        )
        Screen.Editor -> {
            BackHandler { editor.pause(); screen = Screen.Home }
            EditorScreen(
                editor = editor,
                onBack = { editor.pause(); screen = Screen.Home },
                onAddClips = pickVideos,
                onCaptionTest = { editor.pause(); screen = Screen.CaptionTest },
            )
        }
        Screen.CaptionTest -> {
            BackHandler { screen = Screen.Editor }
            CaptionTestScreen(editor = editor, onBack = { screen = Screen.Editor })
        }
    }
}
