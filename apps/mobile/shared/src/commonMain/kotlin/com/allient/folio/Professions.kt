package com.allient.folio

/**
 * What a person studies or does, chosen once on the library ("What do you use Folio for?") or in Preferences. It only
 * changes order: that field's template shelf comes first after Recommended, its templates lead Recommended, and its
 * stamps and symbols open first. Everyone still sees everything. Ids are English and stored in `home-preferences`.
 */
object Professions {
    /** Not asked yet: the library shows the question. */
    const val UNSET = ""
    /** Asked and skipped, or "Something else": nothing is reordered. */
    const val GENERAL = "general"

    class Profession(
        val id: String,
        /** The template shelf (NotebookTemplateCatalog category) that comes first. */
        val shelf: String,
        /** Templates put at the front of Recommended. */
        val templates: List<String>,
        /** Stamp groups (Stamps.groups) opened first, in order. */
        val stamps: List<String>,
        /** Symbol sets (SymbolSets) opened first, in order. */
        val symbols: List<String>,
    )

    val all: List<Profession> = listOf(
        Profession("student", "Learn", listOf("cornell", "lecture", "revision", "math-grid"), listOf(Stamps.SCIENCE, Stamps.FLOWCHART), listOf(SymbolSets.MATH, SymbolSets.ARROWS)),
        Profession("medical", "Medical", listOf("soap", "history-physical", "lab-fishbones", "ecg"), listOf(Stamps.MEDICAL, Stamps.SCIENCE), listOf(SymbolSets.CLINICAL, SymbolSets.MATH)),
        Profession("design", "Design", listOf("wireframe-phone", "crazy-8s", "user-flow", "journey-map"), listOf(Stamps.INTERFACE, Stamps.FLOWCHART), listOf(SymbolSets.DESIGN, SymbolSets.ARROWS)),
        Profession("software", "Code", listOf("system-design", "database-tables", "api-sheet", "bug-report"), listOf(Stamps.FLOWCHART, Stamps.SOFTWARE, Stamps.INTERFACE), listOf(SymbolSets.CODE, SymbolSets.MATH)),
        Profession("architecture", "Architecture", listOf("scale-grid", "title-block", "perspective-two", "isometric"), listOf(Stamps.ARCHITECTURE), listOf(SymbolSets.ARCHITECTURE, SymbolSets.MATH)),
        Profession("engineering", "Science", listOf("engineering-paper", "graph", "log-graph", "isometric"), listOf(Stamps.CIRCUITS, Stamps.SCIENCE), listOf(SymbolSets.ELECTRICAL, SymbolSets.MATH)),
        Profession("science", "Science", listOf("coordinate-plane", "graph", "lab", "polar-graph"), listOf(Stamps.SCIENCE), listOf(SymbolSets.MATH, SymbolSets.ARROWS)),
        Profession("teaching", "Teaching", listOf("lesson-plan", "seating-chart", "grading-grid", "class-schedule"), listOf(Stamps.TEACHING), listOf(SymbolSets.MATH, SymbolSets.ARROWS)),
        Profession("business", "Work", listOf("meeting-minutes", "action-items", "case-notes", "client-intake"), listOf(Stamps.FLOWCHART), listOf(SymbolSets.ARROWS)),
        Profession("music", "Music", listOf("music", "guitar-tab", "chord-boxes", "drum-staff"), listOf(Stamps.MUSIC), listOf(SymbolSets.MUSIC)),
    )

    val ids: List<String> = all.map { it.id } + GENERAL

    fun byId(id: String): Profession? = all.firstOrNull { it.id == id }

    /**
     * The side-bar tools a new install starts with: a short core, then what that field reaches for. Everything else
     * is under More. Ids are the editor's English tool ids; a bar the person already has is never changed.
     */
    fun toolbar(profession: String): List<String> = listOf("Template", "Shapes", "Lasso", "Beautify", "Text", "Insert", "Zoom", "Pages", "Share") + when (profession) {
        "student" -> listOf("Study", "Ruler")
        "medical" -> listOf("Study", "Stamps")
        "design" -> listOf("Stamps", "Sticky")
        "software" -> listOf("Stamps", "Layers")
        "architecture" -> listOf("Stamps", "Ruler", "Layers")
        "engineering", "science" -> listOf("Stamps", "Ruler")
        "teaching" -> listOf("Stamps", "Laser")
        "business" -> listOf("Sticky", "Table")
        "music" -> listOf("Stamps", "Layers")
        else -> listOf("Layers", "Stickers")
    }

    /** A stored value that is not a known id reads as not asked. */
    fun stored(id: String?): String = id?.takeIf { it in ids } ?: UNSET

