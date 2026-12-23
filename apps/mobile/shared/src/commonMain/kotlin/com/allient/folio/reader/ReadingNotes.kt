package com.allient.folio.reader

/** The marks and notes of a book as Markdown, for **Export notes**. */
fun readingNotes(title: String, annotations: List<ReaderAnnotation>): String = buildString {
    append("# $title\n\n")
    annotations.forEach { a ->
        append("## ${a.kind.name.lowercase().replaceFirstChar { it.uppercase() }}\n\n")
        if (a.quote.isNotBlank()) append(a.quote.lineSequence().joinToString("\n") { "> $it" } + "\n\n")
        if (a.note.isNotBlank()) append(a.note + "\n\n")
    }
}
