package com.allient.folio

/**
 * What the New note sheet starts with: the last paper colour ("white", "beige", "dark" or "#RRGGBB"), size and orientation, and the
 * saved custom colours ([recents], newest first, shared by the New note sheet, the canvas sheet and the Templates dialog). A custom
 * colour can have a [names] entry (up to [MAX_NAME] characters; without one its label is the hex). Unnamed colours are recents: at
 * most [MAX_RECENTS], pushed out by newer ones. A named colour is pinned until it is deleted, and together they never pass
 * [MAX_SAVED]. A first run is today's defaults: white, A4, vertical. It is kept as one short text ([encode]) in the app's
 * preferences; nothing of it is in a note, and deleting or renaming a colour never changes a note that uses it.
 */
data class NewNoteMemory(
    val colour: String = "white", val sizeId: String = NewNotePage.DEFAULT_SIZE, val landscape: Boolean = false,
    val recents: List<String> = emptyList(), val names: Map<String, String> = emptyMap(),
) {
    /** Every saved colour as the menus list it: the named ones first, then the recents, each in its own newest-first order. */
    val saved: List<String> get() = recents.filter { it in names } + recents.filter { it !in names }

    /** The paper a new notebook starts with. In the dark theme an untouched choice is Folio's ink-green paper, in the light one white. */
    fun startColour(dark: Boolean): String = when {
        dark && colour == "white" -> THEME_DARK
        // Versions up to 1.0.62 kept the dark theme's own start as if it had been picked, and every later notebook was dark.
        !dark && colour == THEME_DARK -> "white"
        else -> colour
    }

    /** After a notebook on [chosen] paper was made. The dark theme's own start is not a choice, so it is not kept. */
    fun afterNew(chosen: String, sizeId: String, landscape: Boolean, dark: Boolean): NewNoteMemory {
        val next = copy(sizeId = sizeId, landscape = landscape)
        return if (dark && chosen.equals(THEME_DARK, ignoreCase = true)) next.copy(colour = "white") else next.copy(colour = chosen).withRecent(chosen)
    }

    /** What [hex] is called: its name, else the hex itself. */
    fun nameOf(hex: String): String = names[PagePaper.stored(hex)] ?: hex

    /** The memory with [hex] first among the recents (a named colour keeps its name). Presets and non-hex values are ignored. */
    fun withRecent(hex: String): NewNoteMemory {
        val colour = PagePaper.stored(hex)
        if (!isCustom(colour)) return this
        return copy(recents = trim(listOf(colour) + recents.filter { it != colour }, names))
    }

    /** The memory with [hex] called [name] (trimmed, one line, at most [MAX_NAME] characters; blank goes back to the hex). A colour not saved yet is saved. */
    fun rename(hex: String, name: String): NewNoteMemory {
        val colour = PagePaper.stored(hex)
        if (!isCustom(colour)) return this
        val clean = name.replace('\n', ' ').replace('\r', ' ').trim().take(MAX_NAME).trim()
        if (clean.isEmpty()) return if (colour in names) copy(names = names - colour) else this
        if (colour !in names && names.size >= MAX_SAVED) return this
        val newNames = names + (colour to clean)
        return copy(recents = trim(if (colour in recents) recents else listOf(colour) + recents, newNames), names = newNames)
    }

    /** The memory without [hex] in the list; nothing else changes (not the current colour, and no note). */
    fun delete(hex: String): NewNoteMemory {
        val colour = PagePaper.stored(hex)
        return if (colour in recents || colour in names) copy(recents = recents - colour, names = names - colour) else this
    }

    companion object {
        /** The paper of a new notebook in the dark theme when nothing was picked: a custom colour, so no format change. */
        const val THEME_DARK = "#1E2B28"
        const val MAX_RECENTS = 8
        const val MAX_SAVED = 12
        const val MAX_NAME = 24

        private fun isCustom(colour: String) = PagePaper.isHex(colour) && PagePaper.presets.none { it.id == colour }

        /** Keeps every named colour and as many unnamed ones as [MAX_RECENTS] and [MAX_SAVED] leave room for, in order. */
        private fun trim(list: List<String>, names: Map<String, String>): List<String> {
            var room = (MAX_SAVED - names.size).coerceIn(0, MAX_RECENTS)
            return list.filter { hex -> if (hex in names) true else if (room > 0) { room--; true } else false }
        }

        /** [recents] with [hex] first. Presets and anything that is not a "#RRGGBB" are not kept as recents; a colour already there moves up. */
        fun pushRecent(recents: List<String>, hex: String): List<String> {
            val colour = PagePaper.stored(hex)
            if (!isCustom(colour)) return recents
            return (listOf(colour) + recents.filter { it != colour }).take(MAX_RECENTS)
        }

        private val escapes = listOf("%" to "%25", ";" to "%3B", "," to "%2C", ":" to "%3A", "=" to "%3D")
        private fun escape(text: String) = escapes.fold(text) { t, (from, to) -> t.replace(from, to) }
        private fun unescape(text: String) = escapes.asReversed().fold(text) { t, (from, to) -> t.replace(to, from) }

        fun encode(memory: NewNoteMemory): String {
            val names = memory.names.entries.joinToString(",") { (hex, name) -> "$hex:${escape(name)}" }
            return "colour=${memory.colour};size=${memory.sizeId};landscape=${memory.landscape};recents=${memory.recents.joinToString(",")}" + if (names.isEmpty()) "" else ";names=$names"
        }

        /** Reads [encode]'s text (or the older one with no names); whatever is not a known colour, size or yes/no falls back to the default. */
        fun decode(text: String): NewNoteMemory {
            val fields = text.split(';').mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            val colour = fields["colour"].orEmpty().let { c -> if (c == "white" || c == "beige" || c == "dark" || PagePaper.isHex(c)) PagePaper.stored(c).ifEmpty { "white" } else "white" }
            val size = fields["size"]?.takeIf { id -> NewNotePage.sizes.any { it.id == id } } ?: NewNotePage.DEFAULT_SIZE
            val listed = fields["recents"].orEmpty().split(',').fold(emptyList<String>()) { list, hex -> list + (if (PagePaper.isHex(hex)) listOf(PagePaper.stored(hex)) else emptyList()) }
                .distinct().filter { isCustom(it) }.take(MAX_SAVED)
            val names = fields["names"].orEmpty().split(',').mapNotNull { pair ->
                val parts = pair.split(':', limit = 2)
                if (parts.size != 2 || !PagePaper.isHex(parts[0])) return@mapNotNull null
                val hex = PagePaper.stored(parts[0])
                val name = unescape(parts[1]).replace('\n', ' ').trim().take(MAX_NAME).trim()
                if (hex in listed && name.isNotEmpty()) hex to name else null
            }.toMap()
            return NewNoteMemory(colour, size, fields["landscape"] == "true", trim(listed, names), names)
        }
    }
}