    /** [tabs] with the profession's shelf moved to just after Recommended (or to the front when there is none). */
    fun shelves(tabs: List<String>, profession: String): List<String> {
        val shelf = byId(profession)?.shelf ?: return tabs
        if (shelf !in tabs) return tabs
        val rest = tabs - shelf
        val at = rest.indexOf("Recommended").let { if (it < 0) 0 else it + 1 }
        return rest.take(at) + shelf + rest.drop(at)
    }

    /** Recommended template ids: the profession's own first, then [base], without repeats and without ids [known] lacks. */
    fun recommended(base: List<String>, profession: String, known: (String) -> Boolean): List<String> =
        ((byId(profession)?.templates.orEmpty()) + base).distinct().filter(known)

    /** [order] with the profession's preferred entries first, in its order. */
    fun first(order: List<String>, preferred: List<String>): List<String> = preferred.filter { it in order } + order.filter { it !in preferred }

    fun stampGroups(profession: String): List<String> = first(Stamps.groups, byId(profession)?.stamps.orEmpty())

    fun symbolSets(profession: String): List<String> = first(SymbolSets.ids, byId(profession)?.symbols.orEmpty())
}

/**
 * One-tap symbols for the text box editor, in sets by field. A set lists what notes in that field use; the host hides any
 * symbol its font cannot draw. Ids are English.
 */
object SymbolSets {
    const val ARROWS = "arrows"
    const val CLINICAL = "clinical"
    const val MATH = "math"
    const val CODE = "code"
    const val DESIGN = "design"
    const val ARCHITECTURE = "architecture"
    const val ELECTRICAL = "electrical"
    const val MUSIC = "music"

    val ids: List<String> = listOf(ARROWS, CLINICAL, MATH, CODE, DESIGN, ARCHITECTURE, ELECTRICAL, MUSIC)

    fun symbols(id: String): List<String> = when (id) {
        ARROWS -> listOf("→", "←", "↑", "↓", "↔", "↕", "⇒", "⇐", "⇔", "↗", "↘", "↻", "↺", "•", "◦", "★", "☆", "✓", "✗", "※", "§", "¶", "†", "…", "—", "№", "©", "®", "™")
        CLINICAL -> ClinicalSymbols.all
        MATH -> listOf("+", "−", "×", "÷", "±", "=", "≠", "≈", "≡", "<", ">", "≤", "≥", "∞", "√", "∛", "∑", "∏", "∫", "∮", "∂", "∇", "Δ", "π", "θ", "α", "β", "γ", "λ", "μ", "σ", "φ", "ω", "Ω",
            "∈", "∉", "⊂", "⊆", "∪", "∩", "∅", "∀", "∃", "¬", "∧", "∨", "⇒", "⇔", "∴", "∵", "°", "′", "″", "²", "³", "ⁿ", "½", "⅓", "¼", "‰", "⇌", "→")
        CODE -> listOf("→", "⇒", "=>", "->", "==", "===", "!=", "&&", "||", "!", "::", "{ }", "[ ]", "( )", "< >", "≠", "≡", "≤", "≥", "λ", "∀", "∃", "∅",
            "O(1)", "O(n)", "O(log n)", "O(n²)", "#", "@", "~", "|", "⌘", "⌥", "⇧", "⌃", "⏎", "⌫", "⇥", "✓", "✕")
        DESIGN -> listOf("→", "⇄", "↻", "↗", "‹", "›", "«", "»", "☰", "⋯", "⋮", "✓", "✕", "★", "♥", "●", "○", "■", "□", "▲", "△", "◆", "◇", "⌘", "⌥", "⇧", "px", "dp", "pt", "%")
        ARCHITECTURE -> listOf("⌀", "°", "±", "′", "″", "∠", "⊥", "∥", "≈", "×", "m²", "m³", "mm", "cm", "m", "‰", "%", "↑", "↓", "→", "△", "⊕", "⌖", "½", "¼", "¾")
        ELECTRICAL -> listOf("Ω", "kΩ", "MΩ", "µ", "µF", "nF", "pF", "mA", "kV", "Hz", "W", "∑", "√", "∞", "±", "≈", "∿", "⏚", "⎓", "φ", "θ", "π", "ω", "Δ", "∠", "°", "→", "⇄", "²", "³", "×10")
        MUSIC -> listOf("♩", "♪", "♫", "♬", "♭", "♮", "♯", "𝄞", "𝄢", "𝄡", "𝄐", "𝄋", "𝄌", "𝄆", "𝄇", "𝄀", "𝄁", "𝄂", "𝆏", "𝆑", "𝆒", "𝆓", ">", "^", "·", "—")
        else -> emptyList()
    }
}
