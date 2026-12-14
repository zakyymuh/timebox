package dev.zakyymuh.timebox.core.cut

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * How one clip sits in the 9:16 frame: quarter turns plus a free angle, a zoom on top of
 * "fill", and where the 9:16 window sits inside the video ([panX], [panY] in -1..1 of the
 * room there is to move).
 */
data class Framing(
    val quarterTurns: Int = 0,
    val angle: Float = 0f,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
) {
    /** Counterclockwise, as Media3 rotates. */
    val totalDegrees: Float get() = quarterTurns.mod(4) * 90f + angle
}

/**
 * The 9:16 window on a rotated source, in source pixels with y pointing up.
 * [centerX]/[centerY] are measured from the middle of the rotated video's bounding box,
 * which is also the middle of the video itself.
 */
data class Window(
    val degrees: Float,
    val boxW: Double,
    val boxH: Double,
    val centerX: Double,
    val centerY: Double,
    val boundW: Double,
    val boundH: Double,
)

/** The crop/rotate rules. The window always lies fully inside the video: no empty corners. */
object Frame {
    const val ASPECT = 9.0 / 16.0
    const val MAX_ZOOM = 5f
    const val MAX_ANGLE = 45f

    fun window(w: Int, h: Int, f: Framing): Window {
        val r = Math.toRadians(f.totalDegrees.toDouble())
        val c = abs(cos(r))
        val s = abs(sin(r))
        // The biggest 9:16 box that fits inside the rotated w×h, then zoomed in.
        val fitH = min(w / (ASPECT * c + s), h / (ASPECT * s + c))
        val boxH = fitH / f.zoom.coerceIn(1f, MAX_ZOOM)
        val boxW = boxH * ASPECT
        val (dx, dy) = offset(w, h, boxW, boxH, c, s, f.panX, f.panY)
        // The offset is along the video's own axes; turn it into the output's.
        val cr = cos(r)
        val sr = sin(r)
        return Window(
            degrees = f.totalDegrees,
            boxW = boxW,
            boxH = boxH,
            centerX = dx * cr - dy * sr,
            centerY = dx * sr + dy * cr,
            boundW = w * c + h * s,
            boundH = w * s + h * c,
        )
    }

    /** Media3 `Crop` arguments (left, right, bottom, top) in the rotated frame's NDC. */
    fun cropNdc(win: Window): FloatArray = floatArrayOf(
        ((win.centerX - win.boxW / 2) / (win.boundW / 2)).toFloat(),
        ((win.centerX + win.boxW / 2) / (win.boundW / 2)).toFloat(),
        ((win.centerY - win.boxH / 2) / (win.boundH / 2)).toFloat(),
        ((win.centerY + win.boxH / 2) / (win.boundH / 2)).toFloat(),
    ).map { it.coerceIn(-1f, 1f) }.toFloatArray()

    /**
     * Moves the window by ([outX], [outY]) source pixels along the output's axes (y up),
     * clamped so it stays inside the video.
     */
    fun panBy(w: Int, h: Int, f: Framing, outX: Double, outY: Double): Framing {
        val r = Math.toRadians(f.totalDegrees.toDouble())
        val cr = cos(r)
        val sr = sin(r)
        // Output axes back to the video's own axes.
        val mx = outX * cr + outY * sr
        val my = -outX * sr + outY * cr
        val win = window(w, h, f)
        val c = abs(cr)
        val s = abs(sr)
        val (roomX, roomY) = room(w, h, win.boxW, win.boxH, c, s)
        val (dx, dy) = offset(w, h, win.boxW, win.boxH, c, s, f.panX, f.panY)
        return f.copy(
            panX = if (roomX > 0) ((dx + mx) / roomX).toFloat().coerceIn(-1f, 1f) else 0f,
            panY = if (roomY > 0) ((dy + my) / roomY).toFloat().coerceIn(-1f, 1f) else 0f,
        )
    }

    /** The free angle after a drag, in 0.5° steps, snapping to 0 near the middle. */
    fun angle(raw: Float): Float {
        val a = raw.coerceIn(-MAX_ANGLE, MAX_ANGLE)
        return if (abs(a) < 1f) 0f else Math.round(a * 2) / 2f
    }

    private fun room(w: Int, h: Int, boxW: Double, boxH: Double, c: Double, s: Double): Pair<Double, Double> =
        max(0.0, w / 2.0 - (boxW * c + boxH * s) / 2) to max(0.0, h / 2.0 - (boxW * s + boxH * c) / 2)

    private fun offset(
        w: Int, h: Int, boxW: Double, boxH: Double, c: Double, s: Double, panX: Float, panY: Float,
    ): Pair<Double, Double> {
        val (roomX, roomY) = room(w, h, boxW, boxH, c, s)
        return panX.coerceIn(-1f, 1f) * roomX to panY.coerceIn(-1f, 1f) * roomY
    }
}
