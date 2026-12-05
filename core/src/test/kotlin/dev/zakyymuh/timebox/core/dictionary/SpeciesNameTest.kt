package dev.zakyymuh.timebox.core.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeciesNameTest {
    @Test fun `the first word is the genus and the rest the species`() {
        assertEquals(SpeciesName.Parts("Astrophytum", "asterias"), SpeciesName.split("Astrophytum asterias"))
        assertEquals(SpeciesName.Parts("Astrophytum", "asterias 'Super Kabuto'"), SpeciesName.split("  Astrophytum   asterias 'Super Kabuto' "))
        assertEquals(SpeciesName.Parts("Gymnocalycium", ""), SpeciesName.split("Gymnocalycium"))
        assertEquals(SpeciesName.Parts("", ""), SpeciesName.split("   "))
    }

    @Test fun `joining writes the genus first and skips a blank box`() {
        assertEquals("Astrophytum asterias", SpeciesName.join(" Astrophytum ", "asterias "))
        assertEquals("Gymnocalycium", SpeciesName.join("Gymnocalycium", ""))
        assertEquals("asterias", SpeciesName.join("", "asterias"))
        assertEquals("", SpeciesName.join(" ", " "))
    }

    @Test fun `split then join gives the same name back`() {
        listOf("Astrophytum asterias var. nudum", "Gymnocalycium sp.", "Ariocarpus").forEach {
            val parts = SpeciesName.split(it)
            assertEquals(it, SpeciesName.join(parts.genus, parts.species))
        }
    }

    @Test fun `the genus gets its capital`() {
        assertEquals("Astrophytum", SpeciesName.tidyGenus("aSTROPHYTUM"))
        assertEquals("×Pachyveria", SpeciesName.tidyGenus("×pachyveria"))
        assertEquals("", SpeciesName.tidyGenus(""))
    }

    @Test fun `only the species' first word goes lower case`() {
        assertEquals("asterias 'Super Kabuto'", SpeciesName.tidySpecies("Asterias 'Super Kabuto'"))
        assertEquals("'Super Kabuto'", SpeciesName.tidySpecies("'Super Kabuto'"))
        assertEquals("asterias ", SpeciesName.tidySpecies("ASTERIAS "))
        assertEquals("sp.", SpeciesName.tidySpecies("Sp."))
    }

    @Test fun `suggestions fit the species and the genus`() {
        val bySpecies = SpeciesCatalog.suggestions("asterias", "")
        assertTrue(bySpecies.isNotEmpty())
        assertEquals("Astrophytum asterias", bySpecies.first().name)

        val inGenus = SpeciesCatalog.suggestions("", "astro")
        assertTrue(inGenus.isNotEmpty())
        assertTrue(inGenus.all { it.genus == "Astrophytum" && !it.genusLevel })

        assertTrue(SpeciesCatalog.suggestions("asterias", "Ariocarpus").isEmpty())
        assertTrue(SpeciesCatalog.suggestions(" ", "").isEmpty())
    }

    @Test fun `the whole name typed in the species box still finds it`() {
        assertEquals("Astrophytum asterias", SpeciesCatalog.suggestions("Astrophytum asterias", "").first().name)
    }
}
