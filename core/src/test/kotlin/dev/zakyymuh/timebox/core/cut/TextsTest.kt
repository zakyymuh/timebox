package dev.zakyymuh.timebox.core.cut

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TextsTest {
    private val one = listOf(TextBox(id = 1, text = "hi", startMs = 1_000, endMs = 4_000))

    @Test fun `add puts a 3 s box at the playhead, shorter near the end`() {
        assertEquals(2_000L to 5_000L, Texts.add(emptyList(), 1, 2_000, 10_000).single().let { it.startMs to it.endMs })
        assertEquals(9_000L to 10_000L, Texts.add(emptyList(), 1, 9_000, 10_000).single().let { it.startMs to it.endMs })
        assertEquals(9_700L, Texts.add(emptyList(), 1, 10_000, 10_000).single().startMs)
    }

    @Test fun `trim keeps it inside the video and long enough`() {
        val t = Texts.trim(one, 1, -50, 99_000, 8_000).single()
        assertEquals(0L to 8_000L, t.startMs to t.endMs)
        val short = Texts.trim(one, 1, 3_950, 4_000, 8_000).single()
        assertEquals(Texts.MIN_MS, short.lengthMs)
    }

    @Test fun `move keeps the length and stays inside`() {
        val t = Texts.moveTo(one, 1, 7_000, 8_000).single()
        assertEquals(5_000L to 8_000L, t.startMs to t.endMs)
    }

    @Test fun `split and copy`() {
        val s = Texts.split(one, 1, 2_500, 2)
        assertEquals(listOf(1_000L to 2_500L, 2_500L to 4_000L), s.map { it.startMs to it.endMs })
        assertSame(one, Texts.split(one, 1, 1_100, 2))
        assertEquals(4_000L, Texts.copy(one, 1, 2, 10_000).last().startMs)
        assertEquals(1_000L, Texts.copy(one, 1, 2, 5_000).last().startMs)
    }

    @Test fun `update clamps position and size`() {
        val t = Texts.update(one, 1) { it.copy(x = 2f, y = -1f, size = 9f) }.single()
        assertEquals(1f, t.x, 0f)
        assertEquals(0f, t.y, 0f)
        assertEquals(Texts.MAX_SIZE, t.size, 0f)
    }

    @Test fun `visible and fit`() {
        assertEquals(1, Texts.visible(one, 1_000).size)
        assertEquals(0, Texts.visible(one, 4_000).size)
        assertEquals(3_000L, Texts.fit(one, 3_000).single().endMs)
        assertEquals(0, Texts.fit(one, 1_200).size)
    }
}
