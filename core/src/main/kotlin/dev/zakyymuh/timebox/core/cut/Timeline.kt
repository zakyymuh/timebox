package dev.zakyymuh.timebox.core.cut

/**
 * One clip on CUT's timeline: a piece of a source video, from [startMs] to [endMs] of that
 * source. Several clips can come from the same source (that is what split makes).
 */
data class Clip(
    val id: Long,
    val uri: String,
    val sourceMs: Long,
    val startMs: Long = 0,
    val endMs: Long = sourceMs,
    val frameRate: Float = 30f,
    /** Display size of the source (after its rotation metadata). */
    val width: Int = 1080,
    val height: Int = 1920,
    val framing: Framing = Framing(),
    /** 0..2, 1 = as filmed. */
    val volume: Float = 1f,
    val muted: Boolean = false,
) {
    val lengthMs: Long get() = endMs - startMs
}

/** Where a timeline time falls: which clip, and how far into its source. */
data class Spot(val index: Int, val sourceMs: Long)

/**
 * The rules for CUT's clip list. Every edit returns a new list and never breaks these:
 * each clip is at least [MIN_CLIP_MS] long and stays inside its source.
 */
object Timeline {
    /** Shorter than this and a clip can't be seen or grabbed on the timeline. */
    const val MIN_CLIP_MS = 300L

    fun totalMs(clips: List<Clip>): Long = clips.sumOf { it.lengthMs }

    /** Where clip [index] begins on the joined video. */
    fun startOf(clips: List<Clip>, index: Int): Long = clips.take(index).sumOf { it.lengthMs }

    /** Moves clip [from] to position [to]. Out-of-range positions change nothing. */
    fun move(clips: List<Clip>, from: Int, to: Int): List<Clip> {
        if (from !in clips.indices || to !in clips.indices || from == to) return clips
        val list = clips.toMutableList()
        list.add(to, list.removeAt(from))
        return list
    }

    fun remove(clips: List<Clip>, index: Int): List<Clip> =
        if (index in clips.indices) clips.filterIndexed { i, _ -> i != index } else clips

    /**
     * Sets clip [index] to play [startMs]..[endMs] of its source, clamped to the source and
     * kept at least [MIN_CLIP_MS] long. When the two would cross, the start gives way.
     */
    fun trim(clips: List<Clip>, index: Int, startMs: Long, endMs: Long): List<Clip> {
        val clip = clips.getOrNull(index) ?: return clips
        val min = minOf(MIN_CLIP_MS, clip.sourceMs)
        val end = endMs.coerceIn(min, clip.sourceMs)
        val start = startMs.coerceIn(0, end - min)
        return clips.mapIndexed { i, c -> if (i == index) c.copy(startMs = start, endMs = end) else c }
    }

    /**
     * Splits the clip under [atMs] (a time on the joined video) into two, the second getting
     * [newId]. Nothing happens when either half would be shorter than [MIN_CLIP_MS].
     */
    fun split(clips: List<Clip>, atMs: Long, newId: Long): List<Clip> {
        val spot = locate(clips, atMs) ?: return clips
        val clip = clips[spot.index]
        val cut = spot.sourceMs
        if (cut - clip.startMs < MIN_CLIP_MS || clip.endMs - cut < MIN_CLIP_MS) return clips
        val list = clips.toMutableList()
        list[spot.index] = clip.copy(endMs = cut)
        list.add(spot.index + 1, clip.copy(id = newId, startMs = cut))
        return list
    }

    /**
     * Which clip plays at [atMs] on the joined video, and where in its source. A time exactly
     * on a cut belongs to the clip that starts there. Null when there are no clips; times past
     * the end land on the last frame of the last clip.
     */
    fun locate(clips: List<Clip>, atMs: Long): Spot? {
        if (clips.isEmpty()) return null
        var left = atMs.coerceAtLeast(0)
        clips.forEachIndexed { i, c ->
            if (left < c.lengthMs) return Spot(i, c.startMs + left)
            left -= c.lengthMs
        }
        val last = clips.last()
        return Spot(clips.lastIndex, last.endMs)
    }
}
