package dev.zakyymuh.timebox.core.cut

import kotlin.math.max
import kotlin.math.min

/**
 * A text box on the video. [x]/[y] are where its centre sits, as fractions of the 9:16 frame
 * (0..1, y down), and [size] is its font size as a fraction of the frame height, so the
 * preview and the 1080×1920 export agree whatever their pixel size.
 */
data class TextBox(
    val id: Long,
    val text: String = "",
    val startMs: Long = 0,
    val endMs: Long = Texts.DEFAULT_MS,
    val x: Float = 0.5f,
    val y: Float = 0.4f,
    val size: Float = 0.045f,
    /** A [Fonts] number. */
    val font: Int = 0,
    /** A [Fonts.WEIGHTS] index: 0 Regular, 1 Medium, 2 Bold. */
    val weight: Int = 1,
    val color: Long = 0xFFFFFFFF,
    /** 0 none, 1 solid dark box, 2 highlight box in the text colour. */
    val background: Int = 0,
) {
    val lengthMs: Long get() = endMs - startMs
    fun showsAt(ms: Long) = ms in startMs until endMs
}

/**
 * The bundled fonts, by number. The numbers are stored in drafts, so they never change;
 * [ORDER] is how they're shown.
 */
object Fonts {
    const val INTER = 0
    const val BEBAS = 1
    const val PLAYFAIR = 2
    const val CAVEAT = 3
    const val MONTSERRAT = 4
    const val POPPINS = 5
    const val OSWALD = 6
    const val COUNT = 7

    val ORDER = listOf(INTER, MONTSERRAT, POPPINS, OSWALD, BEBAS, PLAYFAIR, CAVEAT)

    /** Regular, Medium, Bold. */
    val WEIGHTS = listOf(400, 500, 700)

    /** Bebas Neue comes in one weight only. */
    fun hasWeights(font: Int) = font != BEBAS
}

/** The rules for the text track. Every edit returns a new list; boxes stay inside the video. */
object Texts {
    const val DEFAULT_MS = 3_000L
    const val MIN_MS = 300L
    const val MIN_SIZE = 0.015f
    const val MAX_SIZE = 0.25f

    /** A new box at [atMs], 3 s long (less near the end), in the middle of the frame. */
    fun add(texts: List<TextBox>, id: Long, atMs: Long, totalMs: Long): List<TextBox> {
        if (totalMs < MIN_MS) return texts
        val start = atMs.coerceIn(0, totalMs - MIN_MS)
        return texts + TextBox(id = id, startMs = start, endMs = min(start + DEFAULT_MS, totalMs))
    }

    fun update(texts: List<TextBox>, id: Long, change: (TextBox) -> TextBox): List<TextBox> =
        texts.map { if (it.id == id) clampBox(change(it)) else it }

    fun remove(texts: List<TextBox>, id: Long): List<TextBox> = texts.filter { it.id != id }

    /** New start and end for box [id], kept inside the video and at least [MIN_MS] long. */
    fun trim(texts: List<TextBox>, id: Long, startMs: Long, endMs: Long, totalMs: Long): List<TextBox> =
        texts.map { t ->
            if (t.id != id) return@map t
            val end = endMs.coerceIn(min(MIN_MS, totalMs), totalMs)
            val start = startMs.coerceIn(0, max(0, end - MIN_MS))
            t.copy(startMs = start, endMs = end)
        }

    /** Moves box [id] to start at [startMs], keeping its length. */
    fun moveTo(texts: List<TextBox>, id: Long, startMs: Long, totalMs: Long): List<TextBox> =
        texts.map { t ->
            if (t.id != id) return@map t
            val len = min(t.lengthMs, totalMs)
            val start = startMs.coerceIn(0, max(0, totalMs - len))
            t.copy(startMs = start, endMs = start + len)
        }

    /** Splits box [id] at [atMs] into two; nothing when a half would be under [MIN_MS]. */
    fun split(texts: List<TextBox>, id: Long, atMs: Long, newId: Long): List<TextBox> {
        val t = texts.firstOrNull { it.id == id } ?: return texts
        if (atMs - t.startMs < MIN_MS || t.endMs - atMs < MIN_MS) return texts
        return texts.flatMap { if (it.id == id) listOf(it.copy(endMs = atMs), it.copy(id = newId, startMs = atMs)) else listOf(it) }
    }

    /** A copy of box [id] right after it (or at the same time when there's no room). */
    fun copy(texts: List<TextBox>, id: Long, newId: Long, totalMs: Long): List<TextBox> {
        val t = texts.firstOrNull { it.id == id } ?: return texts
        val start = if (t.endMs + t.lengthMs <= totalMs) t.endMs else t.startMs
        return texts + t.copy(id = newId, startMs = start, endMs = start + t.lengthMs)
    }

    fun visible(texts: List<TextBox>, atMs: Long): List<TextBox> = texts.filter { it.showsAt(atMs) }

    /** After the video got shorter: boxes past the end go, boxes over the end are cut. */
    fun fit(texts: List<TextBox>, totalMs: Long): List<TextBox> =
        texts.filter { it.startMs <= totalMs - MIN_MS }.map { if (it.endMs > totalMs) it.copy(endMs = totalMs) else it }

    private fun clampBox(t: TextBox) = t.copy(
        x = t.x.coerceIn(0f, 1f),
        y = t.y.coerceIn(0f, 1f),
        size = t.size.coerceIn(MIN_SIZE, MAX_SIZE),
        font = t.font.coerceIn(0, Fonts.COUNT - 1),
        weight = t.weight.coerceIn(0, Fonts.WEIGHTS.lastIndex),
        background = t.background.coerceIn(0, 2),
    )
}
