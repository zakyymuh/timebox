package dev.zakyymuh.timebox.core.cut

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TimelineTest {
    private fun clip(id: Long, sourceMs: Long, start: Long = 0, end: Long = sourceMs) =
        Clip(id = id, uri = "u$id", sourceMs = sourceMs, startMs = start, endMs = end)

    private val three = listOf(clip(1, 5_000), clip(2, 3_000, 1_000, 3_000), clip(3, 4_000))

    @Test fun `total and starts add up trimmed lengths`() {
        assertEquals(11_000, Timeline.totalMs(three))
        assertEquals(0, Timeline.startOf(three, 0))
        assertEquals(5_000, Timeline.startOf(three, 1))
        assertEquals(7_000, Timeline.startOf(three, 2))
    }

    @Test fun `move reorders and ignores bad positions`() {
        assertEquals(listOf(3L, 1L, 2L), Timeline.move(three, 2, 0).map { it.id })
        assertEquals(listOf(2L, 1L, 3L), Timeline.move(three, 0, 1).map { it.id })
        assertSame(three, Timeline.move(three, 0, 5))
    }

    @Test fun `remove drops one clip`() {
        assertEquals(listOf(1L, 3L), Timeline.remove(three, 1).map { it.id })
        assertSame(three, Timeline.remove(three, -1))
    }

    @Test fun `trim clamps to the source`() {
        val c = Timeline.trim(three, 0, -500, 9_000)[0]
        assertEquals(0, c.startMs)
        assertEquals(5_000, c.endMs)
    }

    @Test fun `trim keeps a minimum length, start gives way`() {
        val c = Timeline.trim(three, 0, 4_900, 5_000)[0]
        assertEquals(5_000 - Timeline.MIN_CLIP_MS, c.startMs)
        assertEquals(5_000, c.endMs)
    }

    @Test fun `trim on a source shorter than the minimum keeps the whole source`() {
        val c = Timeline.trim(listOf(clip(1, 200)), 0, 50, 100)[0]
        assertEquals(0, c.startMs)
        assertEquals(200, c.endMs)
    }

    @Test fun `locate maps timeline time into the right source`() {
        assertEquals(Spot(0, 0), Timeline.locate(three, 0))
        assertEquals(Spot(0, 4_999), Timeline.locate(three, 4_999))
        // exactly on a cut belongs to the next clip, which starts 1s into its source
        assertEquals(Spot(1, 1_000), Timeline.locate(three, 5_000))
        assertEquals(Spot(2, 500), Timeline.locate(three, 7_500))
        assertEquals(Spot(2, 4_000), Timeline.locate(three, 99_000))
        assertNull(Timeline.locate(emptyList(), 0))
    }

    @Test fun `split makes two clips that play the same footage`() {
        val out = Timeline.split(three, 6_000, newId = 9)
        assertEquals(listOf(1L, 2L, 9L, 3L), out.map { it.id })
        assertEquals(1_000L to 2_000L, out[1].startMs to out[1].endMs)
        assertEquals(2_000L to 3_000L, out[2].startMs to out[2].endMs)
        assertEquals(Timeline.totalMs(three), Timeline.totalMs(out))
    }

    @Test fun `split too close to an edge does nothing`() {
        assertSame(three, Timeline.split(three, 5_100, newId = 9))
        assertSame(three, Timeline.split(three, 6_900, newId = 9))
    }

    @Test fun `export is 60 fps only when every clip is`() {
        val sixty = clip(1, 1_000).copy(frameRate = 59.94f)
        val thirty = clip(2, 1_000).copy(frameRate = 30f)
        assertEquals(60, ExportSpec.frameRate(listOf(sixty, sixty)))
        assertEquals(30, ExportSpec.frameRate(listOf(sixty, thirty)))
        assertEquals(30, ExportSpec.frameRate(emptyList()))
    }
}
