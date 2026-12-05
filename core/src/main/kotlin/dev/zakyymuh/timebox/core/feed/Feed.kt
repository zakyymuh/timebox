package dev.zakyymuh.timebox.core.feed

import dev.zakyymuh.timebox.core.collection.Dex
import dev.zakyymuh.timebox.core.collection.DexEntry
import dev.zakyymuh.timebox.core.collection.Sale
import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.location.Move
import dev.zakyymuh.timebox.core.location.Moves
import dev.zakyymuh.timebox.core.motor.Money
import dev.zakyymuh.timebox.core.plants.Plant
import dev.zakyymuh.timebox.core.plants.PlantsOverview
import dev.zakyymuh.timebox.core.plants.Watering
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What happened, newest kinds of news in the order a day's posts are shown. */
enum class PostKind(val icon: String, val title: String) {
    NEW("🪴", "New in collection"),
    FOR_SALE("🏷️", "Up for sale"),
    SOLD("💰", "Sold"),
    MOVED("🚚", "Moved"),
    DIED("🥀", "Rest in peace"),
}

/**
 * One plant in a post. [entry] is null for a sale whose plant was removed since: only its
 * name is left. [line] is what is special about it: a price, a move, what it died of.
 */
data class PostItem(val entry: DexEntry?, val name: String, val line: String)

/** One post: everything of one [kind] on one [date]. Several items swipe as a carousel. */
data class ActivityPost(val kind: PostKind, val date: LocalDate, val items: List<PostItem>)

/** A move of plant [dexId] in the collection. */
data class PlantMove(val dexId: Long, val move: Move)

object Feed {
    /** How far back the feed looks. */
    const val DAYS = 14

    /**
     * Everything that happened in the collection in the last [DAYS] days, newest first: new
     * plants (by the day you got them), listings, sales, moves and deaths. Things of one kind
     * on one day share a post.
     */
    fun activity(
        entries: List<DexEntry>,
        sales: List<Sale>,
        moves: List<PlantMove>,
        today: LocalDate,
    ): List<ActivityPost> {
        val since = today.minusDays(DAYS.toLong() - 1)
        fun recent(date: LocalDate?) = date != null && date >= since && date <= today
        val byId = entries.associateBy { it.id }
        val found = mutableListOf<Triple<PostKind, LocalDate, PostItem>>()

        entries.filter { it.owned && recent(it.acquired) }.forEach { e ->
            found += Triple(PostKind.NEW, e.acquired!!, PostItem(e, e.name, e.species))
        }
        entries.filter { it.forSale && it.soldOn == null && recent(it.forSaleSince) }.forEach { e ->
            found += Triple(PostKind.FOR_SALE, e.forSaleSince!!, PostItem(e, e.name, e.askingPrice?.let(Money::rupiah) ?: "No price yet"))
        }
        sales.filter { recent(it.soldOn) }.forEach { sale ->
            val e = sale.dexId?.let(byId::get)
            val what = if (sale.quantity > 1) "${sale.quantity} × " else ""
            found += Triple(PostKind.SOLD, sale.soldOn, PostItem(e, sale.plantName, what + Money.rupiah(sale.price)))
        }
        moves.groupBy { it.dexId }.forEach { (dexId, log) ->
            val e = byId[dexId] ?: return@forEach
            val oldestFirst = Moves.newestFirst(log.map { it.move }).reversed()
            oldestFirst.forEachIndexed { i, move ->
                if (move.registered || !recent(move.movedOn)) return@forEachIndexed
                val from = oldestFirst.getOrNull(i - 1)?.location
                found += Triple(PostKind.MOVED, move.movedOn, PostItem(e, e.name, movedLine(from, move.location, move.note)))
            }
        }
        entries.filter { it.died && recent(it.diedOn) }.forEach { e ->
            found += Triple(PostKind.DIED, e.diedOn!!, PostItem(e, e.name, e.diedNote))
        }

        return found
            .groupBy { (kind, date, _) -> kind to date }
            .map { (key, group) -> ActivityPost(key.first, key.second, group.map { it.third }.sortedBy { it.entry?.number ?: Int.MAX_VALUE }) }
            .sortedWith(compareByDescending<ActivityPost> { it.date }.thenBy { it.kind.ordinal })
    }

    /** "🏠 Indoor → 🪴 Farm · into the sun". */
    fun movedLine(from: Location?, to: Location, note: String): String {
        val path = listOfNotNull(from?.let { "${it.icon} ${it.label}" }, "${to.icon} ${to.label}").joinToString(" → ")
        return if (note.isBlank()) path else "$path · ${note.trim()}"
    }

    /** "Today", "Yesterday", "3d", or "2w" for the post's corner. */
    fun age(date: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(date, today)
        return when {
            days <= 0 -> "Today"
            days == 1L -> "Yesterday"
            days < 7 -> "${days}d"
            else -> "${days / 7}w"
        }
    }

    /** "#024 · Astrophytum asterias · 🏠", the line under a plant's name. */
    fun caption(entry: DexEntry): String =
        listOfNotNull(Dex.label(entry.number), entry.species.takeIf { it.isNotBlank() }, entry.location?.icon).joinToString(" · ")
}

/** The "water today" post: what is due (or overdue) and what was already watered today. */
data class WaterToday(val due: List<Plant>, val watered: List<Plant>) {
    val allDone: Boolean get() = due.isEmpty() && watered.isNotEmpty()
}

/** The "next watering" post: the soonest day something is due, and everything due then. */
data class NextWatering(val on: LocalDate, val inDays: Int, val plants: List<Plant>)

object WateringPosts {
    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    fun today(plants: List<Plant>, waterings: List<Watering>, today: LocalDate): WaterToday {
        val overview = PlantsOverview.of(plants, waterings, today)
        val wateredIds = waterings.filter { it.date == today }.map { it.plantId }.toSet()
        return WaterToday(
            due = overview.due.map { it.plant },
            watered = plants.filter { it.id in wateredIds }.sortedBy { it.name },
        )
    }

    fun next(plants: List<Plant>, waterings: List<Watering>, today: LocalDate): NextWatering? {
        val upcoming = PlantsOverview.of(plants, waterings, today).upcoming.filter { it.nextDue != null }
        val soonest = upcoming.minOfOrNull { it.nextDue!! } ?: return null
        return NextWatering(
            on = soonest,
            inDays = ChronoUnit.DAYS.between(today, soonest).toInt(),
            plants = upcoming.filter { it.nextDue == soonest }.map { it.plant },
        )
    }

    /** "Tomorrow, Sun 6 Dec" or "In 3 days, Tue 8 Dec". */
    fun whenLine(next: NextWatering): String {
        val lead = if (next.inDays == 1) "Tomorrow" else "In ${next.inDays} days"
        return "$lead, ${next.on.format(day)}"
    }
}
