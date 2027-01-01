package com.allient.folio

import android.content.ClipDescription
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.hypot

/**
 * A finger held still on the page (issue #60): takes what is under it, or opens a menu on bare paper. Never the pen, which
 * writes, and never a hand that rests beside it: a wide contact or one near the pen counts for nothing.
 */
internal class PageHold(private val view: InkCanvasView) {
    var enabled = false
    /** The editor's menu: the finger tap that closes it leaves nothing on the page. */
    var menu: HoldMenuState? = null
    private var landed = -1L
    private var start = Offset.Zero
    private var waiting = false
    private var used = false
    private var passing = false
    private val due = Runnable { if (waiting) { waiting = false; fire() } }

    /** True when the event is used up here: the finger that was held has still to lift. */
    fun touch(event: MotionEvent): Boolean {
        if (passing) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Some taps are handed on a second time once they turn out to be none ([TapHold]): the wait goes on.
                if (event.downTime == landed && (waiting || used)) return used
                stop(); used = false; landed = event.downTime
                if (finger(event) && menu?.closing() == true) { used = true; return true }
                if (enabled && finger(event) && !wide(event) && view.holdable(event.x, event.y)) {
                    start = Offset(event.x, event.y); waiting = true
                    view.postDelayed(due, if (view.fingerDrawing) WRITING_MS else ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_MOVE -> if (waiting && (wide(event) || hypot(event.x - start.x, event.y - start.y) > ViewConfiguration.get(view.context).scaledTouchSlop)) stop()
            MotionEvent.ACTION_POINTER_DOWN -> stop()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { stop(); return used.also { used = false } }
        }
        return used
    }

    fun stop() { waiting = false; view.removeCallbacks(due) }

    private fun finger(event: MotionEvent) = event.getToolType(0) !in listOf(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER, MotionEvent.TOOL_TYPE_MOUSE)
    private fun wide(event: MotionEvent) = event.getTouchMajor(0) > PALM_DP * view.resources.displayMetrics.density

    private fun fire() {
        val take = view.heldAt(start.x, start.y) ?: return
        // What the finger had begun (a stroke, a swipe, a tap) never happened.
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, start.x, start.y, 0)
        passing = true
        try { view.onTouchEvent(cancel) } finally { passing = false; cancel.recycle() }
        used = true
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        take()
    }

    private companion object {
        /** With a finger that writes, a slow start of a stroke is no hold. */
        const val WRITING_MS = 650L
        /** About 15 mm: no fingertip is that wide, the side of a hand is. */
        const val PALM_DP = 95f
    }
}

/** Where the page was held: on the page (fractions) and in the window (pixels). */
internal data class HeldPlace(val page: Offset, val window: Offset)

/** The menu that shows, and when it closed. */
internal class HoldMenuState {
    var place by mutableStateOf<HeldPlace?>(null)
        private set
    private var closed = 0L
    fun open(at: HeldPlace) { place = at }
    fun close() { if (place != null) { place = null; closed = SystemClock.uptimeMillis() } }
    /** Whether a touch now is the one that closes it: it reaches the page and the menu in either order. */
    fun closing() = place != null || SystemClock.uptimeMillis() - closed < 250
}

/** What the device's clipboard has, known without reading it: Android tells the person only when it is read. */
internal enum class Copied { Nothing, Words, Picture }
internal fun copied(context: Context): Copied {
    val about = context.getSystemService(android.content.ClipboardManager::class.java)?.takeIf { it.hasPrimaryClip() }?.primaryClipDescription ?: return Copied.Nothing
    return when {
        about.hasMimeType("image/*") -> Copied.Picture
        about.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || about.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) -> Copied.Words
        else -> Copied.Nothing
    }
}

/** Reads the clipboard, when the person taps Paste: words with their look, or the address of a picture. */
internal fun readCopied(context: Context): Pair<StyledText?, Uri?> {
    val item = context.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return null to null
    if (copied(context) == Copied.Picture) return null to item.uri
    val words = (item.text ?: item.coerceToText(context))?.toString()?.replace("\r\n", "\n")?.trim('\n').orEmpty()
    if (words.isBlank()) return null to null
    return (PastedText.read(words, item.htmlText) ?: StyledText(words, "")) to null
}

/** The menu of a hold on bare paper. It takes no focus, so a pen that lands beside it closes it and writes. */
@Composable
internal fun PageHoldMenu(menu: HoldMenuState, items: Int, hasOutline: Boolean, onPaste: (Offset) -> Unit, onPasteCopied: (Offset) -> Unit, onOutline: () -> Unit, onSticky: (Offset) -> Unit) {
    val place = menu.place ?: return; val onClose = menu::close
    BackHandler(onBack = onClose)
    val context = LocalContext.current; val outside = remember(place) { copied(context) }
    val at = remember(place) { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
            val x = place.window.x.toInt(); val y = place.window.y.toInt()
            return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                (if (y + popupContentSize.height > windowSize.height) y - popupContentSize.height else y).coerceAtLeast(0))
        }
    } }
    Popup(at, onDismissRequest = onClose, properties = PopupProperties(focusable = false, dismissOnClickOutside = true)) { PenReach {
        Surface(Modifier.padding(8.dp).semantics { testTagsAsResourceId = true }.testTag("hold-menu"), shape = MaterialTheme.shapes.medium, color = FolioColors.Surface, border = BorderStroke(1.dp, ChromeLine), shadowElevation = 6.dp) {
            Column(Modifier.width(IntrinsicSize.Max).widthIn(min = 180.dp, max = 300.dp).padding(vertical = 4.dp)) {
                @Composable fun entry(icon: InkIcon, words: String, tag: String, act: () -> Unit) =
                    DropdownMenuItem({ Text(words) }, { act(); onClose() }, Modifier.testTag(tag), leadingIcon = { InkSymbol(icon, color = ChromeInk) })
                if (items > 0) entry(InkIcon.Paste, pluralStringResource(R.plurals.editor_paste_items, items, items), "hold-paste") { onPaste(place.page) }
                if (outside == Copied.Words) entry(InkIcon.Paste, stringResource(R.string.hold_paste_text), "hold-paste-copied") { onPasteCopied(place.page) }
                if (outside == Copied.Picture) entry(InkIcon.Paste, stringResource(R.string.hold_paste_picture), "hold-paste-copied") { onPasteCopied(place.page) }
                entry(InkIcon.Tag, stringResource(if (hasOutline) R.string.hold_outline_change else R.string.hold_outline_add), "hold-outline", onOutline)
                entry(InkIcon.Sticky, stringResource(R.string.editor_sticky_note), "hold-sticky") { onSticky(place.page) }
            }
        }
    } }
}

/** Words that were pasted at [at], as a text on [layer] that stays on the page, in an ink that shows on its paper. */
internal fun NotebookPage.pastedText(words: StyledText, at: Offset, layer: String, aspect: Float, color: Int, boundless: Boolean): InkText {
    val x = if (boundless) at.x else at.x.coerceIn(.02f, .7f)
    return HandwritingLayout.fit(InkText(text = words.text, styles = words.styles, x = x, y = at.y, layerId = layer, color = inkAt(x, at.y, aspect, color), size = 14f), if (boundless) .9f else (.97f - x).coerceAtLeast(.25f))
}
