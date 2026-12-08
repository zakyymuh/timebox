package dev.zakyymuh.timebox.core.collection

import dev.zakyymuh.timebox.core.dictionary.SpeciesCatalog
import dev.zakyymuh.timebox.core.dictionary.SpeciesName

/**
 * Plants used to have a name of their own beside their species. Now the species is the title,
 * so an old plant is moved over once:
 * - with a species, that is the title and the old name is dropped;
 * - with none, the old name becomes the species: the dictionary's spelling when it knows
 *   that exact name, else as typed, first word the genus.
 */
object DexRename {
    data class Renamed(val name: String, val species: String, val note: String)

    fun of(name: String, species: String, note: String): Renamed {
        val oldName = name.trim()
        val given = species.trim()
        val newSpecies = given.ifBlank { known(oldName) ?: typed(oldName) }
        return Renamed(name = newSpecies, species = newSpecies, note = note)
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

    /** Takes out the "Was called: …" lines an earlier version of this move put in the notes. */
    fun withoutWasCalled(note: String): String =
        note.lines().filterNot { it.startsWith(WAS_CALLED) }.joinToString("\n").trim()

    private const val WAS_CALLED = "Was called: "
}
