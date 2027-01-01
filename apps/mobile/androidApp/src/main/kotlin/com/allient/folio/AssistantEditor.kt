package com.allient.folio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** Gives the assistant the open note, for as long as its editor is on the screen. */
@Composable
internal fun AssistantInEditor(chat: AssistantState, noteId: String, repository: NotebookViewModel?, open: AssistantDesk.OpenNote, onNavigate: (String, String?) -> Unit) {
    // The editor's functions belong to one composition: the assistant always calls the newest ones.
    val latest by rememberUpdatedState(open); val go by rememberUpdatedState(onNavigate)
    DisposableEffect(chat, noteId, repository) {
        val desk = AssistantDesk(repository, AssistantDesk.OpenNote({ latest.note() }, { latest.page() }, { latest.look() }, { latest.aspect() }, { latest.apply(it) }, { latest.add(it) }, { latest.turn(it) },
            { page, added -> latest.takeBack(page, added) }, { latest.undo() }, { type, colour, width -> latest.pen(type, colour, width) }, { latest.review() }), show = { note, page -> go(note, page) })
        chat.desk = desk
        // Another note's editor may already have put its own there.
        onDispose { if (chat.desk === desk) chat.desk = AssistantDesk(repository, show = desk.show) }
    }
}

/** The pen the assistant was asked for: the one in use changed, or the first of that type on the bar. Null when there is none. */
internal fun assistantPen(pens: BrushPresetsState, inUse: BrushStyle, type: String?, colour: Int?, width: Float?): BrushStyle? {
    val now = if (inUse.eraser) pens.presets.firstOrNull() ?: return null else inUse
    val pen = when {
        type == null || type == now.name -> now
        else -> pens.presets.firstOrNull { it.name == type } ?: BrushCatalog.switchTo(now, BrushCatalog.forType(type).firstOrNull() ?: return null)
    }
    return pen.copy(color = colour?.let { (pen.color and 0xFF000000.toInt()) or (it and 0xFFFFFF) } ?: pen.color, width = width ?: pen.width)
}
