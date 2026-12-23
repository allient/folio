package com.allient.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/** The open page as the editor has it, which may be ahead of the saved notebook by a stroke or two. */
private class EditedPage(saved: NotebookPage) : MutableState<NotebookPage> {
    private val state = mutableStateOf(saved)
    private val own = OwnEdits<NotebookPage>().apply { sent(saved) }

    override var value: NotebookPage
        get() = state.value
        set(next) { own.sent(next); state.value = next }

    /** Takes [saved] when it was changed elsewhere (an import, a note moved from another page), not when it is an own edit. */
    fun follow(saved: NotebookPage) { if (!own.returned(saved) && saved != value) value = saved }

    override fun component1() = value
    override fun component2(): (NotebookPage) -> Unit = { value = it }
}

/**
 * The page being edited, following [savedPage]. The effect runs after the frame that brought [savedPage]: a stroke
 * written meanwhile is already in the edited page, and putting the older page back lost it (issue #33).
 */
@Composable
internal fun rememberEditedPage(savedPage: NotebookPage): MutableState<NotebookPage> {
    val edited = remember(savedPage.id) { EditedPage(savedPage) }
    LaunchedEffect(savedPage) { edited.follow(savedPage) }
    return edited
}
