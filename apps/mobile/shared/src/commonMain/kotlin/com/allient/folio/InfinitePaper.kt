package com.allient.folio

/** Paper settings of an infinite canvas, stored in the page template as `inf-<pattern>:<color>:<spacing>`. */
data class InfinitePaper(
    val pattern: String = "dots", val color: String = "white", val spacing: Int = 3,
    /**
     * The endless page: as wide as a page and growing downward only, instead of a canvas that grows every way. It is part of
     * the paper's own text, so nothing else is stored: a version that does not know it reads the first three parts and shows
     * the same note as an ordinary infinite canvas.
     */
    val fixedWidth: Boolean = false,
) {
    val template: String get() = "inf-$pattern:$color:$spacing" + if (fixedWidth) ":$FIXED_WIDTH" else ""
    val background: Int get() = colorArgb(color)
    val dark: Boolean get() = PagePaper.dark(color)
    /** Grid gap as a fraction of canvas width. Spacing 1..8. */
    val gapFraction: Float get() = (.012f + .006f * spacing.coerceIn(1, 8)) * when (pattern) { "graph" -> .6f; "grid" -> 1.5f; else -> 1f }

    companion object {
        private const val FIXED_WIDTH = "page"
        /** True for the paper of an endless page. */
        fun fixedWidth(template: String): Boolean = parse(template)?.fixedWidth == true
        // English names are fallbacks; the UI shows infinitePaperPatternName / infinitePaperColorName.
        val patterns = listOf("blank" to "Blank paper", "graph" to "Graph paper", "grid" to "Wide grid paper", "lines" to "Line paper", "dots" to "Dot paper", "sheet" to "Sheet")
        val colors = listOf("white" to "White", "beige" to "Beige", "dark" to "Dark gray")
        fun colorArgb(id: String): Int = when {
            id == "beige" -> 0xFFFFF4E0.toInt(); id == "dark" -> 0xFF4A4A4A.toInt()
            PagePaper.isHex(id) -> 0xFF000000.toInt() or id.drop(1).toInt(16)
            else -> 0xFFFFFFFF.toInt()
        }
        fun parse(template: String): InfinitePaper? {
            if (!template.startsWith("inf-")) return null
            val parts = template.removePrefix("inf-").split(':')
            val pattern = parts[0].let { p -> if (patterns.any { it.first == p }) p else if (p == "cross") "dots" else "dots" }
            return InfinitePaper(pattern, parts.getOrNull(1)?.takeIf { c -> colors.any { it.first == c } || PagePaper.isHex(c) }?.let { if (PagePaper.isHex(it)) it.uppercase() else it } ?: "white", parts.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 8) ?: 3, parts.getOrNull(3) == FIXED_WIDTH)
        }
    }
}
