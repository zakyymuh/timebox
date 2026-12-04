package dev.zakyymuh.timebox.core.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MovesTest {
    private val mar3 = LocalDate.of(2026, 3, 3)
    private val dec4 = LocalDate.of(2026, 12, 4)

    private fun move(id: Long, at: Location, on: LocalDate, registered: Boolean = false) =
        Move(id, at, on, note = "", registered = registered)

    @Test fun `there are two places, home and farm, each with its icon`() {
        assertEquals(listOf(Location.INDOOR, Location.FARM), Location.entries)
        assertEquals("🏠", Location.INDOOR.icon)
        assertEquals("🪴", Location.FARM.icon)
        assertEquals("Indoor", Location.INDOOR.label)
        assertEquals("Farm", Location.FARM.label)
    }

    @Test fun `the other place is where a single move goes`() {
        assertEquals(Location.FARM, Location.INDOOR.other)
        assertEquals(Location.INDOOR, Location.FARM.other)
    }

    @Test fun `a stored name reads back, and anything else is no place`() {
        assertEquals(Location.FARM, Location.of("FARM"))
        assertNull(Location.of(null))
        assertNull(Location.of("GREENHOUSE"))
    }

    @Test fun `the log reads newest first, by day and then by when it was made`() {
        val registered = move(1, Location.INDOOR, mar3, registered = true)
        val out = move(2, Location.FARM, dec4)
        val back = move(3, Location.INDOOR, dec4)
        assertEquals(listOf(back, out, registered), Moves.newestFirst(listOf(registered, back, out)))
    }

    @Test fun `a plant is where its newest move put it`() {
        val log = listOf(move(1, Location.INDOOR, mar3, registered = true), move(2, Location.FARM, dec4))
        assertEquals(Location.FARM, Moves.current(log))
        assertNull(Moves.current(emptyList()))
    }

    @Test fun `a move dated later but made earlier still wins on its day`() {
        val log = listOf(move(5, Location.FARM, dec4), move(6, Location.INDOOR, mar3.plusDays(1)))
        assertEquals(Location.FARM, Moves.current(log))
    }

    @Test fun `only the registration cannot be deleted`() {
        assertFalse(Moves.canDelete(move(1, Location.INDOOR, mar3, registered = true)))
        assertTrue(Moves.canDelete(move(2, Location.FARM, dec4)))
    }

    @Test fun `a move is never dated before the plant was registered`() {
        assertEquals(mar3, Moves.date(mar3.minusDays(10), registeredOn = mar3))
        assertEquals(dec4, Moves.date(dec4, registeredOn = mar3))
        assertEquals(dec4, Moves.date(dec4, registeredOn = null))
    }

    @Test fun `a bulk move skips plants already there and plants with no place`() {
        val where = mapOf(1L to Location.INDOOR, 2L to Location.FARM, 3L to null, 4L to Location.INDOOR)
        assertEquals(listOf(1L, 4L), Moves.moving(where, to = Location.FARM))
    }

    @Test fun `a note is trimmed and kept short`() {
        assertEquals("rainy season", Moves.note("  rainy season "))
        assertEquals(Moves.MAX_NOTE, Moves.note("x".repeat(500)).length)
    }

    @Test fun `the All filter shows everything, a place shows only what is there`() {
        val plants = listOf("a" to Location.INDOOR, "b" to Location.FARM, "c" to null)
        assertEquals(plants, Moves.filter(plants, null) { it.second })
        assertEquals(listOf("b" to Location.FARM), Moves.filter(plants, Location.FARM) { it.second })
    }
}
