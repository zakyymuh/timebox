package dev.zakyymuh.timebox.core.collection

/**
 * The words under a share image, set like a museum label: the plant's [title] (the binomial,
 * [italic], or a cross's own name), its [cultivar] in quotes if it has one, and a [curator]
 * line taken from the owner's note.
 */
data class ShareLabel(val title: String, val italic: Boolean, val cultivar: String?, val curator: String?) {
    companion object {
        /** The longest curator line, in characters, before it is cut at a word. */
        const val MAX_CURATOR = 120

        fun of(name: String, species: String, note: String): ShareLabel {
            val sp = species.trim()
            val curator = curatorLine(note)
            if (sp.isBlank()) return ShareLabel(name.trim(), italic = false, cultivar = null, curator = curator)
            val quote = sp.indexOfFirst { it == '\'' || it == '"' || it == '‘' || it == '“' }
            if (quote <= 0) return ShareLabel(sp, italic = true, cultivar = null, curator = curator)
            return ShareLabel(sp.substring(0, quote).trim(), italic = true, cultivar = sp.substring(quote).trim(), curator = curator)
        }

        /** The note's first sentence (or first line), cut at a word with "…" past [MAX_CURATOR]; null when blank. */
        fun curatorLine(note: String): String? {
            val first = note.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return null
            val end = Regex("""[.!?](\s|$)""").find(first)?.let { it.range.first + 1 } ?: first.length
            val sentence = first.substring(0, end).trim()
            if (sentence.length <= MAX_CURATOR) return sentence
            val cut = sentence.substring(0, MAX_CURATOR).substringBeforeLast(' ').trimEnd(',', ';', ':', ' ')
            return "$cut…"
        }
    }
}
