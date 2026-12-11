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
