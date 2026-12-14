package dev.zakyymuh.cut

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.Timeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the hidden caption test is doing. */
sealed interface CaptionTest {
    data object Idle : CaptionTest
    data class Busy(val step: String) : CaptionTest
    data class Result(val summary: String, val wordsOk: Boolean, val lines: List<String>) : CaptionTest
    data class Failed(val message: String) : CaptionTest
}

/**
 * The edit in progress: the clip list, what's selected, the preview player and the export.
 * Every list change goes through [Timeline], then reloads the preview at the same spot.
 */
class EditorViewModel(app: Application) : AndroidViewModel(app) {
    val player: ExoPlayer = ExoPlayer.Builder(app).build()
    private val exporter = Exporter(app)

    var clips by mutableStateOf<List<Clip>>(emptyList())
        private set
    var selected by mutableIntStateOf(-1)
    var positionMs by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var adding by mutableStateOf(false)
        private set
    var export by mutableStateOf<ExportState>(ExportState.Idle)
        private set
    var captionTest by mutableStateOf<CaptionTest>(CaptionTest.Idle)
        private set

    /** Timeline thumbnails, by clip id. */
    val thumbs = mutableStateMapOf<Long, ImageBitmap>()

    private var nextId = 1L

    val totalMs: Long get() = Timeline.totalMs(clips)

    init {
        // The playhead. Polling is simplest: ExoPlayer has no position callback.
        viewModelScope.launch {
            while (isActive) {
                val index = player.currentMediaItemIndex
                if (index in clips.indices) {
                    positionMs = Timeline.startOf(clips, index) + player.currentPosition
                }
                playing = player.isPlaying
                val e = export
                if (e is ExportState.Running) exporter.percent()?.let { if (it != e.percent) export = ExportState.Running(it) }
                delay(50)
            }
        }
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                // Played to the end: the next play starts from the top.
                if (state == Player.STATE_ENDED) {
                    player.pause()
                    seekTo(0)
                }
            }
        })
    }

    fun addClips(uris: List<Uri>) {
        viewModelScope.launch {
            adding = true
            val app = getApplication<Application>()
            val added = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> ClipProbe.probe(app, uri, nextId++) }
            }
            val at = positionMs
            set(clips + added, at)
            if (selected !in clips.indices && clips.isNotEmpty()) selected = clips.lastIndex
            adding = false
        }
    }

    fun clear() {
        player.stop()
        player.clearMediaItems()
        clips = emptyList()
        selected = -1
        positionMs = 0
        thumbs.clear()
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun pause() = player.pause()

    fun seekTo(timelineMs: Long) {
        val spot = Timeline.locate(clips, timelineMs) ?: return
        player.seekTo(spot.index, spot.sourceMs - clips[spot.index].startMs)
        positionMs = timelineMs.coerceIn(0, totalMs)
    }

    fun select(index: Int) {
        selected = index
        if (index in clips.indices) seekTo(Timeline.startOf(clips, index))
    }

    fun moveSelected(by: Int) {
        val to = selected + by
        if (to !in clips.indices) return
        set(Timeline.move(clips, selected, to), positionMs)
        selected = to
        seekTo(Timeline.startOf(clips, to))
    }

    fun trimSelected(startMs: Long, endMs: Long) {
        val index = selected
        val before = clips.getOrNull(index) ?: return
        set(Timeline.trim(clips, index, startMs, endMs), Timeline.startOf(clips, index))
        if (clips[index].startMs != before.startMs) thumbs.remove(before.id)
    }

    /** Splits at the playhead. False when it's too close to a cut. */
    fun splitAtPlayhead(): Boolean {
        val at = positionMs
        val before = clips.size
        set(Timeline.split(clips, at, nextId++), at)
        if (clips.size == before) return false
        selected = Timeline.locate(clips, at)?.index ?: selected
        return true
    }

    fun deleteSelected() {
        val index = selected
        if (index !in clips.indices) return
        set(Timeline.remove(clips, index), Timeline.startOf(clips, index))
        selected = index.coerceAtMost(clips.lastIndex)
    }

    /** Loads the thumbnail of [clip] if it isn't loaded yet. */
    fun loadThumb(clip: Clip) {
        if (thumbs.containsKey(clip.id)) return
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                ClipProbe.thumbnail(getApplication(), Uri.parse(clip.uri), clip.startMs)
            } ?: return@launch
            thumbs[clip.id] = bitmap.asImageBitmap()
        }
    }

    private fun set(list: List<Clip>, keepAtMs: Long) {
        clips = list
        val spot = Timeline.locate(list, keepAtMs)
        if (spot == null) {
            player.stop()
            player.clearMediaItems()
            positionMs = 0
            return
        }
        player.setMediaItems(list.map { it.mediaItem() }, spot.index, spot.sourceMs - list[spot.index].startMs)
        player.prepare()
        positionMs = keepAtMs.coerceIn(0, Timeline.totalMs(list))
    }

    // ---- export ----

    fun startExport() {
        if (clips.isEmpty() || exporter.isRunning) return
        player.pause()
        exporter.start(clips) { export = it }
    }

    fun cancelExport() {
        exporter.cancel()
        export = ExportState.Idle
    }

    fun closeExport() {
        export = ExportState.Idle
    }

    // ---- hidden caption test (batch 1): does Moonshine give word timings on this phone? ----

    fun runCaptionTest() {
        val clip = clips.getOrNull(selected) ?: clips.firstOrNull() ?: return
        if (captionTest is CaptionTest.Busy) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                captionTest = CaptionTest.Busy("Checking the speech model…")
                val dir = withContext(Dispatchers.IO) {
                    SpeechEngine.download(app) { step -> captionTest = CaptionTest.Busy(step) }
                }
                captionTest = CaptionTest.Busy("Reading the clip's sound…")
                val pcm = withContext(Dispatchers.IO) {
                    AudioPcm.speech(app, Uri.parse(clip.uri), clip.startMs, clip.endMs)
                }
                val seconds = pcm.size / 16_000f
                captionTest = CaptionTest.Busy("Transcribing %.1f s of sound…".format(seconds))
                val started = System.currentTimeMillis()
                val transcript = withContext(Dispatchers.Default) { SpeechEngine.transcribe(dir, pcm) }
                val took = (System.currentTimeMillis() - started) / 1000f

                val lines = transcript.lines.orEmpty()
                val words = lines.sumOf { it.words?.size ?: 0 }
                val shown = lines.map { line ->
                    val timed = line.words.orEmpty().joinToString(" ") { w -> "%s[%.2f–%.2f]".format(w.word, w.start, w.end) }
                    "%.2f s  %s\n%s".format(line.startTime, line.text, timed.ifEmpty { "(no word timings)" })
                }
                captionTest = CaptionTest.Result(
                    summary = "Word timing: " + (if (words > 0) "OK, $words words" else "EMPTY, need the fallback") +
                        "\n${lines.size} lines from %.1f s of sound, transcribed in %.1f s".format(seconds, took),
                    wordsOk = words > 0,
                    lines = shown,
                )
            } catch (e: Throwable) {
                captionTest = CaptionTest.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    override fun onCleared() {
        exporter.cancel()
        player.release()
    }
}
