package dev.zakyymuh.timebox.core.dictionary

import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.location.Location

/** Where a species grows wild, which says most of how to keep it. */
enum class Habitat(val label: String, val about: String) {
    DESERT("Desert", "Arid, open, rocky ground. Full sun, gritty soil, and a dry rest in the cool season."),
    GRASSLAND("Grassland", "Open savanna or pampas, among grasses. Bright light softened by the grass; takes a little more water."),
    FOREST("Forest", "Seasonally dry forest on rocky ground. Dappled light, a growing season, then a leafless dry rest."),
    JUNGLE("Jungle", "Tropical rainforest, often on trees. Humid all year, no harsh sun, an airy organic mix."),
    OTHER("Other", "Anything else, such as mountain cliffs or a garden hybrid: see the species."),
}

enum class Humidity(val label: String) { LOW("Low"), MEDIUM("Medium"), HIGH("High") }

/**
 * One species' care, bundled with the app. [sun] and [grit] run 1 to 3: three suns is hard,
 * full sun; three rocks is a very gritty, fast-draining mix, [mineral] percent grit. A
 * [genusLevel] entry stands in for any species of its [genus] papacti has no entry for.
 */
data class Species(
    val name: String,
    val genus: String,
    val habitat: Habitat,
    val sun: Int,
    val grit: Int,
    val mineral: Int,
    val mix: String,
    val humidity: Humidity,
    val note: String,
    /** Other names it is typed or sold under, lower case. */
    val aliases: List<String> = emptyList(),
    /** Its encyclopedia write-up, if there is one. */
    val encyclopediaId: String? = null,
    val genusLevel: Boolean = false,
) {
    val sunIcons: String get() = "☀️".repeat(sun)
    val gritIcons: String get() = "🪨".repeat(grit)
}

/** What the levels mean, for the information card and a species' page. */
object Care {
    val sunLevels = listOf(
        "☀️" to "Bright, but no harsh direct sun: dappled shade or a bright window. About 2,500–10,000 lux (Light check: Medium).",
        "☀️☀️" to "Bright with some sun: morning or filtered sun, or 30–50% shade cloth. Harsh midday sun can scorch it. About 10,000–20,000 lux (Bright).",
        "☀️☀️☀️" to "Full sun: 4–6 hours or more of direct sun a day; fine in the open at the farm. 20,000 lux and up (Sun).",
    )
    val gritLevels = listOf(
        "🪨" to "Holds some moisture: about half mineral grit, half organic.",
        "🪨🪨" to "Gritty: about 55–65% mineral (pumice, lava, perlite), the rest cactus soil.",
        "🪨🪨🪨" to "Very gritty and fast-draining: 70% mineral or more. For rot-prone plants and taproots.",
    )

    fun sun(level: Int): String = sunLevels[level.coerceIn(1, 3) - 1].second
    fun grit(level: Int): String = gritLevels[level.coerceIn(1, 3) - 1].second
}

/** The species papacti knows, and how a typed name finds one. */
object SpeciesCatalog {
    const val MAX_SUGGESTIONS = 6

    val all: List<Species> = DictionaryData.species.sortedBy { it.name.lowercase() }

    /** Lower case, plain quotes, single spaces. */
    fun normalize(text: String): String =
        text.lowercase().replace('‘', '\'').replace('’', '\'').replace('"', '\'').trim().replace(Regex("\\s+"), " ")

    /**
     * The species [typed] names: first exactly (a named form like 'Nudum' before its
     * species), then its genus and species without a cultivar, then its genus.
     */
    fun find(typed: String): Species? {
        val name = normalize(typed)
        if (name.isBlank()) return null
        all.firstOrNull { normalize(it.name) == name || name in it.aliases }?.let { return it }
        val words = name.replace(Regex("'[^']*'?"), " ").trim().split(" ").filter { it.isNotBlank() }
        val genus = words.firstOrNull() ?: return null
        if (words.size >= 2) {
            val pair = "${words[0]} ${words[1]}"
            all.firstOrNull { !it.genusLevel && (normalize(it.name) == pair || pair in it.aliases) }?.let { return it }
        }
        return all.firstOrNull { it.genusLevel && (it.genus.lowercase() == genus || genus in it.aliases) }
    }

    /** For the species field: what contains [query], A to Z, a few at most. */
    fun suggestions(query: String): List<Species> {
        val q = normalize(query)
        if (q.isBlank()) return emptyList()
        return all.filter { normalize(it.name).contains(q) || it.aliases.any { a -> a.contains(q) } }.take(MAX_SUGGESTIONS)
    }

    /**
     * For the Species and Genus boxes: what fits both. With only a genus, the species papacti
     * knows in it; a species typed with its genus still finds it. Those whose species starts
     * with what was typed come first.
     */
    fun suggestions(species: String, genus: String): List<Species> {
        val s = normalize(species)
        val g = normalize(genus)
        if (s.isBlank() && g.isBlank()) return emptyList()
        return all
            .filter { g.isBlank() || it.genus.lowercase().startsWith(g) }
            .filter { if (s.isBlank()) !it.genusLevel else normalize(it.name).contains(s) || it.aliases.any { a -> a.contains(s) } }
            .sortedBy { if (s.isNotBlank() && normalize(SpeciesName.split(it.name).species).startsWith(s)) 0 else 1 }
            .take(MAX_SUGGESTIONS)
    }
}

/**
 * One dictionary line: a species from the collection, owned, wished or once kept. [species]
 * is null when papacti has no care for it yet. Sales are never counted.
 */
data class DictionaryRow(
    val key: String,
    val name: String,
    val species: Species?,
    val owned: Int,
    val indoor: Int,
    val farm: Int,
    val wished: Int,
    /** Owned and wished plants of this species, in collection order; never sold ones. */
    val plantIds: List<Long>,
) {
    /** "3 owned, 2 indoor and 1 at the farm. 1 wished"; empty when there are none left. */
    val counts: String
        get() = listOfNotNull(
            if (owned > 0) "$owned owned, $indoor indoor and $farm at the farm" else null,
            if (wished > 0) "$wished wished" else null,
        ).joinToString(". ")
}

object Dictionary {
    /** Every species in [entries] with a name, A to Z. */
    fun rows(entries: List<DexEntry>): List<DictionaryRow> =
        entries.filter { it.species.isNotBlank() }
            .groupBy { keyOf(it.species) }
            .map { (key, group) -> lineOf(key, group) }
            .sortedBy { it.name.lowercase() }

    /** The line for [key], from all of [entries]; null when nothing has that species. */
    fun row(key: String, entries: List<DexEntry>): DictionaryRow? =
        entries.filter { it.species.isNotBlank() && keyOf(it.species) == key }.takeIf { it.isNotEmpty() }?.let { lineOf(key, it) }

    private fun lineOf(key: String, group: List<DexEntry>): DictionaryRow {
        val species = SpeciesCatalog.find(group.first().species)
        val owned = group.filter { it.inCollection }
        val wished = group.filter { !it.owned }
        return DictionaryRow(
            key = key,
            name = species?.name ?: group.first().species.trim().replace(Regex("\\s+"), " "),
            species = species,
            owned = owned.size,
            indoor = owned.count { it.location == Location.INDOOR },
            farm = owned.count { it.location == Location.FARM },
            wished = wished.size,
            plantIds = group.filter { it.inCollection || !it.owned }.map { it.id },
        )
    }

    /** Plants share a line when they find the same species, or else when they were typed the same. */
    fun keyOf(typed: String): String = SpeciesCatalog.find(typed)?.name ?: SpeciesCatalog.normalize(typed)
}
