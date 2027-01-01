package com.allient.folio

/** The printed lines of a page template on [canvas], [w] x [h]. The paper colour underneath is the caller's. */
fun drawPageTemplate(canvas: PageCanvas, template: String, w: Float, h: Float, paper: String) {
    val dark = PagePaper.dark(paper)
    if (template == "blank") return
    // Rules read clearly without competing with the ink; thumbnails (small) get a touch more contrast.
    val ruleColor = PagePaper.ruleColour(paper, w < 700f)
    // Fixed greys and reds are for the three old papers; on any other paper a mark is pushed towards ink until it shows.
    val legacy = PagePaper.isLegacy(paper)
    fun tone(colour: Int, minContrast: Float, coverage: Float = .5f) = if (legacy) colour else PagePaper.legible(paper, colour, minContrast, coverage)
    val paint = PagePaint().apply { val small = w < 700f; color = ruleColor; strokeWidth = if (small) 1f else (w / 1200f).coerceAtLeast(.5f) }
    MonthSheet.of(template)?.let { it.draw(canvas, w, h, paint, tone(if (dark) Argb.rgb(222, 222, 218) else Argb.rgb(72, 76, 78), 4.5f, 1f), ruleColor); return }
    WeekSheet.of(template)?.let { it.draw(canvas, w, h, paint, tone(if (dark) Argb.rgb(222, 222, 218) else Argb.rgb(72, 76, 78), 4.5f, 1f), ruleColor); return }
    val left = w * .07f; val right = w * .93f
    fun heading(label: String) { paint.color = tone(if (dark) Argb.rgb(222, 222, 218) else Argb.rgb(72, 76, 78), 4.5f, 1f); paint.textSize = w * .032f; paint.style = PaintStyle.FILL; canvas.drawText(label, left, h * .075f, paint); paint.color = ruleColor }
    fun ruled(start: Float = h * .09f, end: Float = h * .95f, gap: Float = w / if (template == "wide-ruled" || template == "english" || template == "custom-ruled") 15f else 24f) {
        var y = start; while (y < end) { canvas.drawLine(left, y, right, y, paint); y += gap }
        if (template == "english") { y = start + gap * .5f; paint.color = tone(Argb.rgb(226, 176, 176), 1.3f); while (y < end) { canvas.drawLine(left, y, right, y, paint); y += gap }; paint.color = ruleColor }
    }
    fun panel(x: Float, y: Float, r: Float, b: Float) { paint.style = PaintStyle.STROKE; canvas.drawRect(x, y, r, b, paint); paint.style = PaintStyle.FILL }
    fun checklist(x: Float, y: Float, r: Float, count: Int, spacing: Float) {
        for (i in 0 until count) { val yy = y + i * spacing; val box = w * .014f; paint.style = PaintStyle.STROKE; canvas.drawRect(x, yy, x + box, yy + box, paint); paint.style = PaintStyle.FILL; canvas.drawLine(x + box * 1.8f, yy + box, r, yy + box, paint) }
    }
    when (template) {
        // The school ruled page: rules from edge to edge and a red margin line down the left.
        "margin-ruled" -> {
            var y = h * .09f; val gap = w / 24f
            while (y < h * .95f) { canvas.drawLine(0f, y, w, y, paint); y += gap }
            // Centred on a pixel so the line stays red, not a faint blur, in small thumbnails.
            val x = kotlin.math.floor(w * .14f) + .5f
            paint.color = tone(Argb.rgb(217, 128, 128), 1.4f)
            paint.strokeWidth = (w / 600f).coerceAtLeast(1f)
            canvas.drawLine(x, 0f, x, h, paint)
        }
        "todo-daily" -> {
            heading("DAILY TO-DO"); paint.style = PaintStyle.FILL
            paint.textSize = w * .016f; canvas.drawText("DATE", left, h * .115f, paint); canvas.drawLine(left + w * .07f, h * .115f, w * .5f, h * .115f, paint)
            panel(left, h * .14f, right, h * .27f); paint.style = PaintStyle.FILL; paint.textSize = w * .016f; canvas.drawText("TOP 3 PRIORITIES", left + w * .02f, h * .165f, paint)
            for (i in 0..2) { val y = h * .19f + i * h * .027f; val box = w * .016f; paint.style = PaintStyle.STROKE; canvas.drawRect(left + w * .02f, y, left + w * .02f + box, y + box, paint); paint.style = PaintStyle.FILL; canvas.drawLine(left + w * .06f, y + box, right - w * .02f, y + box, paint) }
            paint.textSize = w * .016f; canvas.drawText("TASKS", left, h * .305f, paint); canvas.drawText("P", right - w * .17f, h * .305f, paint); canvas.drawText("DONE", right - w * .06f, h * .305f, paint)
            canvas.drawLine(right - w * .19f, h * .31f, right - w * .19f, h * .78f, paint); canvas.drawLine(right - w * .1f, h * .31f, right - w * .1f, h * .78f, paint)
            for (i in 0..11) { val y = h * .325f + i * h * .0375f; val box = w * .018f; paint.style = PaintStyle.STROKE; canvas.drawRect(left, y, left + box, y + box, paint); paint.style = PaintStyle.FILL; canvas.drawLine(left + w * .045f, y + box, right, y + box, paint) }
            panel(left, h * .8f, right, h * .94f); paint.style = PaintStyle.FILL; paint.textSize = w * .016f; canvas.drawText("NOTES", left + w * .02f, h * .825f, paint)
        }
        "todo" -> { heading("TO-DO LIST"); paint.style = PaintStyle.STROKE; for (i in 0..12) { val y = h * .15f + i * h * .06f; val box = w * .022f; canvas.drawRect(left, y, left + box, y + box, paint); canvas.drawLine(left + w * .08f, y + box, right, y + box, paint) }; paint.style = PaintStyle.FILL }
        "meeting" -> { heading("MEETING NOTES"); canvas.drawLine(left, h * .12f, right, h * .12f, paint); canvas.drawLine(left, h * .18f, right, h * .18f, paint); ruled(h * .24f); canvas.drawLine(w * .72f, h * .24f, w * .72f, h * .95f, paint) }
        "daily" -> {
            heading("DAILY PLANNER"); val top = h * .13f
            panel(left, top, right, h * .23f); panel(left, h * .25f, w * .59f, h * .49f)
            panel(w * .62f, h * .25f, right, h * .49f); panel(left, h * .51f, w * .59f, h * .73f)
            panel(w * .62f, h * .51f, right, h * .73f); panel(left, h * .75f, right, h * .94f)
            checklist(left + w * .02f, h * .29f, w * .56f, 4, h * .044f)
            checklist(w * .64f, h * .29f, right - w * .02f, 4, h * .044f)
            ruled(h * .78f, h * .93f, h * .04f)
        }
        "weekly", "project" -> {
            heading(if (template == "weekly") "WEEKLY PLANNER" else "PROJECT PLANNER")
            val top = h * .14f; val bottom = h * .94f; val columns = if (template == "weekly") 5 else 2
            for (i in 0..columns) { val x = left + (right - left) * i / columns; canvas.drawLine(x, top, x, bottom, paint) }
            for (i in 0..5) { val y = top + (bottom - top) * i / 5f; canvas.drawLine(left, y, right, y, paint) }
        }
        "time-block" -> { heading("TIME BLOCKS"); val top = h * .13f; val gap = h * .064f; for (i in 0..12) { val y = top + i * gap; paint.textSize = w * .018f; canvas.drawText("${6 + i}:00", left, y + gap * .68f, paint); canvas.drawLine(left + w * .12f, y, right, y, paint) }; canvas.drawLine(left + w * .12f, top + gap * 13, right, top + gap * 13, paint) }
        "monthly" -> { heading("MONTHLY PLANNER"); val top = h * .14f; val bottom = h * .93f; for (i in 0..7) canvas.drawLine(left + (right-left) * i / 7, top, left + (right-left) * i / 7, bottom, paint); for (i in 0..5) canvas.drawLine(left, top + (bottom-top) * i / 5, right, top + (bottom-top) * i / 5, paint) }
        "habit" -> { heading("HABIT TRACKER"); val top = h * .15f; val nameEnd = w * .40f; canvas.drawLine(nameEnd, top, nameEnd, h * .94f, paint); for (i in 0..7) canvas.drawLine(nameEnd + (right-nameEnd) * i / 7, top, nameEnd + (right-nameEnd) * i / 7, h * .94f, paint); for (i in 0..11) canvas.drawLine(left, top + (h*.79f) * i / 11, right, top + (h*.79f) * i / 11, paint) }
        "priority" -> { heading("PRIORITY MATRIX"); val top = h * .16f; canvas.drawLine(w*.5f, top, w*.5f, h*.92f, paint); canvas.drawLine(left, h*.54f, right, h*.54f, paint); panel(left, top, w*.49f, h*.52f); panel(w*.51f, top, right, h*.52f); panel(left, h*.56f, w*.49f, h*.92f); panel(w*.51f, h*.56f, right, h*.92f) }
        "kanban" -> { heading("KANBAN BOARD"); val top = h*.14f; for (i in 0..3) { val x = left + (right-left)*i/3; canvas.drawLine(x, top, x, h*.94f, paint) }; for (i in 0..2) { val x = left + (right-left)*i/3 + w*.012f; for (j in 0..3) panel(x, top+h*.06f+j*h*.19f, x+(right-left)/3-w*.024f, top+h*.20f+j*h*.19f) } }
        "revision" -> { heading("REVISION NOTES"); panel(left, h*.13f, right, h*.27f); panel(left, h*.30f, w*.5f, h*.59f); panel(w*.5f, h*.30f, right, h*.59f); panel(left, h*.62f, right, h*.94f); ruled(h*.33f,h*.57f,h*.045f); ruled(h*.65f,h*.92f,h*.045f) }
        "vocabulary" -> { heading("VOCABULARY"); val top=h*.14f; canvas.drawLine(w*.34f,top,w*.34f,h*.94f,paint); canvas.drawLine(w*.68f,top,w*.68f,h*.94f,paint); for(i in 0..12) canvas.drawLine(left,top+(h*.8f)*i/12,right,top+(h*.8f)*i/12,paint) }
        "lab" -> { heading("LAB REPORT"); val labels = listOf("QUESTION", "HYPOTHESIS", "MATERIALS", "METHOD", "OBSERVATIONS", "CONCLUSION"); val heights = listOf(.10f,.13f,.12f,.18f,.22f,.11f); var y=h*.12f; labels.indices.forEach { i -> paint.textSize=w*.018f; canvas.drawText(labels[i],left,y+h*.025f,paint); y += h*heights[i]; canvas.drawLine(left,y,right,y,paint) } }
        "cornell" -> { heading("CORNELL NOTES"); val gap = w / 24f; var y = h * .12f; while (y < h * .78f) { canvas.drawLine(w * .3f, y, right, y, paint); y += gap }; y = h * .78f + gap; while (y < h * .95f) { canvas.drawLine(left, y, right, y, paint); y += gap }; paint.color = tone(Argb.rgb(160, 167, 172), 1.5f); canvas.drawLine(w * .3f, h * .12f, w * .3f, h * .78f, paint); canvas.drawLine(left, h * .78f, right, h * .78f, paint); paint.color = ruleColor }
        "lecture", "reading" -> { heading(if (template == "lecture") "LECTURE NOTES" else "READING NOTES"); canvas.drawLine(left, h * .12f, right, h * .12f, paint); ruled(h * .18f); if (template == "reading") canvas.drawLine(w * .68f, h * .18f, w * .68f, h * .95f, paint) }
        "graph" -> { val step=w/22f; var y=0f; while(y<h) { canvas.drawLine(0f,y,w,y,paint); y+=step }; var x=0f; while(x<w) { canvas.drawLine(x,0f,x,h,paint); x+=step } }
        "hex-grid" -> {
            val radius = w / 36f
            val horizontal = kotlin.math.sqrt(3f) * radius
            val vertical = 1.5f * radius
            var row = 0
            var cy = -radius
            while (cy < h + radius) {
                var cx = if (row % 2 == 0) 0f else horizontal / 2f
                while (cx < w + horizontal) {
                    var previousX = cx
                    var previousY = cy - radius
                    for (side in 1..6) {
                        val angle = (side * 60f - 90f) * kotlin.math.PI.toFloat() / 180f
                        val nextX = cx + radius * kotlin.math.cos(angle)
                        val nextY = cy + radius * kotlin.math.sin(angle)
                        canvas.drawLine(previousX, previousY, nextX, nextY, paint)
                        previousX = nextX; previousY = nextY
                    }
                    cx += horizontal
                }
                cy += vertical; row++
            }
        }
        "sketch" -> { paint.style=PaintStyle.STROKE; canvas.drawRect(left,h*.08f,right,h*.92f,paint); paint.style=PaintStyle.FILL }
        "mind-map" -> { heading("MIND MAP"); val cx=w*.5f; val cy=h*.53f; canvas.drawCircle(cx,cy,w*.12f,paint); canvas.drawCircle(cx,cy,w*.115f,PagePaint().apply{color=PagePaper.argb(paper)}); val points=listOf(.2f to .22f,.5f to .16f,.8f to .22f,.2f to .80f,.5f to .86f,.8f to .80f); points.forEach { (px,py)-> val x=w*px; val y=h*py; canvas.drawLine(cx,cy,x,y,paint); canvas.drawCircle(x,y,w*.07f,paint); canvas.drawCircle(x,y,w*.065f,PagePaint().apply{color=PagePaper.argb(paper)}) } }
        "comic" -> { heading("COMIC PANELS"); paint.style=PaintStyle.STROKE; for(row in 0..2) for(col in 0..1) { val x=left+col*w*.44f; val y=h*.12f+row*h*.27f; canvas.drawRect(x,y,x+w*.4f,y+h*.23f,paint) }; paint.style=PaintStyle.FILL }
        "isometric" -> { val step = w / 12f; var y = -h; while (y < h * 2) { canvas.drawLine(0f, y, w, y + w, paint); canvas.drawLine(0f, y, w, y - w, paint); y += step } }
        "music" -> { val staffGap = h / 12f; for (staff in 0..2) for (line in 0..4) { val y = h * .12f + staff * staffGap * 3f + line * staffGap * .35f; canvas.drawLine(left, y, right, y, paint) } }
        "storyboard" -> { paint.style = PaintStyle.STROKE; for (row in 0..2) for (col in 0..1) { val x = left + col * w * .44f; val y = h * .08f + row * h * .29f; canvas.drawRoundRect(x, y, x + w * .4f, y + h * .22f, w * .012f, w * .012f, paint) }; paint.style = PaintStyle.FILL }
        "dots", "custom-dots" -> { val step = w / 24f; var y = step; while (y < h) { var x = step; while (x < w) { canvas.drawCircle(x, y, (w / 700f).coerceAtLeast(1f), paint); x += step }; y += step } }
        "grid", "big-grid", "math-grid", "custom-grid" -> { val step = w / if (template == "big-grid") 12f else 24f; var y = step; while (y < h) { canvas.drawLine(0f, y, w, y, paint); y += step }; var x = step; while (x < w) { canvas.drawLine(x, 0f, x, h, paint); x += step } }
        else -> if (!PaperTemplates.draw(canvas, template, w, h, dark, paint, ruleColor, paper)) ruled()
    }
}
