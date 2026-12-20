package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PageTemplatePainterTest {
    private class Recorder : PageCanvas {
        var marks = 0
        var depth = 0
        override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: PagePaint) { marks++ }
        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint) { marks++ }
        override fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: PagePaint) { marks++ }
        override fun drawCircle(x: Float, y: Float, radius: Float, paint: PagePaint) { marks++ }
        override fun drawOval(left: Float, top: Float, right: Float, bottom: Float, paint: PagePaint) { marks++ }
        override fun drawArc(left: Float, top: Float, right: Float, bottom: Float, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: PagePaint) { marks++ }
        override fun drawPath(path: PagePath, paint: PagePaint) { marks++ }
        override fun drawText(text: String, x: Float, y: Float, paint: PagePaint) { marks++ }
        override fun save() { depth++ }
        override fun restore() { depth-- }
        override fun translate(dx: Float, dy: Float) = Unit
        override fun rotate(degrees: Float) = Unit
        override fun scale(sx: Float, sy: Float) = Unit
        override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) = Unit
        override fun clipPath(path: PagePath) = Unit
    }

    private fun draw(template: String) = Recorder().also { drawPageTemplate(it, template, 1200f, 1920f, "") }

    @Test fun everyTemplateButBlankPaintsSomethingAndBalancesItsState() {
        for (id in NotebookTemplateCatalog.all.map { it.id }) {
            val canvas = draw(id)
            assertEquals(0, canvas.depth, id)
            if (id != "blank" && !id.startsWith("inf-")) assertTrue(canvas.marks > 0, id)
        }
    }

    @Test fun anUnknownTemplateDrawsPlainRuledPaper() = assertEquals(draw("lined").marks, draw("from-a-newer-version").marks)

    @Test fun blankPaintsNothing() = assertEquals(0, draw("blank").marks)
}
