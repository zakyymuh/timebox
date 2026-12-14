package dev.zakyymuh.timebox.core.cut

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class FrameTest {
    @Test fun `portrait source fills 9 by 16 exactly`() {
        val win = Frame.window(1080, 1920, Framing())
        assertEquals(1920.0, win.boxH, 1e-6)
        assertArrayEquals(floatArrayOf(-1f, 1f, -1f, 1f), Frame.cropNdc(win), 1e-5f)
    }

    @Test fun `landscape source takes a centred full-height slice`() {
        val win = Frame.window(1920, 1080, Framing())
        assertEquals(1080.0, win.boxH, 1e-6)
        assertEquals(607.5, win.boxW, 1e-6)
        val ndc = Frame.cropNdc(win)
        assertEquals(-607.5 / 2 / 960, ndc[0].toDouble(), 1e-5)
        assertEquals(1.0, ndc[3].toDouble(), 1e-5)
    }

    @Test fun `pan all the way right touches the right edge`() {
        val ndc = Frame.cropNdc(Frame.window(1920, 1080, Framing(panX = 1f)))
        assertEquals(1f, ndc[1], 1e-5f)
    }

    @Test fun `a quarter turn swaps the sides`() {
        // 1920x1080 turned 90° is 1080 wide and 1920 tall: fills exactly.
        val win = Frame.window(1920, 1080, Framing(quarterTurns = 1))
        assertEquals(1920.0, win.boxH, 1e-3)
        assertEquals(1080.0, win.boundW, 1e-3)
    }

    @Test fun `zoom shrinks the window`() {
        assertEquals(960.0, Frame.window(1080, 1920, Framing(zoom = 2f)).boxH, 1e-6)
    }

    @Test fun `the window never leaves the video, whatever the framing`() {
        val rnd = Random(7)
        repeat(500) {
            val w = rnd.nextInt(200, 4000)
            val h = rnd.nextInt(200, 4000)
            val f = Framing(
                quarterTurns = rnd.nextInt(4),
                angle = rnd.nextFloat() * 90f - 45f,
                zoom = 1f + rnd.nextFloat() * 4f,
                panX = rnd.nextFloat() * 2f - 1f,
                panY = rnd.nextFloat() * 2f - 1f,
            )
            val win = Frame.window(w, h, f)
            val r = Math.toRadians(win.degrees.toDouble())
            for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) {
                // Corner in output axes, then into the video's own axes.
                val ox = win.centerX + sx * win.boxW / 2
                val oy = win.centerY + sy * win.boxH / 2
                val vx = ox * cos(r) + oy * sin(r)
                val vy = -ox * sin(r) + oy * cos(r)
                assertTrue("corner outside: $w x $h $f", abs(vx) <= w / 2.0 + 1e-6 && abs(vy) <= h / 2.0 + 1e-6)
            }
        }
    }

    @Test fun `panning is clamped and reversible`() {
        val f = Frame.panBy(1920, 1080, Framing(), 100.0, 0.0)
        assertTrue(f.panX > 0f)
        val back = Frame.panBy(1920, 1080, f, -100.0, 0.0)
        assertEquals(0f, back.panX, 1e-4f)
        assertEquals(1f, Frame.panBy(1920, 1080, Framing(), 99_999.0, 0.0).panX, 0f)
        // No room up or down on a landscape clip at fill.
        assertEquals(0f, Frame.panBy(1920, 1080, Framing(), 0.0, 500.0).panY, 0f)
    }

    @Test fun `angle snaps to zero and steps by half degrees`() {
        assertEquals(0f, Frame.angle(0.7f), 0f)
        assertEquals(3.5f, Frame.angle(3.4f), 0f)
        assertEquals(-45f, Frame.angle(-60f), 0f)
    }
}
