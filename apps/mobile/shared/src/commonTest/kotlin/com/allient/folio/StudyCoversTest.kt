package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StudyCoversTest {
    @Test fun aDragInAnyDirectionMakesTheSameBox() {
        val down = StudyCovers.dragged(.2f, .3f, .5f, .4f)!!
        val up = StudyCovers.dragged(.5f, .4f, .2f, .3f)!!
        assertTrue(down.contentEquals(up))
        assertEquals(.2f, down[0], 1e-6f); assertEquals(.3f, down[1], 1e-6f); assertEquals(.3f, down[2], 1e-6f); assertEquals(.1f, down[3], 1e-6f)
    }

    @Test fun aTapIsNotACover() {
        assertNull(StudyCovers.dragged(.2f, .2f, .205f, .4f))
        assertNull(StudyCovers.dragged(.2f, .2f, .22f, .21f))
    }

    @Test fun aTapTakesTheLineOfWritingUnderItAndNothingElse() {
        fun letter(x: Float, y: Float, wide: Float = .018f, tall: Float = .02f) = StrokeBounds(x, y, x + wide, y + tall)
        // Two words on a line with a dot over it, the line below, a word far to the right and the frame around it all.
        val line = List(4) { letter(.1f + it * .022f, .3f) } + List(3) { letter(.21f + it * .022f, .3f) } + letter(.125f, .294f, .003f, .002f)
        val page = line + List(4) { letter(.1f + it * .022f, .345f) } + letter(.6f, .3f) + StrokeBounds(.05f, .1f, .95f, .9f)
        val box = StudyCovers.around(page, .13f, .31f, 1.6f)!!
        assertTrue(box[0] < .1f && box[0] + box[2] in .272f.. .3f, "from the first letter to the last: ${box.toList()}")
        assertTrue(box[1] < .294f && box[1] > .27f && box[1] + box[3] in .32f.. .34f, "one line: ${box.toList()}")
        assertNull(StudyCovers.around(page, .4f, .6f, 1.6f))
    }

    @Test fun aFlatSidewaysDragCoversOneLineOfText() {
        val box = StudyCovers.dragged(.2f, .5f, .5f, .505f)!!
        assertEquals(.2f, box[0], 1e-6f); assertEquals(.3f, box[2], 1e-6f)
        assertEquals(StudyCovers.LINE_HEIGHT, box[3], 1e-6f); assertEquals(.5025f, box[1] + box[3] / 2, 1e-6f)
        val top = StudyCovers.dragged(.2f, .001f, .5f, .001f)!!
        assertEquals(0f, top[1], 1e-6f)
    }

    @Test fun coversStayOnThePageExceptBelowAnInfiniteCanvas() {
        val box = StudyCovers.dragged(-.2f, .9f, .3f, 1.4f)!!
        assertEquals(0f, box[0]); assertEquals(1f, box[1] + box[3], 1e-6f)
        val open = StudyCovers.dragged(.1f, 2f, .3f, 2.5f, clampY = false)!!
        assertEquals(2f, open[1], 1e-6f)
    }

    @Test fun theTopCoverTakesTheTap() {
        val covers = listOf(StudyCovers.Box("under", .1f, .1f, .5f, .5f), StudyCovers.Box("over", .3f, .3f, .2f, .2f))
        assertEquals("over", StudyCovers.hit(covers, .35f, .35f))
        assertEquals("under", StudyCovers.hit(covers, .15f, .15f))
        assertNull(StudyCovers.hit(covers, .9f, .9f))
    }

    @Test fun tappingTwiceHidesAgainAndProgressIgnoresDeletedCovers() {
        val once = StudyCovers.toggled(emptySet(), "a")
        assertEquals(setOf("a"), once)
        assertEquals(emptySet(), StudyCovers.toggled(once, "a"))
        val covers = listOf(StudyCovers.Box("a", 0f, 0f, .1f, .1f), StudyCovers.Box("b", .2f, .2f, .1f, .1f))
        assertEquals(1 to 2, StudyCovers.progress(covers, setOf("a", "gone")))
    }
}
