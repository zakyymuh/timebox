package dev.zakyymuh.timebox.core.cut

import kotlin.math.max
import kotlin.math.min

/** A word as the speech model gives it: seconds from the start of the clip's sound. */
data class RawWord(val text: String, val start: Float, val end: Float)

/** One spoken word, in ms on the whole timeline. */
data class Word(val text: String, val startMs: Long, val endMs: Long)

/** One caption line: a few words shown together from [startMs] to [endMs]. */
data class Caption(val id: Long, val words: List<Word>, val startMs: Long, val endMs: Long) {
    val text: String get() = words.joinToString(" ") { it.text }
    fun showsAt(ms: Long) = ms in startMs until endMs

    /** Which word is being said at [ms]: the last one that has started, or -1 before the line. */
    fun spokenAt(ms: Long): Int {
        if (ms < startMs) return -1
        return words.indexOfLast { it.startMs <= ms }
    }
}

/** How every caption looks. */
data class CaptionStyle(
    /** A [Fonts] number, the same fonts as text boxes. */
    val font: Int = 0,
    /** A [Fonts.WEIGHTS] index: 0 Regular, 1 Medium, 2 Bold. */
    val weight: Int = 2,
    /** A dark box behind the words instead of a shadow. */
    val box: Boolean = false,
    val color: Long = 0xFFFFFFFF,
    val highlight: Long = 0xFFFDE047,
    val highlightOn: Boolean = true,
    /** 0 top, 1 middle, 2 bottom (the lower third). */
    val position: Int = 2,
    /** Words per line: 0 is 2–3, 1 is 3–5, 2 is 6+. */
    val perLine: Int = 1,
) {
    /** Where the middle of a caption sits, as a fraction of the frame height. */
    val y: Float get() = when (position) { 0 -> 0.2f; 1 -> 0.5f; else -> 0.74f }

    /** Font size as a fraction of the frame height. */
    val size: Float get() = if (font == Fonts.BEBAS || font == Fonts.OSWALD) 0.05f else 0.04f
}

/**
 * The rules for auto captions. Lines are kept in time order and never overlap; every edit
 * returns a new list.
 */
object Captions {
    const val MIN_MS = 300L
    /** A silence this long always starts a new line. */
    const val PAUSE_MS = 700L
    /** A line stays up this long after its last word (unless the next line starts first). */
    const val HOLD_MS = 300L

    private val RANGES = listOf(2..3, 3..5, 6..8)

    /** The model's words for one clip, moved to where that clip sits on the timeline. */
    fun place(raw: List<RawWord>, offsetMs: Long, lengthMs: Long): List<Word> = raw.mapNotNull { r ->
        val text = r.text.trim()
        val start = (r.start * 1000).toLong().coerceIn(0, lengthMs)
        val end = (r.end * 1000).toLong().coerceIn(start, lengthMs)
        if (text.isEmpty() || start >= lengthMs) null else Word(text, offsetMs + start, offsetMs + end)
    }

    /** Groups [words] into lines of [perLine]'s size, breaking at pauses and sentence ends. */
    fun chunk(words: List<Word>, perLine: Int, firstId: Long): List<Caption> {
        val range = RANGES[perLine.coerceIn(0, RANGES.lastIndex)]
        val groups = ArrayList<List<Word>>()
        var line = ArrayList<Word>()
        for (word in words) {
            val prev = line.lastOrNull()
            val breakHere = prev != null && (
                line.size >= range.last ||
                    word.startMs - prev.endMs >= PAUSE_MS ||
                    prev.text.last() in ".?!" && line.size >= 2 ||
                    prev.text.last() in ",;:" && line.size >= range.first
                )
            if (breakHere) {
                groups += line
                line = ArrayList()
            }
            line += word
        }
        if (line.isNotEmpty()) groups += line
        return groups.mapIndexed { i, g ->
            val next = groups.getOrNull(i + 1)?.first()?.startMs ?: Long.MAX_VALUE
            Caption(firstId + i, g, g.first().startMs, min(g.last().endMs + HOLD_MS, next))
        }
    }

    /** The same words in lines of a new size; edits to the words are kept, line trims aren't. */
    fun rechunk(captions: List<Caption>, perLine: Int, firstId: Long): List<Caption> =
        chunk(captions.flatMap { it.words }, perLine, firstId)

    /** Line [id] now says [text]; its time is shared evenly between the new words. */
    fun retype(captions: List<Caption>, id: Long, text: String): List<Caption> = captions.map { c ->
        if (c.id != id) return@map c
        val parts = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val each = if (parts.isEmpty()) 0 else (c.endMs - c.startMs) / parts.size
        c.copy(words = parts.mapIndexed { i, p ->
            Word(p, c.startMs + i * each, if (i == parts.lastIndex) c.endMs else c.startMs + (i + 1) * each)
        })
    }

    /** Line [id] becomes two, the second starting at word [at]. */
    fun split(captions: List<Caption>, id: Long, at: Int, newId: Long): List<Caption> {
        val c = captions.firstOrNull { it.id == id } ?: return captions
        if (at <= 0 || at >= c.words.size) return captions
        val cut = c.words[at].startMs.coerceIn(c.startMs, c.endMs)
        return captions.flatMap {
            if (it.id != id) listOf(it)
            else listOf(
                c.copy(words = c.words.take(at), endMs = cut),
                Caption(newId, c.words.drop(at), cut, c.endMs),
            )
        }
    }

    /** Line [id] joins the line before it. */
    fun mergeUp(captions: List<Caption>, id: Long): List<Caption> {
        val i = captions.indexOfFirst { it.id == id }
        if (i <= 0) return captions
        val prev = captions[i - 1]
        val c = captions[i]
        val merged = prev.copy(words = prev.words + c.words, endMs = c.endMs)
        return captions.take(i - 1) + merged + captions.drop(i + 1)
    }

    /** New start and end for line [id], kept between its neighbours and at least [MIN_MS] long. */
    fun trim(captions: List<Caption>, id: Long, startMs: Long, endMs: Long, totalMs: Long): List<Caption> {
        val i = captions.indexOfFirst { it.id == id }
        if (i < 0) return captions
        val lo = captions.getOrNull(i - 1)?.endMs ?: 0L
        val hi = captions.getOrNull(i + 1)?.startMs ?: totalMs
        val end = endMs.coerceIn(min(lo + MIN_MS, hi), hi)
        val start = startMs.coerceIn(lo, max(lo, end - MIN_MS))
        return captions.mapIndexed { k, c -> if (k == i) c.copy(startMs = start, endMs = end) else c }
    }

    fun remove(captions: List<Caption>, id: Long): List<Caption> = captions.filter { it.id != id }

    /** The line showing at [ms], if any. */
    fun at(captions: List<Caption>, ms: Long): Caption? = captions.firstOrNull { it.showsAt(ms) }

    /** After the video got shorter: lines past the end go, a line over the end is cut. */
    fun fit(captions: List<Caption>, totalMs: Long): List<Caption> =
        captions.filter { it.startMs <= totalMs - MIN_MS }.map { if (it.endMs > totalMs) it.copy(endMs = totalMs) else it }
}
