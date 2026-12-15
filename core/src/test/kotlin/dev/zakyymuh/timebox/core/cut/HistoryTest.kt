package dev.zakyymuh.timebox.core.cut

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    @Test fun `each change is a step, undone newest first`() {
        val h = History<Int>()
        h.changed(1, 2)
        h.changed(2, 3)
        assertEquals(3 - 1, h.undo())
        assertEquals(1, h.undo())
        assertNull(h.undo())
        assertFalse(h.canUndo)
    }

    @Test fun `no change, no step`() {
        val h = History<Int>()
        h.changed(1, 1)
        assertFalse(h.canUndo)
    }

    @Test fun `changes with the same key are one step until the session ends`() {
        val h = History<String>()
        h.changed("", "h", "type-1")
        h.changed("h", "hi", "type-1")
        assertEquals(1, h.size)
        h.endSession()
        h.changed("hi", "hi!", "type-1")
        assertEquals(2, h.size)
        h.changed("hi!", "HI!", "type-2")
        assertEquals(3, h.size)
        h.changed("HI!", "x", null)
        h.changed("x", "y", null)
        assertEquals(5, h.size)
    }

    @Test fun `old steps fall off past the limit`() {
        val h = History<Int>(limit = 3)
        (1..5).forEach { h.changed(it, it + 1) }
        assertEquals(listOf(5, 4, 3), listOf(h.undo(), h.undo(), h.undo()))
        assertNull(h.undo())
    }

    @Test fun `forget drops a step that came to nothing`() {
        val h = History<String>()
        h.changed("a", "a+box", null)
        h.forgetIfBackTo("a")
        assertFalse(h.canUndo)
        h.changed("a", "b", null)
        h.forgetIfBackTo("c")
        assertTrue(h.canUndo)
    }
}
