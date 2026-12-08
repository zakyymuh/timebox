package dev.zakyymuh.timebox.core.collection

import dev.zakyymuh.timebox.core.dictionary.SpeciesCatalog
import dev.zakyymuh.timebox.core.dictionary.SpeciesName

/**
 * Plants used to have a name of their own beside their species. Now the species is the title,
 * so an old plant is moved over once, losing nothing:
 * - with a species, that is the title; a different old name goes to the top of the notes;
 * - with none, the old name becomes the species: the dictionary's spelling when it knows
 *   that exact name, else as typed, first word the genus.
 */
object DexRename {
    data class Renamed(val name: String, val species: String, val note: String)

    fun of(name: String, species: String, note: String): Renamed {
        val oldName = name.trim()
        val given = species.trim()
        val newSpecies = given.ifBlank { known(oldName) ?: typed(oldName) }
        val kept = if (oldName.isBlank() || same(oldName, newSpecies)) note else withWasCalled(oldName, note)
        return Renamed(name = newSpecies, species = newSpecies, note = kept)
    }

    /** The dictionary's name for [typed], only on an exact or alias match: no guessing. */
    private fun known(typed: String): String? {
        val n = SpeciesCatalog.normalize(typed)
        if (n.isBlank()) return null
        return SpeciesCatalog.all.firstOrNull { SpeciesCatalog.normalize(it.name) == n || n in it.aliases }?.name
    }

    private fun typed(text: String): String {
        val parts = SpeciesName.split(text)
        return SpeciesName.join(SpeciesName.tidyGenus(parts.genus), SpeciesName.tidySpecies(parts.species))
    }

    private fun same(a: String, b: String) = SpeciesCatalog.normalize(a) == SpeciesCatalog.normalize(b)

    private fun withWasCalled(oldName: String, note: String): String {
        val line = "Was called: $oldName"
        return if (note.isBlank()) line else "$line\n${note.trim()}"
    }
}
