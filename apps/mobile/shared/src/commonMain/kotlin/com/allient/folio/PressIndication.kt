package com.allient.folio

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * How a thing on the desk (a notebook, a book, a step of a session) answers a touch: it sinks a little under the finger
 * and springs back, like an object, where a ripple would paint over its picture. A keyboard's focus shows as a frame.
 * The system's "remove animations" setting makes the change immediate.
 */
object PressIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource)
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = -1
}

private class PressNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val sunk = Animatable(1f)
    private var focused = false

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> launch { sunk.animateTo(.965f, tween(90)) }
                    is PressInteraction.Release, is PressInteraction.Cancel -> launch { sunk.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)) }
                    is FocusInteraction.Focus -> { focused = true; invalidateDraw() }
                    is FocusInteraction.Unfocus -> { focused = false; invalidateDraw() }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        scale(sunk.value) { this@draw.drawContent() }
        if (focused) drawRoundRect(FolioColors.Sage, cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx()))
    }
}
