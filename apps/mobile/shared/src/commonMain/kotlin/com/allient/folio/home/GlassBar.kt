package com.allient.folio.home

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.allient.folio.FolioColors
import kotlin.math.roundToInt

/**
 * What lies under a sheet of glass of [size] as the glass shows it: blurred, and bent at the round edge ([bend] pixels deep).
 * Null where the device can't do it while a page scrolls; the glass is then a plain colour.
 */
internal expect fun glassEffect(size: IntSize, blur: Float, bend: Float): RenderEffect?

/** What the glass lies over: the page draws itself through [layer], so the glass can show the same picture again without composing or measuring anything. */
internal class GlassGround(val layer: GraphicsLayer) { var at: LayoutCoordinates? = null }

@Composable
internal fun rememberGlassGround(): GlassGround { val layer = rememberGraphicsLayer(); return remember(layer) { GlassGround(layer) } }

/** The page under the glass. While the glass is away ([on] is false) the page is drawn as if there were none. */
internal fun Modifier.glassGround(ground: GlassGround, on: () -> Boolean) = onPlaced { ground.at = it }.drawWithContent {
    if (on()) { ground.layer.record { this@drawWithContent.drawContent() }; drawLayer(ground.layer) } else drawContent()
}

internal val GlassHeight = 64.dp
/** How far the glass stands from the edge of the screen. */
internal val GlassGap = 12.dp

/**
 * The tabs on a rounded piece of glass that floats over the page, after Apple's Liquid Glass (issue #61). Only the
 * glass's own few pixels are blurred, by the graphics chip, and nothing of it while the bar is [away] (0 in sight, 1 gone),
 * which it is as soon as the page is scrolled down. Without a [ground] it is a plain pill.
 */
@Composable
internal fun GlassBar(tabs: List<HomeTab>, current: HomeTab, onSelect: (HomeTab) -> Unit, ground: GlassGround?, away: () -> Float, moved: () -> Int, modifier: Modifier = Modifier) {
    val style = LocalHomeStyle.current
    val density = LocalDensity.current
    val dark = FolioColors.dark
    val under = HomeBackground
    val tint = FolioColors.Surface
    val glass = rememberGraphicsLayer()
    val seen = remember { object { var at: LayoutCoordinates? = null; var size = IntSize.Zero; var effect: RenderEffect? = null } }
    val place by animateFloatAsState(tabs.indexOf(current).coerceAtLeast(0).toFloat(), spring(.8f, Spring.StiffnessMediumLow), label = "glass-place")
    Box(modifier.fillMaxWidth().height(GlassHeight + GlassGap * 2), contentAlignment = Alignment.Center) {
        Row(Modifier.padding(horizontal = 16.dp).widthIn(max = 104.dp * tabs.size).fillMaxWidth().height(GlassHeight)
            .shadow(10.dp, CircleShape, clip = false, ambientColor = Color.Black.copy(alpha = .5f), spotColor = Color.Black.copy(alpha = .5f))
            .clip(CircleShape).onPlaced { seen.at = it }.testTag("home-bottom-bar")
            // What falls between two tabs stays on the bar.
            .pointerInput(Unit) {}
            .drawBehind {
                val gone = away()
                if (gone >= 1f) return@drawBehind
                // The page scrolls by itself: this tells the glass to look again.
                moved()
                val box = IntSize(size.width.roundToInt(), size.height.roundToInt())
                if (box != seen.size) { seen.size = box; seen.effect = glassEffect(box, with(density) { 5.dp.toPx() }, with(density) { 20.dp.toPx() }) }
                val behind = ground?.at?.takeIf { it.isAttached }; val here = seen.at?.takeIf { it.isAttached }
                if (seen.effect != null && behind != null && here != null) {
                    val at = behind.localPositionOf(here, Offset.Zero)
                    glass.renderEffect = seen.effect
                    glass.record(size = box) { drawRect(under); translate(-at.x, -at.y) { drawLayer(ground.layer) } }
                    drawLayer(glass)
                    // Enough of the bar's own colour to read the names over any cover.
                    drawRect(tint.copy(alpha = if (dark) .78f else .66f))
                } else drawRect(tint.copy(alpha = .96f))
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = if (dark) .07f else .35f), .5f to Color.Transparent))
                // The chosen tab lies on a drop of its own, which runs from tab to tab.
                val inset = 4.dp.toPx(); val each = (size.width - inset * 2) / tabs.size
                drawRoundRect(style.accent.copy(alpha = if (dark) .26f else .15f), Offset(inset + each * place, inset), Size(each, size.height - inset * 2), CornerRadius(size.height))
            }
            // The light runs along the edge, brightest where it falls on it.
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .34f else .95f), Color.White.copy(alpha = if (dark) .06f else .25f), Color.White.copy(alpha = if (dark) .16f else .6f))), CircleShape)
            .padding(horizontal = 4.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val on = tab == current
                CompositionLocalProvider(LocalContentColor provides if (on) style.title else HomeInk) {
                    Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).selectable(on, role = Role.Tab) { onSelect(tab) }.padding(horizontal = 2.dp).testTag("nav-${tab.id}"),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) { TabIcon(tab, on); TabLabel(tab, on) }
                }
            }
        }
    }
}
