package com.allient.folio

/**
 * Height in pixels of one page's slot in the continuous list when Fit Width is on. Fit Width trims the page to the box
 * that holds its content ([cropWidth] and [cropHeight], fractions of the page) and scales that box up to the view's
 * width minus [inset]; the slot must be as tall as what is then drawn, or the page's top and bottom are cut off (the
 * list has no room to pan inside a slot). [aspect] is the page's width over its height.
 */
fun fitWidthSlotHeight(viewWidth: Float, inset: Float, aspect: Float, cropWidth: Float, cropHeight: Float): Float {
    val width = cropWidth.coerceIn(.05f, 1f)
    val height = cropHeight.coerceIn(.02f, 1f)
    return (viewWidth - inset).coerceAtLeast(1f) * height / (width * aspect.coerceAtLeast(.05f)) + inset
}
