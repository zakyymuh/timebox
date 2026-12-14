package dev.zakyymuh.timebox.core.cut

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionsTest {
    private fun w(text: String, s: Long, e: Long) = Word(text, s, e)

    /** "a b c d e f g", one word every 300 ms, no pauses. */
    private val steady = "a b c d e f g".split(' ').mapIndexed { i, t -> w(t, i * 300L, i * 300L + 250) }

    @Test fun `place turns clip seconds into timeline ms and drops empty words`() {
        val placed = Captions.place(listOf(RawWord(" Hi", 0.5f, 0.9f), RawWord(" ", 1f, 1.1f), RawWord("there.", 1.2f, 9f)), offsetMs = 10_000, lengthMs = 2_000)
        assertEquals(listOf(w("Hi", 10_500, 10_900), w("there.", 11_200, 12_000)), placed)
    }

    @Test fun `chunk keeps lines within the words-per-line range`() {
        val lines = Captions.chunk(steady, perLine = 1, firstId = 1)
        assertEquals(listOf("a b c d e", "f g"), lines.map { it.text })
        assertEquals(listOf(1L, 2L), lines.map { it.id })
        assertEquals(listOf("a b c", "d e f", "g"), Captions.chunk(steady, 0, 1).map { it.text })
    }

    @Test fun `chunk breaks at a pause and after a sentence once the line is long enough`() {
        val words = listOf(w("Hi", 0, 300), w("everyone.", 300, 800), w("Today", 900, 1_100), w("I", 1_100, 1_200), w("show", 2_500, 2_800))
        assertEquals(listOf("Hi everyone.", "Today I", "show"), Captions.chunk(words, 1, 1).map { it.text })
    }

    @Test fun `a line stays up until the next one, but not across a long pause`() {
        val words = listOf(w("one", 0, 400), w("two", 400, 800), w("three", 900, 1_200), w("four", 5_000, 5_400))
        val lines = Captions.chunk(words, 0, 1)
        assertEquals(listOf(0L to 1_500L, 5_000L to 5_700L), lines.map { it.startMs to it.endMs })
        val joined = Captions.chunk(steady, 0, 1)
        assertEquals(joined[1].startMs, joined[0].endMs)
    }

    @Test fun `the spoken word is the last one that started`() {
        val c = Captions.chunk(steady, 1, 1).first()
        assertEquals(-1, Caption(1, steady, 100, 2_000).spokenAt(50))
        assertEquals(0, c.spokenAt(0))
        assertEquals(2, c.spokenAt(700))
        assertEquals(4, c.spokenAt(1_400))
    }

    @Test fun `retype spreads the new words evenly over the line`() {
        val c = listOf(Caption(1, listOf(w("this", 1_000, 1_400), w("gimmo", 1_400, 2_000)), 1_000, 2_200))
        val fixed = Captions.retype(c, 1, " This  Gymno is ").single()
        assertEquals(listOf(w("This", 1_000, 1_400), w("Gymno", 1_400, 1_800), w("is", 1_800, 2_200)), fixed.words)
        assertEquals(1_000L to 2_200L, fixed.startMs to fixed.endMs)
        assertTrue(Captions.retype(c, 1, "  ").single().words.isEmpty())
    }

    @Test fun `split and merge`() {
        val c = listOf(Caption(1, steady.take(4), 0, 1_200), Caption(2, steady.drop(4), 1_200, 2_100))
        val split = Captions.split(c, 1, 2, 3)
        assertEquals(listOf("a b", "c d", "e f g"), split.map { it.text })
        assertEquals(listOf(0L to 600L, 600L to 1_200L), split.take(2).map { it.startMs to it.endMs })
        assertSame(c, Captions.split(c, 1, 0, 3))
        assertSame(c, Captions.split(c, 1, 4, 3))
        val merged = Captions.mergeUp(c, 2)
        assertEquals("a b c d e f g", merged.single().text)
        assertEquals(0L to 2_100L, merged.single().let { it.startMs to it.endMs })
        assertSame(c, Captions.mergeUp(c, 1))
    }

    @Test fun `trim stays between the neighbours and long enough`() {
        val c = listOf(Caption(1, emptyList(), 0, 1_000), Caption(2, emptyList(), 1_500, 2_500), Caption(3, emptyList(), 3_000, 4_000))
        val t = Captions.trim(c, 2, 200, 3_900, 10_000)[1]
        assertEquals(1_000L to 3_000L, t.startMs to t.endMs)
        val short = Captions.trim(c, 2, 2_400, 2_450, 10_000)[1]
        assertEquals(Captions.MIN_MS, short.endMs - short.startMs)
    }

    @Test fun `rechunk keeps edited words`() {
        val c = Captions.retype(Captions.chunk(steady, 1, 1), 1, "A B C D E")
        assertEquals(listOf("A B C", "D E f", "g"), Captions.rechunk(c, 0, 10).map { it.text })
    }

    @Test fun `fit drops lines past the end and cuts the last`() {
        val c = listOf(Caption(1, emptyList(), 0, 1_000), Caption(2, emptyList(), 1_500, 2_500))
        assertEquals(listOf(0L to 1_000L, 1_500L to 1_800L), Captions.fit(c, 1_800).map { it.startMs to it.endMs })
        assertEquals(1, Captions.fit(c, 1_600).size)
    }
}
