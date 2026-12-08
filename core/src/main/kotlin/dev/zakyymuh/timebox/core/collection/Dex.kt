package dev.zakyymuh.timebox.core.collection

import dev.zakyymuh.timebox.core.location.Location
import dev.zakyymuh.timebox.core.motor.Money
import java.time.LocalDate

/**
 * One plant in the dex: either in the collection ([owned]) or on the wishlist.
 * [number] is given once and never changes, so a wished plant keeps it when you get it.
 * [photo] is a file name inside the app's own storage.
 */
data class DexEntry(
    val id: Long,
    val number: Int,
    val name: String,
    val species: String,
    val owned: Boolean,
    val photo: String?,
    val acquired: LocalDate?,
    val note: String,
    /** The price seen for a wish, in rupiah: one price, or a range. */
    val priceLow: Long? = null,
    val priceHigh: Long? = null,
    /** Up for sale, at [askingPrice] rupiah (each). */
    val forSale: Boolean = false,
    val askingPrice: Long? = null,
    /** The whole plant was sold on this day: kept, but out of the collection. */
    val soldOn: LocalDate? = null,
    /** The day it last went up for sale; null when not for sale. */
    val forSaleSince: LocalDate? = null,
    /** Where it lives; null for a wish, which isn't anywhere yet. A sold plant keeps its last place. */
    val location: Location? = null,
    /** It died that day: kept, with its photos and history, but out of the collection. */
    val diedOn: LocalDate? = null,
    /** What happened, e.g. "root rot"; may be blank. */
    val diedNote: String = "",
    /** Starred by the owner, for the ★ filter. */
    val starred: Boolean = false,
) {
    /** Owned and still here: what the collection's count and breeding show. */
    val inCollection: Boolean get() = owned && soldOn == null && diedOn == null

    /** What the collection grid shows: in the collection and not on the sales shelf. */
    val inGrid: Boolean get() = inCollection && !forSale

    /** Died: shown greyed at the bottom of the collection. */
    val died: Boolean get() = owned && diedOn != null

    /** Sold or died: its page still opens, but nothing on it can be changed. */
    val readOnly: Boolean get() = soldOn != null || diedOn != null
}

/**
 * What the edit screen holds. A plant has no name of its own: its title is its [species],
 * genus first. The screen never sets [name]; it only stands in for a title where there is no
 * species, such as a seedling titled after its cross.
 */
data class DexForm(
    val name: String = "",
    val species: String = "",
    val note: String = "",
    val priceLow: Long? = null,
    val priceHigh: Long? = null,
) {
    /** What the plant is called everywhere: its species, or [name] when there is none. */
    val title: String
        get() = species.trim().ifBlank { name.trim() }

    val isValid: Boolean
        get() = title.isNotBlank() && title.length <= MAX_SPECIES &&
            listOfNotNull(priceLow, priceHigh).all { it in 0..MAX_PRICE }

    companion object {
        const val MAX_SPECIES = 60
        const val MAX_NOTE = 300

        /** Rp 999.999.999 — anything above is a typo. */
        const val MAX_PRICE = 999_999_999L
    }
}

object Dex {
    /** After the highest ever given, so a deleted number is never handed out again. */
    fun nextNumber(existing: List<Int>): Int = (existing.maxOrNull() ?: 0) + 1

    /** The collection grid: a plant up for sale sits under Sales instead. */
    fun grid(entries: List<DexEntry>): List<DexEntry> = entries.filter { it.inGrid }

    /** Plants that died, for the bottom of the collection: the latest death first. */
    fun gone(entries: List<DexEntry>): List<DexEntry> =
        entries.filter { it.died && it.soldOn == null }.sortedWith(compareByDescending<DexEntry> { it.diedOn }.thenByDescending { it.number })

    const val MAX_DIED_NOTE = 120

    /** Only the starred ones when [on], else all of them. */
    fun starred(entries: List<DexEntry>, on: Boolean): List<DexEntry> = if (on) entries.filter { it.starred } else entries

    fun gotIt(entry: DexEntry, today: LocalDate): DexEntry = entry.copy(owned = true, acquired = today)

    /** "Rp 150.000", or "Rp 150.000 – 250.000" for a range; null when no price was noted. */
    fun price(low: Long?, high: Long?): String? {
        val values = listOfNotNull(low, high).distinct().sorted()
        if (values.isEmpty()) return null
        return "Rp " + values.joinToString(" – ") { Money.rupiah(it).removePrefix("Rp ") }
    }
}
