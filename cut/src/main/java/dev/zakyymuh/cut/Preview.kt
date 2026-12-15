package dev.zakyymuh.cut

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import dev.zakyymuh.timebox.core.cut.Clip
import dev.zakyymuh.timebox.core.cut.Timeline

/**
 * What plays the preview. Two engines, switchable to compare on the phone:
 * - [ClassicPreview]: ExoPlayer plays the clips as they are; the UI turns and crops the picture
 *   on a TextureView, and sets each clip's volume (up to 100%).
 * - [SurfacePreview]: Media3's CompositionPlayer plays the same recipe as the export (each
 *   clip turned, cropped and at its own volume), already 9:16, on a plain SurfaceView.
 */
interface PreviewEngine {
    val player: Player

    /** True when the picture comes out already framed 9:16, so the view shows it as it is. */
    val framesVideo: Boolean

    /** Plays [clips] from [atMs] on the timeline. */
    fun load(clips: List<Clip>, atMs: Long)

    /** Only the clips' framing or volume changed. */
    fun restyle(clips: List<Clip>, atMs: Long)

    fun seek(clips: List<Clip>, atMs: Long)

    /** Where the player is on the timeline, and the clip there; null when nothing is loaded. */
    fun where(clips: List<Clip>): Pair<Long, Int>?

    /** Applies the volume of the clip playing, when the engine can't do it itself. */
    fun followVolume(clip: Clip)

    fun scrubbing(on: Boolean)

    fun clear()

    fun release()
}

/** Start playing after half a second of buffer instead of 2.5 s: play after a seek starts sooner. */
private fun quickStart() = DefaultLoadControl.Builder()
    .setBufferDurationsMs(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS, 500, 1_000)
    .build()

@OptIn(UnstableApi::class)
class ClassicPreview(context: Context) : PreviewEngine {
    private val exo: ExoPlayer = ExoPlayer.Builder(context).setLoadControl(quickStart()).build()
    override val player: Player get() = exo
    override val framesVideo = false

    override fun load(clips: List<Clip>, atMs: Long) {
        val spot = Timeline.locate(clips, atMs) ?: return clear()
        exo.setMediaItems(clips.map { it.mediaItem() }, spot.index, spot.sourceMs - clips[spot.index].startMs)
        exo.prepare()
    }

    override fun restyle(clips: List<Clip>, atMs: Long) = Unit

    override fun seek(clips: List<Clip>, atMs: Long) {
        val spot = Timeline.locate(clips, atMs) ?: return
        exo.seekTo(spot.index, spot.sourceMs - clips[spot.index].startMs)
    }

    override fun where(clips: List<Clip>): Pair<Long, Int>? {
        val index = exo.currentMediaItemIndex
        if (index !in clips.indices) return null
        return Timeline.startOf(clips, index) + exo.currentPosition to index
    }

    override fun followVolume(clip: Clip) {
        // ExoPlayer stops at 100%; the export goes to 200%.
        val volume = if (clip.muted) 0f else clip.volume.coerceAtMost(1f)
        if (exo.volume != volume) exo.volume = volume
    }

    override fun scrubbing(on: Boolean) = exo.setScrubbingModeEnabled(on)

    override fun clear() {
        exo.stop()
        exo.clearMediaItems()
    }

    override fun release() = exo.release()
}

@OptIn(UnstableApi::class)
class SurfacePreview(context: Context) : PreviewEngine {
    private val composition: CompositionPlayer = CompositionPlayer.Builder(context).setLoadControl(quickStart()).build()
    override val player: Player get() = composition
    override val framesVideo = true

    override fun load(clips: List<Clip>, atMs: Long) {
        if (clips.isEmpty()) return clear()
        val items = clips.map { clip ->
            EditedMediaItem.Builder(clip.mediaItem())
                // CompositionPlayer needs each source's full length up front.
                .setDurationUs(clip.sourceMs * 1000)
                .setEffects(clipEffects(clip, fps = null, width = PREVIEW_W, height = PREVIEW_H))
                .build()
        }
        val sequence = EditedMediaItemSequence.Builder(items).experimentalSetForceAudioTrack(true).build()
        val recipe = Composition.Builder(sequence)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
        composition.setComposition(recipe, atMs.coerceIn(0, Timeline.totalMs(clips)))
        composition.prepare()
    }

    override fun restyle(clips: List<Clip>, atMs: Long) = load(clips, atMs)

    override fun seek(clips: List<Clip>, atMs: Long) = composition.seekTo(atMs)

    override fun where(clips: List<Clip>): Pair<Long, Int>? {
        if (clips.isEmpty()) return null
        val ms = composition.currentPosition
        return ms to (Timeline.locate(clips, ms)?.index ?: 0)
    }

    // Each clip's gain is in the recipe, up to 200%.
    override fun followVolume(clip: Clip) = Unit

    override fun scrubbing(on: Boolean) = composition.setScrubbingModeEnabled(on)

    override fun clear() = composition.stop()

    override fun release() = composition.release()

    private companion object {
        // Smaller than the export: the preview box is never 1080 px wide, and it's less GPU work.
        const val PREVIEW_W = 720
        const val PREVIEW_H = 1280
    }
}
