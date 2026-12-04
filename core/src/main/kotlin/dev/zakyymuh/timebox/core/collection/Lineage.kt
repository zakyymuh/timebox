package dev.zakyymuh.timebox.core.collection

/**
 * Where a collection plant came from: repotted out of one plant ([fatherId] and
 * [fatherName] null), or grown from a cross of two. The names are kept as they were, so the
 * line still reads after a parent leaves the collection (its id then turns null).
 */
data class DexOrigin(
    val motherId: Long?,
    val fatherId: Long?,
    val motherName: String,
    val fatherName: String?,
    val crossId: Long?,
) {
    val label: String
        get() = fatherName?.let { Breeding.name(motherName, it) } ?: motherName
}

object Lineage {
    /** The most plants one repot or one sowing adds at once. */
    const val MAX_COUNT = 50

    fun count(n: Int): Int = n.coerceIn(1, MAX_COUNT)

    /**
     * "[base] #1" onward, counting on after the highest "[base] #n" already [taken], so a
     * second repot never repeats a name. [base] is cut so each name fits [DexForm.MAX_NAME].
     */
    fun names(base: String, count: Int, taken: List<String>): List<String> {
        val whole = base.trim()
        // Earlier children may carry the base cut to fit, so any cut this function makes counts.
        val bases = (listOf(whole) + (1..6).map { cut(whole, it) }).toSet()
        val start = (taken.mapNotNull { numberIn(it, bases) }.maxOrNull() ?: 0) + 1
        val numbers = start until start + count(count)
        val cut = cut(whole, numbers.last.toString().length)
        return numbers.map { "$cut #$it" }
    }

    /** [base] cut so " #" and a number of [digits] still fit [DexForm.MAX_NAME]. */
    private fun cut(base: String, digits: Int): String = base.take(DexForm.MAX_NAME - 2 - digits).trim()

    private fun numberIn(name: String, bases: Set<String>): Int? {
        val mark = name.lastIndexOf(" #")
        if (mark < 0 || name.substring(0, mark) !in bases) return null
        return name.substring(mark + 2).toIntOrNull()
    }
}
