package com.allient.folio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color

/** A pen as it stands in the bar ([PenArt]), small. */
@Composable
internal fun BrushGlyph(name: String, color: Int, modifier: Modifier = Modifier) = Box(modifier.clipToBounds(), contentAlignment = Alignment.TopCenter) {
    PenArt(name, Color(color), Modifier.fillMaxHeight().aspectRatio(.44f, matchHeightConstraintsFirst = true))
}
