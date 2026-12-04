package dev.zakyymuh.timebox.core.location

import java.time.LocalDate

/** Where a plant lives. Stored by name, so reordering this is safe; renaming is not. */
enum class Location(val icon: String, val label: String) {
    INDOOR("🏠", "Indoor"),
    FARM("🪴", "Farm"),
    ;

    /** With two places, a single move always goes to the other one. */
    val other: Location get() = if (this == INDOOR) FARM else INDOOR

    companion object {
        /** The place stored as [name]; null for none (a wish) or a name this version doesn't know. */
        fun of(name: String?): Location? = entries.firstOrNull { it.name == name }
    }
}

/**
 * One line of a plant's move log: it went to [location] on [movedOn]. The first line is
 * its [registered] one, where it started; that one can't be deleted.
 */
data class Move(
    val id: Long,
    val location: Location,
    val movedOn: LocalDate,
    val note: String,
    val registered: Boolean,
)

object Moves {
    const val MAX_NOTE = 120

    /** Newest first: by day, and on the same day the one made later first. */
    fun newestFirst(log: List<Move>): List<Move> =
        log.sortedWith(compareByDescending<Move> { it.movedOn }.thenByDescending { it.id })

    /** Where the newest move put the plant; null with no log at all. */
    fun current(log: List<Move>): Location? = newestFirst(log).firstOrNull()?.location

    fun canDelete(move: Move): Boolean = !move.registered

    /** A move can't be dated before the plant was registered. */
    fun date(picked: LocalDate, registeredOn: LocalDate?): LocalDate =
        if (registeredOn != null && picked < registeredOn) registeredOn else picked

    /** Of the plants picked ([where] each is now), those that actually move to [to]. */
    fun moving(where: Map<Long, Location?>, to: Location): List<Long> =
        where.filter { (_, at) -> at != null && at != to }.keys.toList()

    fun note(text: String): String = text.trim().take(MAX_NOTE)

    /** [filter] null is All; otherwise only what is at that place. */
    fun <T> filter(items: List<T>, filter: Location?, location: (T) -> Location?): List<T> =
        if (filter == null) items else items.filter { location(it) == filter }
}
