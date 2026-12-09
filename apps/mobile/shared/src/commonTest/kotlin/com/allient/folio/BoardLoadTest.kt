package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How a live board's page loads: a progress bar, then ready, or an overlay with Retry when it fails or takes too long. */
class BoardLoadTest {
    private fun run(vararg events: BoardLoadEvent) = events.fold(BoardLoadState()) { state, event -> BoardLoading.reduce(state, event) }

    @Test fun aBoardStartsLoadingAndProgressOnlyGrows() {
        assertEquals(BoardPhase.Loading, BoardLoadState().phase)
        assertEquals(60, run(BoardLoadEvent.Progress(30), BoardLoadEvent.Progress(60), BoardLoadEvent.Progress(40)).progress)
        assertEquals(100, run(BoardLoadEvent.Progress(250)).progress)
        assertEquals(0, run(BoardLoadEvent.Progress(-5)).progress)
    }

    @Test fun theBoardIsReadyWhenThePageFinishes() {
        val ready = run(BoardLoadEvent.Progress(40), BoardLoadEvent.PageFinished)
        assertEquals(BoardPhase.Ready, ready.phase); assertEquals(100, ready.progress); assertEquals(null, ready.failure)
    }

    @Test fun anErrorOnTheMainFrameShowsTheOverlayAndIsNotUndoneByThePageFinishing() {
        // Android calls onPageFinished after onReceivedError, for the error page.
        val failed = run(BoardLoadEvent.MainFrameError(offline = false), BoardLoadEvent.PageFinished)
        assertEquals(BoardPhase.Failed, failed.phase); assertEquals(BoardFailure.CouldNotLoad, failed.failure)
    }

    @Test fun anOfflineErrorIsNoConnection() {
        assertEquals(BoardFailure.NoConnection, run(BoardLoadEvent.MainFrameError(offline = true)).failure)
        for (code in listOf(-2, -6, -7, -8)) assertTrue(BoardLoading.isOfflineError(code), "$code")
        for (code in listOf(-1, -11, -12, 0)) assertFalse(BoardLoading.isOfflineError(code), "$code")
    }

    @Test fun onlyHttpErrorsAbove399AndSslErrorsAndACrashedRendererFail() {
        assertEquals(BoardPhase.Loading, run(BoardLoadEvent.HttpError(304)).phase)
        assertEquals(BoardFailure.CouldNotLoad, run(BoardLoadEvent.HttpError(404)).failure)
        assertEquals(BoardFailure.CouldNotLoad, run(BoardLoadEvent.HttpError(503)).failure)
        assertEquals(BoardFailure.CouldNotLoad, run(BoardLoadEvent.SslError).failure)
        assertEquals(BoardFailure.PageCrashed, run(BoardLoadEvent.PageFinished, BoardLoadEvent.RendererGone).failure)
    }

    @Test fun theTimeoutOnlyFailsABoardStillLoading() {
        assertEquals(BoardFailure.CouldNotLoad, run(BoardLoadEvent.Progress(20), BoardLoadEvent.TimedOut).failure)
        assertEquals(BoardPhase.Ready, run(BoardLoadEvent.PageFinished, BoardLoadEvent.TimedOut).phase)
        assertEquals(BoardFailure.NoConnection, run(BoardLoadEvent.MainFrameError(true), BoardLoadEvent.TimedOut).failure)
    }

    @Test fun retryStartsOverFromAnyState() {
        assertEquals(BoardLoadState(), run(BoardLoadEvent.RendererGone, BoardLoadEvent.Retry))
        assertEquals(BoardLoadState(), run(BoardLoadEvent.MainFrameError(true), BoardLoadEvent.Progress(50), BoardLoadEvent.Retry))
    }

    @Test fun theLoadTimesOutAfterFifteenSeconds() {
        assertFalse(BoardLoading.loadTimedOut(startedAt = 1_000, now = 15_999))
        assertTrue(BoardLoading.loadTimedOut(startedAt = 1_000, now = 16_000))
        assertEquals(15_000L, BoardLoading.LOAD_TIMEOUT_MS); assertEquals(3_000L, BoardLoading.SAVE_TIMEOUT_MS)
    }

    @Test fun aBoardIsOnlySavedFromALoadedExcalidrawPage() {
        val ready = BoardLoadState(BoardPhase.Ready, null, 100)
        assertTrue(BoardLoading.canSave(ready, onExcalidraw = true))
        assertFalse(BoardLoading.canSave(ready, onExcalidraw = false))
        assertFalse(BoardLoading.canSave(BoardLoadState(), onExcalidraw = true))
        assertFalse(BoardLoading.canSave(BoardLoadState(BoardPhase.Failed, BoardFailure.CouldNotLoad), onExcalidraw = true))
    }

    @Test fun closingWaitsForTheSaveButNeverLongerThanTheTimeout() {
        assertFalse(BoardLoading.closeNow(saved = false, waitedMs = 2_999))
        assertTrue(BoardLoading.closeNow(saved = true, waitedMs = 10))
        assertTrue(BoardLoading.closeNow(saved = false, waitedMs = 3_000))
    }
}
