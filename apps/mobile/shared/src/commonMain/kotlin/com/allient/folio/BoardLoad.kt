package com.allient.folio

/** Where a live board's page is: loading (with a progress bar), ready, or failed (an overlay with Retry and Back). */
enum class BoardPhase { Loading, Ready, Failed }

/** Why a board failed: the device is offline, the page did not load or answer in time, or the page's renderer died. */
enum class BoardFailure { NoConnection, CouldNotLoad, PageCrashed }

data class BoardLoadState(val phase: BoardPhase = BoardPhase.Loading, val failure: BoardFailure? = null, val progress: Int = 0)

/** What the WebView reported (or the timer did) about the board's page. */
sealed interface BoardLoadEvent {
    data class Progress(val percent: Int) : BoardLoadEvent
    data object PageFinished : BoardLoadEvent
    /** The main frame could not load; [offline] when the error says there is no connection. */
    data class MainFrameError(val offline: Boolean) : BoardLoadEvent
    data class HttpError(val status: Int) : BoardLoadEvent
    data object SslError : BoardLoadEvent
    data object RendererGone : BoardLoadEvent
    data object TimedOut : BoardLoadEvent
    data object Retry : BoardLoadEvent
}

/** The rules of [BoardLoadState], without any Android in them. */
object BoardLoading {
    /** A board that has not loaded after this long shows the "Could not load" overlay. */
    const val LOAD_TIMEOUT_MS = 15_000L
    /** Closing a board waits this long for its save, then leaves anyway (the last saved file stays). */
    const val SAVE_TIMEOUT_MS = 3_000L

    // WebViewClient.ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_IO and ERROR_TIMEOUT.
    private val offlineCodes = setOf(-2, -6, -7, -8)

    fun isOfflineError(errorCode: Int) = errorCode in offlineCodes

    fun loadTimedOut(startedAt: Long, now: Long) = now - startedAt >= LOAD_TIMEOUT_MS

    /** Only a loaded Excalidraw page has a scene worth reading: an error page would read as an empty board and replace the real one. */
    fun canSave(state: BoardLoadState, onExcalidraw: Boolean) = state.phase == BoardPhase.Ready && onExcalidraw

    fun closeNow(saved: Boolean, waitedMs: Long) = saved || waitedMs >= SAVE_TIMEOUT_MS

    fun reduce(state: BoardLoadState, event: BoardLoadEvent): BoardLoadState = when (event) {
        is BoardLoadEvent.Retry -> BoardLoadState()
        is BoardLoadEvent.Progress -> if (state.phase == BoardPhase.Loading) state.copy(progress = maxOf(state.progress, event.percent.coerceIn(0, 100))) else state
        is BoardLoadEvent.PageFinished -> if (state.phase == BoardPhase.Loading) BoardLoadState(BoardPhase.Ready, null, 100) else state
        is BoardLoadEvent.MainFrameError -> failed(state, if (event.offline) BoardFailure.NoConnection else BoardFailure.CouldNotLoad)
        is BoardLoadEvent.HttpError -> if (event.status >= 400) failed(state, BoardFailure.CouldNotLoad) else state
        is BoardLoadEvent.SslError -> failed(state, BoardFailure.CouldNotLoad)
        is BoardLoadEvent.RendererGone -> failed(state, BoardFailure.PageCrashed)
        is BoardLoadEvent.TimedOut -> if (state.phase == BoardPhase.Loading) failed(state, BoardFailure.CouldNotLoad) else state
    }

    /** The first failure is kept: a second report about the same page does not change what the overlay says. */
    private fun failed(state: BoardLoadState, why: BoardFailure) =
        if (state.phase == BoardPhase.Failed) state else BoardLoadState(BoardPhase.Failed, why, state.progress)
}
