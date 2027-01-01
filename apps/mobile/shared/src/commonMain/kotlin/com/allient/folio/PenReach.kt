package com.allient.folio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** How much farther than a finger a pen may slide and still be a tap: its hard tip slips on the glass. */
private const val PEN_SLOP = 2.25f

/** The device's own measures, with more room for a tap while a pen made the last touch. */
private class PenViewConfiguration(private val device: ViewConfiguration) : ViewConfiguration by device {
    var pen = false
    override val touchSlop: Float get() = if (pen) device.touchSlop * PEN_SLOP else device.touchSlop
}

/**
 * Makes every button in [content] easy to hit with a pen. A tap whose tip slid 8 dp was taken for the start of a scroll, so in
 * a panel that scrolls the colours, the pens and the settings needed several tries. Each window has measures of its own, so
 * this goes inside every dialog and menu too: [FolioTheme], [FolioDialogSurface] and [DropdownMenu] have it.
 */
@Composable
fun PenReach(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val device = LocalViewConfiguration.current
    val reach = remember(device) { PenViewConfiguration(device) }
    Box(modifier.pointerInput(reach) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach {
                if (it.pressed && !it.previousPressed) reach.pen = it.type == PointerType.Stylus || it.type == PointerType.Eraser
            }
        }
    }, propagateMinConstraints = true) { CompositionLocalProvider(LocalViewConfiguration provides reach, content = content) }
}

/**
 * Material's menu for a pen as well as a finger ([PenReach], [penPressureFilter]). Code in this package gets it instead of
 * Material's; elsewhere import this one. Never use Material's own: it scrolls by itself, out of reach of [PenReach].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DropdownMenu(
    expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, scrollState: ScrollState = rememberScrollState(),
    shape: Shape = MenuDefaults.shape, containerColor: Color = MenuDefaults.containerColor, border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) = DropdownMenuPopup(expanded, onDismissRequest) {
    Surface(shape = shape, color = containerColor, shadowElevation = MenuDefaults.ShadowElevation, border = border) {
        PenReach(Modifier.penPressureFilter()) { Column(modifier.padding(vertical = 8.dp).then(NoHeightAsked).verticalScroll(scrollState), content = content) }
    }
}

/** Material finds a menu's width by asking for its height first, which a list inside cannot tell. The answer changes nothing, so the list is not asked. */
private object NoHeightAsked : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placed = measurable.measure(constraints)
        return layout(placed.width, placed.height) { placed.place(0, 0) }
    }
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = 0
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = 0
}
