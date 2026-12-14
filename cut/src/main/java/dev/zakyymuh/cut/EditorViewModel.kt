package dev.zakyymuh.cut

import android.app.Application
import android.media.MediaMetadataRetriever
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
import dev.zakyymuh.cut.ui.frameKey
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.Framing
import dev.zakyymuh.timebox.core.cut.Timeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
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

    /** Filmstrip frames, by `frameKey(uri, second)`. */
    val frames = mutableStateMapOf<String, ImageBitmap>()
    private var framesJob: Job? = null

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
                // Each clip's own volume. The preview tops out at 100%; the export goes to 200%.
                clips.getOrNull(index)?.let { c -> player.volume = if (c.muted) 0f else c.volume.coerceAtMost(1f) }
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
        framesJob?.cancel()
        frames.clear()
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
    }

    /** The clip a tool works on: the selected one, else the one under the playhead (and selects it). */
    fun target(): Int {
        if (selected !in clips.indices) selected = Timeline.locate(clips, positionMs)?.index ?: -1
        return selected
    }

    /** Puts the playhead at the start of clip [index]. */
    fun showClip(index: Int) {
        if (index in clips.indices) seekTo(Timeline.startOf(clips, index))
    }

    fun setFraming(index: Int, framing: Framing) {
        if (index !in clips.indices) return
        clips = clips.mapIndexed { i, c -> if (i == index) c.copy(framing = framing) else c }
    }

    fun setVolume(index: Int, volume: Float, muted: Boolean) {
        if (index !in clips.indices) return
        clips = clips.mapIndexed { i, c -> if (i == index) c.copy(volume = volume.coerceIn(0f, 2f), muted = muted) else c }
    }

    fun volumeToAll(from: Int) {
        val c = clips.getOrNull(from) ?: return
        clips = clips.map { it.copy(volume = c.volume, muted = c.muted) }
    }

    /** Scrubbing the timeline: pauses and moves the playhead by [deltaMs]. */
    fun scrubBy(deltaMs: Long) {
        player.pause()
        seekTo((positionMs + deltaMs).coerceIn(0, totalMs))
    }

    /** One frame back (-1) or forward (+1), at the frame rate of the clip under the playhead. */
    fun stepFrame(direction: Int) {
        val clip = Timeline.locate(clips, positionMs)?.let { clips[it.index] } ?: return
        val frameMs = (1000f / clip.frameRate.coerceAtLeast(1f)).toLong().coerceAtLeast(1)
        scrubBy(direction * frameMs)
    }

    /** Long-press drag on the timeline: clip [from] goes to position [to]. */
    fun moveClip(from: Int, to: Int) {
        if (from !in clips.indices || to !in clips.indices) return
        set(Timeline.move(clips, from, to), positionMs)
        selected = to
    }

    fun trimSelected(startMs: Long, endMs: Long) {
        val index = selected
        if (index !in clips.indices) return
        set(Timeline.trim(clips, index, startMs, endMs), Timeline.startOf(clips, index))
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
        loadFrames()
    }

    /** One small frame per second of every clip, loaded in the background, a source at a time. */
    private fun loadFrames() {
        val wanted = clips.groupBy { it.uri }.mapValues { (_, cs) ->
            cs.flatMap { c -> (c.startMs / 1000)..((c.endMs - 1) / 1000) }.toSortedSet()
        }
        framesJob?.cancel()
        framesJob = viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            for ((uri, seconds) in wanted) {
                val missing = seconds.filter { !frames.containsKey(frameKey(uri, it)) }
                if (missing.isEmpty()) continue
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(app, Uri.parse(uri))
                    for (second in missing) {
                        ensureActive()
                        val bitmap = ClipProbe.frame(retriever, second * 1000) ?: continue
                        val image = bitmap.asImageBitmap()
                        withContext(Dispatchers.Main) { frames[frameKey(uri, second)] = image }
                    }
                } catch (e: Exception) {
                    // A clip that can't be read just shows no frames.
                } finally {
                    retriever.release()
                }
            }
        }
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
