package dev.zakyymuh.timebox.core.cut

/**
 * Undo steps for an edit: each step is the whole edit as it was before one change. A run of
 * changes with the same non-null key (typing in one text, one drag) is a single step until
 * [endSession]. Steps past [limit] fall off the old end.
 */
class History<T>(private val limit: Int = 50) {
    private val steps = ArrayDeque<T>()
    private var openKey: String? = null

    val canUndo: Boolean get() = steps.isNotEmpty()
    val size: Int get() = steps.size

    /** The edit went from [before] to [after]. Nothing is recorded when nothing changed. */
    fun changed(before: T, after: T, key: String? = null) {
        if (before == after) return
        if (key != null && key == openKey) return
        steps.addLast(before)
        if (steps.size > limit) steps.removeFirst()
        openKey = key
    }

    /** The current run of changes is over (finger lifted, sheet closed). */
    fun endSession() {
        openKey = null
    }

    /** The edit as it was before the last step, or null when there is nothing to undo. */
    fun undo(): T? {
        openKey = null
        return steps.removeLastOrNull()
    }

    /** The last step's change was taken back some other way (an empty text box dropped): forget it. */
    fun forgetIfBackTo(current: T) {
        if (steps.lastOrNull() == current) steps.removeLast()
        openKey = null
    }

    fun clear() {
        steps.clear()
        openKey = null
    }
}
