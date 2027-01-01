package com.allient.folio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The filled twins of the [FolioIcons] that stand for a tab, shown while it is the chosen one. Drawn with a tint, as Material's icons. */
internal object FolioFilledIcons {
    /** Never seen: the tint takes its place. */
    private val mask = SolidColor(Color.Black)

    val Library: ImageVector by lazy { icon("library-filled") {
        solid("M4.2 5.2h2.4v13.6H4.2zM9.4 5.2h2.4v13.6H9.4zM14.1 6l2.3-.6l3.4 13l-2.3 .6z", 1.8f)
    } }
    val Flashcards: ImageVector by lazy { icon("flashcards-filled") {
        // The front card with the dot left open, and the edges of the two behind it.
        solid("M4.5 8.6H17A2.4 2.4 0 0 1 19.4 11v7.5A2.4 2.4 0 0 1 17 20.9H4.5A2.4 2.4 0 0 1 2.1 18.5V11A2.4 2.4 0 0 1 4.5 8.6M12.65 14.75a1.9 1.9 0 1 0-3.8 0a1.9 1.9 0 1 0 3.8 0")
        line("M6.5 5.9h13A1.9 1.9 0 0 1 21.4 7.8V15.5M9 3h9", 1.9f)
    } }
    val Calendar: ImageVector by lazy { icon("calendar-filled") {
        // The page under its rings, with a gap below the head and the day left open.
        solid("M5.5 4.6h13A2.4 2.4 0 0 1 20.9 7v2.1H3.1V7A2.4 2.4 0 0 1 5.5 4.6M3.1 10.9h17.8v7.6a2.4 2.4 0 0 1-2.4 2.4h-13a2.4 2.4 0 0 1-2.4-2.4zM17.7 15.6a1.9 1.9 0 1 0-3.8 0a1.9 1.9 0 1 0 3.8 0")
        line("M8.5 3.4v1.6M15.5 3.4v1.6", 1.9f)
    } }
    val Favorite: ImageVector by lazy { icon("favorite-filled") {
        solid("M12 3.5l2.6 5.4l5.9.8l-4.3 4.1l1 5.9L12 16.9l-5.2 2.8l1-5.9L3.5 9.7l5.9-.8z", 1.6f)
    } }
    val Settings: ImageVector by lazy { icon("settings-filled") {
        line("M4 7h8M18 7h2M4 17h2M11.5 17H20", 2.4f)
        solid("M18.6 7a3.3 3.3 0 1 1-6.6 0a3.3 3.3 0 1 1 6.6 0M11.8 17a3.3 3.3 0 1 1-6.6 0a3.3 3.3 0 1 1 6.6 0")
    } }

    val Backup: ImageVector by lazy { icon("backup-filled") {
        // The shield with its mark left open.
        solid("M12 3.5l7.5 2.5v5.5c0 4.5-3 7.5-7.5 9c-4.5-1.5-7.5-4.5-7.5-9V6zM9.44 11.56L11.04 13.16L12.91 10.92L14.29 12.08L11.16 15.84L8.16 12.84zM16.6 9.2a1.4 1.4 0 1 0-2.8 0a1.4 1.4 0 1 0 2.8 0")
    } }

    private fun icon(name: String, draw: ImageVector.Builder.() -> Unit) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(draw).build()
    private fun ImageVector.Builder.solid(path: String, rounding: Float = 0f, alpha: Float = 1f) {
        addPath(PathParser().parsePathString(path).toNodes(), PathFillType.EvenOdd, fill = mask, fillAlpha = alpha,
            stroke = if (rounding > 0f) mask else null, strokeLineWidth = rounding, strokeLineJoin = StrokeJoin.Round)
    }
    private fun ImageVector.Builder.line(path: String, width: Float) {
        addPath(PathParser().parsePathString(path).toNodes(), stroke = mask, strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }
}
