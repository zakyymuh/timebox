package dev.zakyymuh.cut

import android.app.Application
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import android.view.Choreographer
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import dev.zakyymuh.cut.ui.frameKey
import dev.zakyymuh.timebox.core.cut.Caption
import dev.zakyymuh.timebox.core.cut.CaptionStyle
import dev.zakyymuh.timebox.core.cut.Captions
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.Word
import dev.zakyymuh.timebox.core.cut.Framing
import dev.zakyymuh.timebox.core.cut.History
import dev.zakyymuh.timebox.core.cut.TextBox
import dev.zakyymuh.timebox.core.cut.Texts
import dev.zakyymuh.timebox.core.cut.Timeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Auto captions being made: the model download, then listening clip by clip. */
sealed interface Listening {
    data object Idle : Listening
    /** [progress] is 0..1, or null when there's no telling. */
    data class Busy(val step: String, val progress: Float?) : Listening
    data class Failed(val message: String) : Listening
}

/** Which caption sheet is open. */
enum class CaptionSheet { None, Edit, Style }

/**
 * The edit in progress: the clip list, what's selected, the preview player and the export.
 * Every list change goes through [Timeline], then reloads the preview at the same spot.
 */
class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private companion object {
        const val SURFACE_KEY = "surfacePreview"
    }

    private val prefs = app.getSharedPreferences("cut", android.content.Context.MODE_PRIVATE)

    /** Always there: the crop screen uses it whichever engine plays the editor's preview. */
    private val classic = ClassicPreview(app)
    private var surface: SurfacePreview? = null

    /** What plays the editor's preview; long-press the CUT title to switch (see [PreviewEngine]). */
    var engine by mutableStateOf<PreviewEngine>(classic)
        private set
    val player: Player get() = engine.player
    /** The crop screen's player: always the classic one, which the screen frames itself. */
    val cropPlayer: Player get() = classic.player

    /** While playing, the playhead moves every screen frame (not in 50 ms steps). */
    private val choreographer = Choreographer.getInstance()
    private var ticking = false
    private val frameTick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            readPosition()
            if (player.isPlaying) choreographer.postFrameCallback(this) else ticking = false
        }
    }
    private var scrubbing = false
    private val exporter = Exporter(app)

    var clips by mutableStateOf<List<Clip>>(emptyList())
        private set
    var selected by mutableIntStateOf(-1)
    var positionMs by mutableLongStateOf(0L)
        private set
    /** The clip the player is on, updated the moment it changes (the preview's framing follows it). */
    var playingIndex by mutableIntStateOf(0)
        private set
    var playing by mutableStateOf(false)
        private set
    var adding by mutableStateOf(false)
        private set
    var export by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    // ---- auto captions ----
    var captions by mutableStateOf<List<Caption>>(emptyList())
        private set
    var captionStyle by mutableStateOf(CaptionStyle())
        private set
    /** The captions track is selected (navbar shows the caption tools). */
    var captionsSelected by mutableStateOf(false)
        private set
    /** The caption line whose timing is being trimmed on the timeline, or -1. */
    var selectedCaption by mutableLongStateOf(-1L)
        private set
    var captionSheet by mutableStateOf(CaptionSheet.None)
    var listening by mutableStateOf<Listening>(Listening.Idle)
        private set
    private var listenJob: Job? = null

    var texts by mutableStateOf<List<TextBox>>(emptyList())
        private set
    /** The selected text box, or -1. A selected text and a selected clip never coexist. */
    var selectedText by mutableLongStateOf(-1L)
        private set
    /** The text sheet is open for [selectedText]. */
    var editingText by mutableStateOf(false)

    // ---- the draft being edited ----
    var draftId by mutableStateOf<String?>(null)
        private set
    var draftName by mutableStateOf("")
        private set
    private var exported by mutableStateOf(false)
    /** Clips whose video is gone from the gallery. */
    var missing by mutableStateOf<Set<Long>>(emptySet())
        private set
    var drafts by mutableStateOf<List<Draft>>(emptyList())
        private set
    val draftThumbs = mutableStateMapOf<String, ImageBitmap>()

    /** Filmstrip frames, by `frameKey(uri, second)`. */
    val frames = mutableStateMapOf<String, ImageBitmap>()
    private var framesJob: Job? = null

    private var nextId = 1L

    // ---- undo ----
    private data class EditState(
        val clips: List<Clip>,
        val texts: List<TextBox>,
        val captions: List<Caption>,
        val style: CaptionStyle,
    )

    private val history = History<EditState>()
    var canUndo by mutableStateOf(false)
        private set

    private fun state() = EditState(clips, texts, captions, captionStyle)

    /** Runs one change to the edit and records it as an undo step ([key]: see [History.changed]). */
    private inline fun edit(key: String? = null, change: () -> Unit) {
        val before = state()
        change()
        history.changed(before, state(), key)
        canUndo = history.canUndo
    }

    /** A drag or a sheet is over: the next change is a new undo step. */
    fun endEditSession() = history.endSession()

    fun undo() {
        val s = history.undo() ?: return
        canUndo = history.canUndo
        texts = s.texts
        captions = s.captions
        captionStyle = s.style
        if (s.clips != clips) set(s.clips, positionMs)
        // Whatever was selected may be gone now.
        if (selected !in clips.indices) selected = -1
        if (texts.none { it.id == selectedText }) {
            selectedText = -1
            editingText = false
        }
        if (captions.none { it.id == selectedCaption }) selectedCaption = -1
        if (captions.isEmpty()) {
            captionsSelected = false
            captionSheet = CaptionSheet.None
        }
    }

    // ---- templates ----
    var templates by mutableStateOf<List<Template>>(emptyList())
        private set

    val totalMs: Long get() = Timeline.totalMs(clips)

    init {
        // Autosave: every change to the edit is written half a second after it settles.
        viewModelScope.launch {
            snapshotFlow { listOf(clips, texts, captions, captionStyle, draftName, exported) }
                .drop(1)
                .collectLatest {
                    delay(500)
                    saveNow()
                }
        }
        // Slow housekeeping: the playhead while paused, and export progress. While playing,
        // frameTick moves the playhead every frame.
        viewModelScope.launch {
            while (isActive) {
                if (!ticking) readPosition()
                playing = player.isPlaying
                val e = export
                if (e is ExportState.Running) exporter.percent()?.let { if (it != e.percent) export = ExportState.Running(it) }
                delay(100)
            }
        }
        classic.player.addListener(PlayerListener(classic.player))
        if (prefs.getBoolean(SURFACE_KEY, false)) useEngine(surfacePreview())
    }

    /** Follows [owner]; ignored while it isn't the one playing the preview (the crop screen's). */
    private inner class PlayerListener(private val owner: Player) : Player.Listener {
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            // Switch the framing now, not at the next poll, so a cut doesn't jump.
            if (owner === player) readPosition()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (owner !== player) return
            playing = isPlaying
            if (isPlaying && !ticking) {
                ticking = true
                choreographer.postFrameCallback(frameTick)
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            // Played to the end: the next play starts from the top.
            if (owner === player && state == Player.STATE_ENDED) {
                player.pause()
                seekTo(0)
            }
        }
    }

    private fun surfacePreview(): SurfacePreview =
        surface ?: SurfacePreview(getApplication()).also {
            it.player.addListener(PlayerListener(it.player))
            surface = it
        }

    private fun useEngine(next: PreviewEngine) {
        if (next === engine) return
        engine.player.pause()
        engine.clear()
        engine = next
        if (clips.isNotEmpty()) next.load(clips, positionMs)
    }

    /** Long-press on the title: the other preview engine. Returns whether the new one is on. */
    fun switchPreview(): Boolean {
        val toSurface = engine === classic
        useEngine(if (toSurface) surfacePreview() else classic)
        prefs.edit().putBoolean(SURFACE_KEY, toSurface).apply()
        return toSurface
    }

    /** The crop screen frames the classic player itself; load it there when it isn't the engine. */
    fun enterCrop(index: Int) {
        player.pause()
        if (engine !== classic) classic.load(clips, Timeline.startOf(clips, index.coerceIn(0, clips.lastIndex.coerceAtLeast(0))))
    }

    fun leaveCrop() {
        if (engine !== classic) {
            classic.player.pause()
            classic.clear()
        }
    }

    /** Puts the crop screen's player at the start of clip [index]. */
    fun showClipForCrop(index: Int) {
        if (index in clips.indices) classic.seek(clips, Timeline.startOf(clips, index))
    }

    fun addClips(uris: List<Uri>) {
        viewModelScope.launch {
            adding = true
            val app = getApplication<Application>()
            val added = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    // So a draft can open this video again after a restart.
                    runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    ClipProbe.probe(app, uri, nextId++)
                }
            }
            val at = positionMs
            // The first clips of a draft aren't an undo step: undoing them would leave nothing.
            if (clips.isEmpty()) set(added, at) else edit { set(clips + added, at) }
            if (selected !in clips.indices && clips.isNotEmpty()) selected = clips.lastIndex
            adding = false
        }
    }

    fun clear() {
        engine.clear()
        clips = emptyList()
        texts = emptyList()
        captions = emptyList()
        captionStyle = CaptionStyle()
        captionsSelected = false
        selectedCaption = -1
        captionSheet = CaptionSheet.None
        listenJob?.cancel()
        listening = Listening.Idle
        selected = -1
        selectedText = -1
        editingText = false
        missing = emptySet()
        history.clear()
        canUndo = false
        positionMs = 0
        framesJob?.cancel()
        frames.clear()
    }

    /** Where the player is, on the timeline; and that clip's own volume. */
    private fun readPosition() {
        val (ms, index) = engine.where(clips) ?: return
        positionMs = ms
        playingIndex = index
        clips.getOrNull(index)?.let { engine.followVolume(it) }
    }

    fun togglePlay() {
        endScrub()
        if (player.isPlaying) player.pause() else player.play()
    }

    fun pause() = player.pause()

    fun seekTo(timelineMs: Long) {
        if (clips.isEmpty()) return
        val at = timelineMs.coerceIn(0, totalMs)
        engine.seek(clips, at)
        positionMs = at
    }

    fun select(index: Int) {
        selected = index
        selectedText = -1
        editingText = false
        captionsSelected = false
        selectedCaption = -1
    }

    // ---- text boxes ----

    fun selectText(id: Long) {
        selectedText = id
        selected = -1
        captionsSelected = false
        selectedCaption = -1
    }

    fun clearTextSelection() {
        selectedText = -1
        editingText = false
    }

    fun addText() {
        val id = nextId++
        val before = texts.size
        // Adding and then typing in the sheet is one undo step.
        edit("text-$id") { texts = Texts.add(texts, id, positionMs, totalMs) }
        if (texts.size == before) return
        selectText(id)
        editingText = true
    }

    /** [key] groups changes into one undo step: the sheet's by default, a drag passes its own. */
    fun updateText(id: Long, key: String = "text-$id", change: (TextBox) -> TextBox) {
        edit(key) { texts = Texts.update(texts, id, change) }
    }

    fun trimText(id: Long, startMs: Long, endMs: Long) {
        edit { texts = Texts.trim(texts, id, startMs, endMs, totalMs) }
    }

    fun moveText(id: Long, startMs: Long) {
        edit { texts = Texts.moveTo(texts, id, startMs, totalMs) }
    }

    fun splitText(): Boolean {
        val before = texts.size
        edit { texts = Texts.split(texts, selectedText, positionMs, nextId++) }
        return texts.size != before
    }

    fun copyText() {
        val id = nextId++
        edit { texts = Texts.copy(texts, selectedText, id, totalMs) }
        selectText(id)
    }

    fun deleteText() {
        edit { texts = Texts.remove(texts, selectedText) }
        clearTextSelection()
    }

    /** Empty boxes left behind when the sheet closes are removed. */
    fun closeTextSheet() {
        editingText = false
        texts = texts.filter { it.text.isNotBlank() }
        // A box added and left empty is gone again: so is its undo step.
        history.forgetIfBackTo(state())
        canUndo = history.canUndo
        if (texts.none { it.id == selectedText }) selectedText = -1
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
        edit { clips = clips.mapIndexed { i, c -> if (i == index) c.copy(framing = framing) else c } }
        engine.restyle(clips, positionMs)
    }

    fun setVolume(index: Int, volume: Float, muted: Boolean) {
        if (index !in clips.indices) return
        edit("volume-$index") { clips = clips.mapIndexed { i, c -> if (i == index) c.copy(volume = volume.coerceIn(0f, 2f), muted = muted) else c } }
        engine.restyle(clips, positionMs)
    }

    fun volumeToAll(from: Int) {
        val c = clips.getOrNull(from) ?: return
        edit { clips = clips.map { it.copy(volume = c.volume, muted = c.muted) } }
        engine.restyle(clips, positionMs)
    }

    /**
     * Scrubbing the timeline: pauses and moves the playhead by [deltaMs]. The player runs in
     * its scrubbing mode (made for many quick seeks) until [endScrub].
     */
    @OptIn(UnstableApi::class)
    fun scrubBy(deltaMs: Long) {
        if (!scrubbing) {
            scrubbing = true
            engine.scrubbing(true)
        }
        player.pause()
        seekTo((positionMs + deltaMs).coerceIn(0, totalMs))
    }

    /** The finger left the timeline. */
    @OptIn(UnstableApi::class)
    fun endScrub() {
        if (!scrubbing) return
        scrubbing = false
        engine.scrubbing(false)
    }

    /** One frame back (-1) or forward (+1), at the frame rate of the clip under the playhead. */
    fun stepFrame(direction: Int) {
        val clip = Timeline.locate(clips, positionMs)?.let { clips[it.index] } ?: return
        val frameMs = (1000f / clip.frameRate.coerceAtLeast(1f)).toLong().coerceAtLeast(1)
        player.pause()
        seekTo((positionMs + direction * frameMs).coerceIn(0, totalMs))
    }

    /** Long-press drag on the timeline: clip [from] goes to position [to]. */
    fun moveClip(from: Int, to: Int) {
        if (from !in clips.indices || to !in clips.indices) return
        edit { set(Timeline.move(clips, from, to), positionMs) }
        selected = to
    }

    fun trimSelected(startMs: Long, endMs: Long) {
        val index = selected
        if (index !in clips.indices) return
        edit { set(Timeline.trim(clips, index, startMs, endMs), Timeline.startOf(clips, index)) }
    }

    /** Splits at the playhead. False when it's too close to a cut. */
    fun splitAtPlayhead(): Boolean {
        val at = positionMs
        val before = clips.size
        edit { set(Timeline.split(clips, at, nextId++), at) }
        if (clips.size == before) return false
        selected = Timeline.locate(clips, at)?.index ?: selected
        return true
    }

    fun deleteSelected() {
        val index = selected
        if (index !in clips.indices) return
        edit { set(Timeline.remove(clips, index), Timeline.startOf(clips, index)) }
        selected = index.coerceAtMost(clips.lastIndex)
    }

    private fun set(list: List<Clip>, keepAtMs: Long) {
        clips = list
        texts = Texts.fit(texts, Timeline.totalMs(list))
        captions = Captions.fit(captions, Timeline.totalMs(list))
        if (list.isEmpty()) {
            engine.clear()
            positionMs = 0
            return
        }
        engine.load(list, keepAtMs)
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
        if (missing.isNotEmpty()) {
            export = ExportState.Failed("A clip's video was deleted from the gallery. Delete that clip (the grey one) and export again.")
            return
        }
        exporter.start(clips, texts.filter { it.text.isNotBlank() }, captions.filter { it.words.isNotEmpty() }, captionStyle) {
            export = it
            if (it is ExportState.Done) exported = true
        }
    }

    // ---- drafts ----

    fun refreshDrafts() {
        viewModelScope.launch {
            drafts = withContext(Dispatchers.IO) { DraftStore.list(getApplication()) }
            templates = withContext(Dispatchers.IO) { TemplateStore.list(getApplication()) }
        }
    }

    /** Keeps [d]'s text boxes and caption style (not its clips or caption words) as a template. */
    fun saveTemplate(d: Draft, name: String) {
        viewModelScope.launch {
            val t = Template(UUID.randomUUID().toString(), name.ifBlank { d.name }, System.currentTimeMillis(), d.texts, d.captionStyle)
            withContext(Dispatchers.IO) { TemplateStore.save(getApplication(), t) }
            refreshDrafts()
        }
    }

    fun renameTemplate(t: Template, name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { TemplateStore.save(getApplication(), t.copy(name = name.ifBlank { t.name })) }
            refreshDrafts()
        }
    }

    fun deleteTemplate(t: Template) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { TemplateStore.delete(getApplication(), t.id) }
            refreshDrafts()
        }
    }

    /**
     * A new draft with [t]'s text boxes and caption style, waiting for clips. The boxes are
     * fitted to the video once the clips are in.
     */
    fun newFromTemplate(t: Template) {
        newDraft()
        draftName = t.name + " · " + SimpleDateFormat("d MMM", Locale.getDefault()).format(Date())
        texts = t.texts
        captionStyle = t.captionStyle
        nextId = (t.texts.maxOfOrNull { it.id } ?: 0L) + 1
    }

    /** Starts a fresh draft, named after now. */
    fun newDraft() {
        clear()
        draftId = UUID.randomUUID().toString()
        draftName = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date())
        exported = false
    }

    fun openDraft(d: Draft) {
        clear()
        draftId = d.id
        draftName = d.name
        exported = d.exported
        nextId = (d.clips.map { it.id } + d.texts.map { it.id } + d.captions.map { it.id }).maxOrNull()?.plus(1) ?: 1L
        texts = d.texts
        captions = d.captions
        captionStyle = d.captionStyle
        set(d.clips, 0)
        val app = getApplication<Application>()
        viewModelScope.launch {
            missing = withContext(Dispatchers.IO) {
                d.clips.filter { c ->
                    runCatching { app.contentResolver.openAssetFileDescriptor(Uri.parse(c.uri), "r")?.close() }.isFailure
                }.map { it.id }.toSet()
            }
        }
    }

    fun renameDraft(d: Draft, name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { DraftStore.save(getApplication(), d.copy(name = name.ifBlank { d.name })) }
            if (draftId == d.id) draftName = name.ifBlank { d.name }
            refreshDrafts()
        }
    }

    fun duplicateDraft(d: Draft) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                DraftStore.save(getApplication(), d.copy(id = UUID.randomUUID().toString(), name = d.name + " copy", editedAt = System.currentTimeMillis(), exported = false))
            }
            refreshDrafts()
        }
    }

    fun deleteDraft(d: Draft) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { DraftStore.delete(getApplication(), d.id) }
            if (draftId == d.id) {
                clear()
                draftId = null
            }
            draftThumbs.remove(d.id)
            refreshDrafts()
        }
    }

    /** The first frame of a draft, for its tile on Home. */
    fun loadDraftThumb(d: Draft) {
        if (draftThumbs.containsKey(d.id)) return
        val first = d.clips.firstOrNull() ?: return
        viewModelScope.launch {
            val image = withContext(Dispatchers.IO) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(getApplication(), Uri.parse(first.uri))
                    ClipProbe.frame(r, first.startMs, 480)?.asImageBitmap()
                } catch (e: Exception) {
                    null
                } finally {
                    r.release()
                }
            } ?: return@launch
            draftThumbs[d.id] = image
        }
    }

    /** Leaving the editor: save now rather than in half a second, then refresh Home. */
    fun leave() {
        player.pause()
        viewModelScope.launch {
            saveNow()
            drafts = withContext(Dispatchers.IO) { DraftStore.list(getApplication()) }
        }
    }

    private suspend fun saveNow() {
        val id = draftId ?: return
        if (clips.isEmpty()) return
        val draft = Draft(id, draftName, System.currentTimeMillis(), exported, clips, texts, captions, captionStyle)
        withContext(Dispatchers.IO) { DraftStore.save(getApplication(), draft) }
    }

    fun cancelExport() {
        exporter.cancel()
        export = ExportState.Idle
    }

    fun closeExport() {
        export = ExportState.Idle
    }

    // ---- auto captions ----

    /** The Captions navbar item: make them the first time, select them after that. */
    fun captionsTool() {
        if (captions.isEmpty()) generateCaptions() else selectCaptions()
    }

    fun selectCaptions(lineId: Long = -1) {
        captionsSelected = true
        selectedCaption = lineId
        selected = -1
        selectedText = -1
        editingText = false
    }

    fun clearCaptionSelection() {
        captionsSelected = false
        selectedCaption = -1
        closeCaptionSheet()
    }

    /**
     * Listens to every clip with Moonshine, on the phone, and replaces the captions. Muted
     * clips and clips without sound are skipped. The model is downloaded the first time.
     */
    fun generateCaptions() {
        if (clips.isEmpty() || listenJob?.isActive == true) return
        player.pause()
        val list = clips
        val total = Timeline.totalMs(list)
        listenJob = viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                listening = Listening.Busy("Getting the speech model ready…", null)
                val dir = withContext(Dispatchers.IO) {
                    SpeechEngine.download(app) { step -> listening = Listening.Busy(step, null) }
                }
                listening = Listening.Busy("Listening to your clips…", 0f)
                val transcriber = withContext(Dispatchers.Default) { SpeechEngine.open(dir) }
                val words = ArrayList<Word>()
                try {
                    var offset = 0L
                    for (clip in list) {
                        listening = Listening.Busy("Listening to your clips…", offset.toFloat() / total.coerceAtLeast(1))
                        if (!clip.muted && clip.volume > 0f) {
                            // A clip with no sound track just has no captions.
                            val pcm = withContext(Dispatchers.IO) {
                                runCatching { AudioPcm.speech(app, Uri.parse(clip.uri), clip.startMs, clip.endMs) }.getOrNull()
                            }
                            if (pcm != null && pcm.isNotEmpty()) {
                                val raw = withContext(Dispatchers.Default) { SpeechEngine.words(transcriber, pcm) }
                                words += Captions.place(raw, offset, clip.lengthMs)
                            }
                        }
                        ensureActive()
                        offset += clip.lengthMs
                    }
                } finally {
                    // Not in withContext: on cancel that would be skipped and leak the model.
                    transcriber.close()
                }
                if (words.isEmpty()) {
                    listening = Listening.Failed("No speech heard in these clips.")
                    return@launch
                }
                val firstId = nextId
                edit { captions = Captions.fit(Captions.chunk(words, captionStyle.perLine, firstId), totalMs) }
                nextId = firstId + captions.size + 1
                listening = Listening.Idle
                selectCaptions()
            } catch (e: kotlinx.coroutines.CancellationException) {
                listening = Listening.Idle
                throw e
            } catch (e: Throwable) {
                listening = Listening.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun cancelListening() {
        listenJob?.cancel()
        listening = Listening.Idle
    }

    fun closeListening() {
        listening = Listening.Idle
    }

    fun deleteCaptions() {
        edit { captions = emptyList() }
        clearCaptionSelection()
    }

    fun retypeCaption(id: Long, text: String) {
        edit("retype-$id") { captions = Captions.retype(captions, id, text) }
    }

    /** Splits line [id] before word [at]. False when that's its first or past its last word. */
    fun splitCaption(id: Long, at: Int): Boolean {
        val before = captions.size
        edit { captions = Captions.split(captions, id, at, nextId++) }
        return captions.size != before
    }

    /** Joins line [id] onto the line before; returns that line's id, or [id] when it's first. */
    fun mergeCaptionUp(id: Long): Long {
        val i = captions.indexOfFirst { it.id == id }
        if (i <= 0) return id
        val prev = captions[i - 1].id
        edit { captions = Captions.mergeUp(captions, id) }
        return prev
    }

    fun trimCaption(id: Long, startMs: Long, endMs: Long) {
        edit { captions = Captions.trim(captions, id, startMs, endMs, totalMs) }
    }

    fun changeCaptionStyle(style: CaptionStyle) = edit {
        val old = captionStyle
        captionStyle = style
        if (style.perLine != old.perLine) {
            val firstId = nextId
            captions = Captions.rechunk(captions, style.perLine, firstId)
            nextId = firstId + captions.size + 1
            selectedCaption = -1
        }
    }

    /** Lines emptied while editing are dropped when the sheet closes. */
    fun closeCaptionSheet() {
        captionSheet = CaptionSheet.None
        captions = captions.filter { it.words.isNotEmpty() }
        history.forgetIfBackTo(state())
        canUndo = history.canUndo
        if (captions.isEmpty()) {
            captionsSelected = false
            selectedCaption = -1
        }
    }

    override fun onCleared() {
        choreographer.removeFrameCallback(frameTick)
        exporter.cancel()
        classic.release()
        surface?.release()
    }
}
