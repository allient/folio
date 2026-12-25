package com.allient.folio

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide

/** The chosen [PageFit], kept for every notebook until it is tapped again. */
internal class PageFitChoice(private val preferences: SharedPreferences) {
    var fit by mutableStateOf(preferences.getString(KEY, null) ?: PageFit.USUAL)
        private set

    /** Chooses [next], or goes back to the usual size when it already is the choice. */
    fun toggle(next: String) {
        fit = if (next == fit) PageFit.USUAL else next
        preferences.edit().apply { if (fit == PageFit.USUAL) remove(KEY) else putString(KEY, fit) }.apply()
    }

    companion object { const val KEY = "page-fit" }
}

/** The page's shape (height / width) and width in pixels full screen in portrait, as [save] recorded them. */
internal object FullPageShape {
    private const val ASPECT = "full-page-aspect"
    private const val WIDTH = "full-page-width"

    fun save(preferences: SharedPreferences, width: Int, height: Int) =
        preferences.edit().putFloat(ASPECT, height.toFloat() / width).putInt(WIDTH, width).apply()

    fun read(preferences: SharedPreferences, context: Context): Pair<Float, Int>? {
        val aspect = preferences.getFloat(ASPECT, 0f)
        if (aspect > 0f) return aspect to preferences.getInt(WIDTH, 0)
        // Saved up to 1.0.58, where a notebook beside a book could save its pane's shape instead (Galaxy Tab A8 report).
        val oldAspect = preferences.getFloat("page-aspect-portrait", 0f)
        val oldWidth = preferences.getInt("page-width-portrait", 0)
        val (short, long) = context.displaySides()
        return if (PageFit.plausible(oldAspect, oldWidth, short, long)) oldAspect to oldWidth else null
    }
}

/**
 * Scroll layout: moves the document to [target], the zoom of the chosen fit, when the window or the choice changes, but
 * only while it is still at the fit before, so a zoom the person set is kept. Null before the first layout.
 */
@Composable
internal fun FollowPageFit(target: Float?, zoom: () -> Float, apply: (Float) -> Unit) {
    var last by androidx.compose.runtime.saveable.rememberSaveable { mutableFloatStateOf(1f) }
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        if (target != last && kotlin.math.abs(zoom() - last) < .001f) apply(target)
        last = target
    }
}

/** The Fit part of the Zoom panel: the choice in use is marked and a second tap lets it go. */
@Composable
internal fun PageFitRows(fit: String, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        listOf(
            Triple(PageFit.SCREEN, R.string.editor_fit_screen, InkIcon.Expand),
            Triple(PageFit.WIDTH, R.string.editor_fit_width, InkIcon.FitWidth),
            Triple(PageFit.HEIGHT, R.string.editor_fit_height, InkIcon.Expand),
        ).forEach { (id, label, icon) ->
            val chosen = fit == id
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("page-fit-$id").semantics { selected = chosen }
                .clickable(role = Role.Button) { onPick(id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                InkSymbol(icon, color = if (chosen) FolioColors.SageStrong else ChromeInk)
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(stringResource(label), fontSize = 14.sp, color = ChromeInk, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                    if (chosen) Text(stringResource(R.string.editor_fit_chosen), Modifier.padding(top = 3.dp), fontSize = 11.sp, color = ChromeMuted)
                }
                if (chosen) LucideGlyph(Lucide.Check, Modifier.size(20.dp), FolioColors.SageStrong)
            }
        }
    }
}
