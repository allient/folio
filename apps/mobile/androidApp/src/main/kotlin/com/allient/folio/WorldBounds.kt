package com.allient.folio

import android.graphics.RectF

/** [worldContentBox] as an Android rectangle. */
fun worldContentBounds(page: NotebookPage): RectF = worldContentBox(page).let { RectF(it.left, it.top, it.right, it.bottom) }
