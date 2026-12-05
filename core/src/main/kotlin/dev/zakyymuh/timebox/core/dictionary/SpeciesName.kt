package dev.zakyymuh.timebox.core.dictionary

/**
 * A plant's name is written genus first, then species: *Astrophytum asterias*. The form asks
 * for the two in separate boxes, so they can't be mixed up, and stores them joined as one name.
 */
object SpeciesName {
    data class Parts(val genus: String, val species: String)

    /** The first word is the genus; everything after it (species, var., 'cultivar', sp.) is the species. */
    fun split(full: String): Parts {
        val text = full.trim().replace(Regex("\\s+"), " ")
        val gap = text.indexOf(' ')
        return if (gap < 0) Parts(text, "") else Parts(text.substring(0, gap), text.substring(gap + 1))
    }

    /** "Astrophytum asterias"; just the one that is filled in when the other is blank. */
    fun join(genus: String, species: String): String =
        listOf(genus.trim(), species.trim()).filter { it.isNotEmpty() }.joinToString(" ").replace(Regex("\\s+"), " ")

    /** The genus with a capital and the rest lower case, as it is written. */
    fun tidyGenus(typed: String): String {
        val lower = typed.lowercase()
        val first = lower.indexOfFirst { it.isLetter() }
        return if (first < 0) lower else lower.substring(0, first) + lower[first].uppercaseChar() + lower.substring(first + 1)
    }

    /**
     * The species' first word in lower case, as it is written. A cultivar in quotes, and
     * everything after the first word, keeps the capitals it was typed with.
     */
    fun tidySpecies(typed: String): String {
        val start = typed.indexOfFirst { !it.isWhitespace() }
        if (start < 0 || typed[start] in QUOTES) return typed
        val end = typed.indexOf(' ', start).let { if (it < 0) typed.length else it }
        return typed.substring(0, start) + typed.substring(start, end).lowercase() + typed.substring(end)
    }

    private val QUOTES = setOf('\'', '"', '‘', '’', '“', '”')
}
