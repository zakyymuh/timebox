package dev.zakyymuh.timebox.core.dictionary

import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.location.Location
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DictionaryTest {
    private fun plant(
        id: Long,
        species: String,
        owned: Boolean = true,
        at: Location? = if (owned) Location.INDOOR else null,
        sold: Boolean = false,
    ) = DexEntry(
        id = id, number = id.toInt(), name = "P$id", species = species, owned = owned, photo = null,
        acquired = null, note = "", soldOn = if (sold) LocalDate.of(2026, 12, 1) else null, location = at,
    )

    @Test fun `every species has care levels in range and a mix`() {
        SpeciesCatalog.all.forEach { s ->
            assertTrue(s.name, s.sun in 1..3)
            assertTrue(s.name, s.grit in 1..3)
            assertTrue(s.name, s.mineral in 0..100)
            assertTrue(s.name, s.mix.isNotBlank())
        }
        assertEquals(SpeciesCatalog.all.size, SpeciesCatalog.all.map { it.name }.distinct().size)
    }

    @Test fun `the levels read as icons`() {
        val s = SpeciesCatalog.find("Ariocarpus fissuratus")!!
        assertEquals("☀️☀️☀️", s.sunIcons)
        assertEquals("🪨🪨🪨", s.gritIcons)
    }

    @Test fun `a name is found whatever its case and spacing`() {
        assertEquals("Obregonia denegrii", SpeciesCatalog.find("  obregonia   DENEGRII ")?.name)
    }

    @Test fun `a named form is found before its species`() {
        assertEquals("Astrophytum asterias 'Nudum'", SpeciesCatalog.find("Astrophytum asterias 'nudum'")?.name)
        assertEquals("Astrophytum asterias 'Nudum'", SpeciesCatalog.find("Astrophytum asterias ‘Nudum’")?.name)
    }

    @Test fun `an unknown cultivar falls back to its species`() {
        assertEquals("Astrophytum asterias", SpeciesCatalog.find("Astrophytum asterias 'Super Kabuto'")?.name)
        assertEquals("Ariocarpus fissuratus", SpeciesCatalog.find("Ariocarpus fissuratus Godzilla")?.name)
    }

    @Test fun `an unknown species falls back to its genus where papacti has one`() {
        assertEquals("Gymnocalycium (hybrid)", SpeciesCatalog.find("Gymnocalycium baldianum")?.name)
        assertEquals("Aeonium (Greenovia)", SpeciesCatalog.find("Greenovia aurea")?.name)
        assertNull(SpeciesCatalog.find("Mammillaria plumosa"))
        assertNull(SpeciesCatalog.find(""))
    }

    @Test fun `an old name still finds the plant`() {
        assertEquals("Haworthia viscosa", SpeciesCatalog.find("Haworthiopsis viscosa")?.name)
    }

    @Test fun `the picker suggests species containing what was typed`() {
        val names = SpeciesCatalog.suggestions("astro").map { it.name }
        assertTrue(names.containsAll(listOf("Astrophytum asterias", "Astrophytum myriostigma")))
        assertTrue(names.all { it.startsWith("Astrophytum") })
        assertEquals(emptyList<Species>(), SpeciesCatalog.suggestions(" "))
        assertTrue(SpeciesCatalog.suggestions("a").size <= SpeciesCatalog.MAX_SUGGESTIONS)
    }

    @Test fun `the dictionary lists every species ever kept, A to Z, with owned and wished counts`() {
        val rows = Dictionary.rows(
            listOf(
                plant(1, "Astrophytum asterias"),
                plant(2, "astrophytum asterias 'Super Kabuto'", at = Location.FARM),
                plant(3, "Astrophytum asterias", owned = false),
                plant(4, "Obregonia denegrii", sold = true),
                plant(5, "Mammillaria plumosa"),
                plant(6, ""),
            ),
        )
        assertEquals(listOf("Astrophytum asterias", "Mammillaria plumosa", "Obregonia denegrii"), rows.map { it.name })
        val asterias = rows[0]
        assertEquals(2, asterias.owned)
        assertEquals(1, asterias.indoor)
        assertEquals(1, asterias.farm)
        assertEquals(1, asterias.wished)
        assertEquals(listOf(1L, 2L, 3L), asterias.plantIds)
        assertEquals("2 owned, 1 indoor and 1 at the farm. 1 wished", asterias.counts)
    }

    @Test fun `a species only sold keeps its care and says nothing about the sale`() {
        val row = Dictionary.rows(listOf(plant(4, "Obregonia denegrii", sold = true))).single()
        assertEquals("", row.counts)
        assertEquals(emptyList<Long>(), row.plantIds)
        assertEquals("Obregonia denegrii", row.species?.name)
    }

    @Test fun `a species papacti doesn't know is listed under what was typed`() {
        val row = Dictionary.rows(listOf(plant(5, " Mammillaria  plumosa"))).single()
        assertNull(row.species)
        assertEquals("Mammillaria plumosa", row.name)
        assertEquals(row, Dictionary.row(row.key, listOf(plant(5, " Mammillaria  plumosa"))))
    }

    @Test fun `each type and humidity has words for the information card`() {
        Habitat.entries.forEach { assertTrue(it.about.isNotBlank()) }
        Humidity.entries.forEach { assertTrue(it.label.isNotBlank()) }
        assertEquals(3, Care.sunLevels.size)
        assertEquals(3, Care.gritLevels.size)
    }
}
