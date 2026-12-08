package dev.zakyymuh.timebox.core.collection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DexTest {
    private val today = LocalDate.of(2026, 11, 8)
    private fun entry(id: Long, number: Int, owned: Boolean) =
        DexEntry(id = id, number = number, name = "P$number", species = "", owned = owned, photo = null, acquired = null, note = "")

    @Test fun `the first entry is number one`() = assertEquals(1, Dex.nextNumber(emptyList()))

    @Test fun `numbers are never reused, even after a delete`() {
        // #2 was deleted; the next one is still after the highest.
        assertEquals(4, Dex.nextNumber(listOf(1, 3)))
    }

    @Test fun `getting a wished plant keeps its number and dates it today`() {
        val got = Dex.gotIt(entry(5, 7, owned = false), today)
        assertTrue(got.owned)
        assertEquals(7, got.number)
        assertEquals(today, got.acquired)
    }

    @Test fun `a form needs a species`() {
        assertFalse(DexForm(species = "  ").isValid)
        assertTrue(DexForm(species = "Greenovia").isValid)
    }

    @Test fun `the title is the species, genus first`() {
        assertEquals("Astrophytum asterias", DexForm(species = " Astrophytum asterias ").title)
        assertEquals("Astrophytum asterias", DexForm(name = "Kikko", species = "Astrophytum asterias").title)
    }

    @Test fun `with no species the title falls back to the name, as a seedling's cross`() =
        assertEquals("Kikko × Hakuun", DexForm(name = "Kikko × Hakuun").title)

    @Test fun `a species over the limit is invalid`() {
        assertFalse(DexForm(species = "x".repeat(DexForm.MAX_SPECIES + 1)).isValid)
    }

    @Test fun `the star filter keeps only starred plants when on`() {
        val plain = entry(1, 1, owned = true)
        val star = entry(2, 2, owned = true).copy(starred = true)
        assertEquals(listOf(star), Dex.starred(listOf(plain, star), on = true))
        assertEquals(listOf(plain, star), Dex.starred(listOf(plain, star), on = false))
    }
}
