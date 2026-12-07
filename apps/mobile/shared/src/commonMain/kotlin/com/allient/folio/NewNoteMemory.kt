package com.allient.folio

/**
 * What the New note sheet starts with: the last paper colour ("white", "beige", "dark" or "#RRGGBB"), size and orientation, and the
 * custom colours picked lately (up to [MAX_RECENTS], newest first, also offered by the Templates dialog). A first run is today's
 * defaults: white, A4, vertical. It is kept as one short text ([encode]) in the app's preferences; nothing of it is in a note.
 */
data class NewNoteMemory(val colour: String = "white", val sizeId: String = NewNotePage.DEFAULT_SIZE, val landscape: Boolean = false, val recents: List<String> = emptyList()) {
    companion object {
        const val MAX_RECENTS = 8

        /** [recents] with [hex] first. Presets and anything that is not a "#RRGGBB" are not kept as recents; a colour already there moves up. */
        fun pushRecent(recents: List<String>, hex: String): List<String> {
            val colour = PagePaper.stored(hex)
            if (!PagePaper.isHex(colour) || PagePaper.presets.any { it.id == colour }) return recents
            return (listOf(colour) + recents.filter { it != colour }).take(MAX_RECENTS)
        }

        fun encode(memory: NewNoteMemory): String =
            "colour=${memory.colour};size=${memory.sizeId};landscape=${memory.landscape};recents=${memory.recents.joinToString(",")}"

        /** Reads [encode]'s text; whatever is not a known colour, size or yes/no falls back to the default. */
        fun decode(text: String): NewNoteMemory {
            val fields = text.split(';').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            val colour = fields["colour"].orEmpty().let { c -> if (c == "white" || c == "beige" || c == "dark" || PagePaper.isHex(c)) PagePaper.stored(c).ifEmpty { "white" } else "white" }
            val size = fields["size"]?.takeIf { id -> NewNotePage.sizes.any { it.id == id } } ?: NewNotePage.DEFAULT_SIZE
            val recents = fields["recents"].orEmpty().split(',').fold(emptyList<String>()) { list, hex -> list + (if (PagePaper.isHex(hex)) listOf(PagePaper.stored(hex)) else emptyList()) }
                .distinct().filter { hex -> PagePaper.presets.none { it.id == hex } }.take(MAX_RECENTS)
            return NewNoteMemory(colour, size, fields["landscape"] == "true", recents)
        }
    }
}
