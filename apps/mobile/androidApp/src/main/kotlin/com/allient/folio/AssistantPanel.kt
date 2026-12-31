package com.allient.folio

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.allient.folio.assistant.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** [content] with the assistant beside it, or under it on a tall screen, where the hand already is. */
@Composable
internal fun AssistantSplit(state: AssistantState?, modifier: Modifier, content: @Composable () -> Unit) {
    if (state == null) return Box(modifier) { content() }
    val density = LocalDensity.current; val preferences = LocalContext.current.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE)
    var room by remember { mutableStateOf(IntSize.Zero) }
    var portion by remember { mutableFloatStateOf(preferences.getFloat("chatPortion", .42f).coerceIn(SplitShares)) }
    val beside = room.width > room.height; val divider = with(density) { DividerSize.roundToPx() }
    val along = if (beside) room.width else room.height; val share = ((along - divider) * portion).roundToInt().coerceAtLeast(0)
    val taken = with(density) { (if (state.open) share + divider else 0).toDp() }
    val resources = LocalResources.current; SideEffect { state.speak(resources) }
    Box(modifier.clipToBounds().onSizeChanged { room = it }) {
        Box(Modifier.fillMaxSize().padding(bottom = if (beside) 0.dp else taken, end = if (beside) taken else 0.dp)) { content() }
        if (state.open && room != IntSize.Zero) {
            val size = with(density) { if (beside) Modifier.size(share.toDp(), room.height.toDp()) else Modifier.size(room.width.toDp(), share.toDp()) }
            // Under the page the keyboard would cover it all, so it rises over the page, which keeps its place and size.
            val keyboard = WindowInsets.ime
            KeyboardOverPage()
            AssistantPanel(state, Modifier.offset { if (beside) IntOffset(room.width - share, 0) else IntOffset(0, (room.height - share - keyboard.getBottom(this)).coerceAtLeast(0)) }.then(size).then(if (beside) Modifier.imePadding() else Modifier))
            // In portrait the panel is after the bar, so the bar's place is counted from the other end.
            val typing by remember(density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
            if (beside || !typing) SplitDivider(beside, along, if (beside) share else along - share - divider, divider, stringResource(R.string.chat_divider), "chat-divider") { moved ->
                state.roomChanged(); portion = (if (beside) moved else 1f - moved).coerceIn(SplitShares); preferences.edit().putFloat("chatPortion", portion).apply()
            }
            BackHandler { state.close() }
        }
        if (state.settings) AssistantSettings(state.store, state.transport, onDismiss = { state.settings = false }, onReady = { state.settings = false; state.show(); if (state.draft.isNotBlank()) state.ask(state.draft) })
    }
}

/** The panel makes its own room for the keyboard: the system must not push the whole window up as well. */
@Composable
private fun KeyboardOverPage() {
    val window = androidx.activity.compose.LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val before = window.attributes.softInputMode
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { window.setSoftInputMode(before) }
    }
}

@Composable
private fun AssistantPanel(state: AssistantState, modifier: Modifier) = BoxWithConstraints(modifier.background(FolioColors.Surface).testTag("chat-panel"), contentAlignment = Alignment.BottomCenter) {
    // Over the keyboard of a phone on its side there is room for the field alone.
    if (maxHeight < 170.dp) Composer(state) else WholePanel(state, if (maxHeight < 360.dp) 92.dp else 132.dp)
}

@Composable
private fun WholePanel(state: AssistantState, pad: Dp) = Column(Modifier.fillMaxSize()) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.chat_title), Modifier.weight(1f), color = ChromeInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (state.entries.isNotEmpty()) InkToolButton(InkIcon.Add, stringResource(R.string.chat_new), state::clear, buttonSize = 48.dp, tag = "chat-new")
        Box {
            InkToolButton(InkIcon.More, stringResource(R.string.chat_more), { menu = true }, buttonSize = 48.dp, tag = "chat-more")
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.chat_settings)) }, { menu = false; state.settings = true }, Modifier.testTag("chat-settings"))
                val report = LocalContext.current; val reported = stringResource(R.string.chat_reported)
                DropdownMenuItem({ Text(stringResource(R.string.chat_report)) }, { menu = false
                    if (state.report()) android.widget.Toast.makeText(report, reported, android.widget.Toast.LENGTH_LONG).show()
                    else runCatching { report.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(FolioLinks.ISSUES))) } }, enabled = state.entries.any { it is ChatEntry.Answer })
            }
        }
        InkToolButton(InkIcon.Close, stringResource(R.string.chat_close), state::close, buttonSize = 48.dp, tag = "chat-close")
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeLine))
    if (state.entries.isEmpty()) Beginning(state, Modifier.weight(1f).fillMaxWidth()) else Conversation(state, Modifier.weight(1f).fillMaxWidth())
    Box(Modifier.fillMaxWidth().height(1.dp).background(ChromeLine))
    Composer(state, pad)
}

/** Before the first question: three things to ask for here, one tap each. */
@Composable
private fun Beginning(state: AssistantState, modifier: Modifier) = LazyColumn(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically), contentPadding = PaddingValues(vertical = 12.dp)) {
    val ideas = when { state.forCards -> emptyList()
        state.desk.book != null -> listOf(R.string.chat_idea_explain, R.string.chat_idea_cards, R.string.chat_idea_summary)
        state.desk.open?.look?.invoke()?.let { it.strokes.isNotEmpty() || it.texts.isNotEmpty() || it.images.isNotEmpty() || it.blocks.isNotEmpty() } == true -> listOf(R.string.chat_idea_cards, R.string.chat_idea_chart, R.string.chat_idea_explain)
        else -> listOf(R.string.chat_idea_topic, R.string.chat_idea_plan) }
    items(ideas) { idea ->
        val text = stringResource(idea)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, ChromeLine, RoundedCornerShape(12.dp)).clickable(role = Role.Button) { state.ask(text) }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp).testTag("chat-idea"), contentAlignment = Alignment.CenterStart) {
            Text(text, color = ChromeInk, fontSize = 15.sp)
        }
    }
}

@Composable
private fun Conversation(state: AssistantState, modifier: Modifier) {
    val list = rememberLazyListState(); val last = state.entries.lastOrNull()
    // It follows the answer, but not from under someone who is reading further up.
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list.isScrollInProgress) { if (!list.isScrollInProgress) follow = !list.canScrollForward }
    LaunchedEffect(state.entries.count { it is ChatEntry.Question }) { follow = true }
    LaunchedEffect(state.entries.size, (last as? ChatEntry.Answer)?.text?.length, state.working) { if (follow) list.scrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0), 10_000) }
    LazyColumn(modifier.padding(horizontal = 16.dp), list, contentPadding = PaddingValues(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(state.entries) { entry ->
            when (entry) {
                is ChatEntry.Question -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    Text(entry.text, Modifier.padding(start = 40.dp).background(FolioColors.AccentSoft, RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)).padding(horizontal = 14.dp, vertical = 10.dp), color = ChromeInk, fontSize = 15.sp, lineHeight = 21.sp)
                }
                is ChatEntry.Answer -> Column { SelectionContainer { Text(remember(entry.text) { simpleMarkdown(entry.text.trim()) }, Modifier.fillMaxWidth().testTag("chat-answer"), color = ChromeInk, fontSize = 15.sp, lineHeight = 22.sp) }
                    // Worth keeping: longer than "Done", and not on the page yet.
                    if (state.working == null && state.desk.open != null && !entry.written && entry.text.length > 80) TextButton({ state.writeOnPage(entry) }, Modifier.testTag("chat-write"), contentPadding = PaddingValues(0.dp)) {
                        InkSymbol(InkIcon.Pen, Modifier.size(18.dp), MaterialTheme.colorScheme.primary); Text(stringResource(R.string.chat_write), Modifier.padding(start = 8.dp))
                    } }
                is ChatEntry.Done -> DoneRow(state, entry)
                is ChatEntry.Problem -> ProblemRow(state, entry)
            }
        }
        state.working?.let { tool -> item {
            Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("chat-working"), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
                Text(stringResource(workingLabel(tool)), Modifier.padding(start = 10.dp), color = ChromeMuted, fontSize = 14.sp)
            }
        } }
        if (state.working == null && state.spent.total > 0) item { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.chat_tokens, state.spent.total, state.spent.total), color = ChromeMuted, fontSize = 12.sp) }
    }
}

private fun workingLabel(tool: String) = when (tool) {
    "read_pages", "look_at_page", "list_library", "find" -> R.string.chat_doing_reading
    "read_book" -> R.string.chat_doing_book
    "write" -> R.string.chat_doing_writing
    "draw_chart" -> R.string.chat_doing_chart
    "make_cards" -> R.string.chat_doing_cards
    else -> R.string.chat_doing_thinking
}

@Composable
private fun DoneRow(state: AssistantState, entry: ChatEntry.Done) = Row(Modifier.fillMaxWidth().background(FolioColors.SurfaceRaised, RoundedCornerShape(12.dp)).heightIn(min = 48.dp).padding(start = 12.dp).testTag("chat-done"), verticalAlignment = Alignment.CenterVertically) {
    InkSymbol(InkIcon.Check, Modifier.size(18.dp), MaterialTheme.colorScheme.primary)
    Text(if (entry.taken) stringResource(R.string.chat_done_undo) else entry.text, Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp), color = ChromeInk, fontSize = 14.sp)
    when (val offer = entry.offer) {
        is AssistantOffer.Undo -> if (!entry.taken && state.working == null && state.canUndo(offer)) TextButton({ state.take(entry) }, Modifier.testTag("chat-undo")) { Text(stringResource(R.string.chat_undo)) }
        is AssistantOffer.Open -> if (state.desk.show != null || state.isOpen(offer)) TextButton({ state.take(entry) }, Modifier.testTag("chat-open")) { Text(stringResource(if (state.isOpen(offer)) R.string.chat_review else R.string.chat_open)) }
        AssistantOffer.Leave, null -> Unit
    }
}

@Composable
private fun ProblemRow(state: AssistantState, entry: ChatEntry.Problem) = Column(Modifier.fillMaxWidth().background(FolioColors.DangerContainer, RoundedCornerShape(12.dp)).padding(start = 14.dp, end = 6.dp, top = 12.dp).testTag("chat-problem")) {
    Text(stringResource(problemText(entry.trouble)), color = FolioColors.OnDangerContainer, fontSize = 14.sp, lineHeight = 20.sp)
    if (entry.detail.isNotBlank() && entry.trouble in setOf(Trouble.Other, Trouble.Model, Trouble.Money)) Text(entry.detail, Modifier.padding(top = 4.dp), color = FolioColors.OnDangerContainer, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    Row(Modifier.align(Alignment.End)) {
        if (entry.trouble in setOf(Trouble.Key, Trouble.Model, Trouble.Money)) TextButton({ state.settings = true }) { Text(stringResource(R.string.chat_settings)) }
        if (entry.question.isNotEmpty()) TextButton({ state.ask(entry.question) }, Modifier.testTag("chat-again")) { Text(stringResource(R.string.chat_again)) }
    }
}

internal fun problemText(trouble: Trouble) = when (trouble) {
    Trouble.Key -> R.string.chat_error_key; Trouble.Model -> R.string.chat_error_model; Trouble.Limit -> R.string.chat_error_limit; Trouble.Money -> R.string.chat_error_money
    Trouble.Offline -> R.string.chat_error_offline; Trouble.Busy -> R.string.chat_error_busy; Trouble.Refused -> R.string.chat_error_refused; Trouble.TooLong -> R.string.chat_error_long; Trouble.Page -> R.string.chat_error_page; Trouble.Other -> R.string.chat_error_other
}

/** The little Markdown models write whatever they are told: bold words, lists and titles. */
internal fun simpleMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    text.lines().forEachIndexed { index, raw ->
        if (index > 0) append('\n')
        val title = Regex("^#{1,6}\\s+").find(raw); val line = raw.removePrefix(title?.value.orEmpty()).replace(Regex("^(\\s*)[*-]\\s+"), "$1•  ")
        val parts = line.split("**")
        // An unfinished pair is shown as it is, as while it is still being written.
        parts.forEachIndexed { at, part -> if (title != null || at % 2 == 1 && at < parts.lastIndex) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(part) } else append((if (at % 2 == 1) "**" else "") + part) }
    }
}

/** Where a request is written: by hand first. The keyboard is one tap away, and the last way used comes back. */
@Composable
private fun Composer(state: AssistantState, pad: Dp = 92.dp) {
    val preferences = LocalContext.current.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE)
    var typing by remember { mutableStateOf(preferences.getBoolean("chatTyping", false)) }
    fun change(value: Boolean) { typing = value; preferences.edit().putBoolean("chatTyping", value).apply() }
    if (typing) TypedRequest(state) { change(false) } else WrittenRequest(state, pad) { change(true) }
}

@Composable
private fun SendButton(state: AssistantState, enabled: Boolean, onSend: () -> Unit) {
    val busy = state.working != null; val label = stringResource(if (busy) R.string.chat_stop else R.string.chat_send); val lit = busy || enabled
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = lit, role = Role.Button) { if (busy) state.stop() else onSend() }.testTag(if (busy) "chat-stop" else "chat-send").semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp).background(if (lit) MaterialTheme.colorScheme.primary else FolioColors.Tile, CircleShape), contentAlignment = Alignment.Center) {
            InkSymbol(if (busy) InkIcon.WebStop else InkIcon.Send, Modifier.size(20.dp), if (lit) MaterialTheme.colorScheme.onPrimary else FolioColors.Disabled)
        }
    }
}

@Composable
private fun TypedRequest(state: AssistantState, onPen: () -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
    val focus = remember { FocusRequester() }
    InkToolButton(InkIcon.Pen, stringResource(R.string.chat_by_hand), onPen, buttonSize = 48.dp, tag = "chat-by-hand")
    BasicTextField(state.draft, { state.draft = it.take(4_000) }, Modifier.weight(1f).focusRequester(focus).testTag("chat-field"), textStyle = TextStyle(color = ChromeInk, fontSize = 15.sp, lineHeight = 21.sp), maxLines = 5, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { state.ask(state.draft) }), decorationBox = { field ->
            Box(Modifier.background(FolioColors.SurfaceRaised, RoundedCornerShape(24.dp)).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 13.dp), contentAlignment = Alignment.CenterStart) { if (state.draft.isEmpty()) Text(stringResource(if (state.forCards) R.string.chat_topic_hint else R.string.chat_type_hint), color = ChromeMuted, fontSize = 15.sp); field() }
        })
    SendButton(state, state.draft.isNotBlank()) { state.ask(state.draft) }
}

/** A strip of paper: what is written on it is read on the device when the pen rests, shown over it, and sent with a tap. */
@Composable
private fun WrittenRequest(state: AssistantState, height: Dp, onType: () -> Unit) = Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
    val context = LocalContext.current; val preferences = remember { context.getSharedPreferences("editor", android.content.Context.MODE_PRIVATE) }
    val pen = rememberBrushPresetsState(preferences, "chat").options.first()
    var strokes by remember { mutableStateOf(emptyList<InkStroke>()) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // The strip follows the theme, as the paper of a new note does; dark paper turns the pen's black light.
    val paper = PagePaper.stored(NewNoteMemory().startColour(FolioColors.dark))
    var reading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf(false) }
    suspend fun read(): String {
        if (strokes.isEmpty() || size.width == 0) return ""
        // The strip is wide and low; the reader of handwriting takes a page's proportions.
        val shape = size.height.toFloat() / size.width * 600f / 960f; val first = HandwritingRecognizer.language(context); val second = HandwritingRecognizer.secondLanguage(context)
        return HandwritingLayout.lines(strokes.map { s -> s.copy(points = s.points.map { it.copy(y = it.y * shape) }) }).mapNotNull { line -> readLine(line, first, second) { ink, language -> HandwritingRecognizer.recognize(ink, language).firstOrNull() } }.joinToString(" ")
    }
    LaunchedEffect(strokes) {
        problem = false
        if (strokes.isEmpty()) { reading = false; return@LaunchedEffect }
        delay(READ_AFTER); reading = true
        try { state.draft = read(); problem = state.draft.isBlank() } catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { problem = true } finally { reading = false }
    }
    fun send() { state.ask(state.draft); strokes = emptyList() }
    val busy = reading || state.reading
    if (state.draft.isNotBlank() || busy || problem) Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 4.dp).testTag("chat-reading"), verticalAlignment = Alignment.CenterVertically) {
        Text(when { problem -> stringResource(R.string.chat_not_read); state.draft.isNotBlank() -> state.draft; else -> stringResource(R.string.chat_reading_ink) },
            Modifier.weight(1f).clickable(enabled = state.draft.isNotBlank(), onClickLabel = stringResource(R.string.chat_by_keyboard)) { onType() }, color = if (state.draft.isNotBlank() && !problem) ChromeInk else ChromeMuted, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(height).clip(RoundedCornerShape(12.dp)).border(1.dp, ChromeLine, RoundedCornerShape(12.dp)).onSizeChanged { size = it }.testTag("chat-pad")) {
            AndroidView({ InkCanvasView(it) { ink -> strokes = ink } }, Modifier.fillMaxSize(), update = { view ->
                view.onStrokesChanged = { strokes = it }
                view.paperColor = paper; view.brush = pen; view.threshold = preferences.getFloat("threshold", defaultPressureProfile.threshold)
                view.fingerDrawing = true; view.pinchToZoomEnabled = false; view.layers = PadLayers; view.activeLayerId = PadLayers.first().id
                if (!view.hasPendingEdits) view.strokes = strokes
            })
            if (strokes.isEmpty()) Text(stringResource(if (state.forCards) R.string.chat_topic_hint else R.string.chat_write_hint), Modifier.align(Alignment.Center).padding(12.dp), color = ChromeMuted, fontSize = 15.sp, maxLines = 2)
            else Box(Modifier.align(Alignment.TopEnd)) { InkToolButton(InkIcon.Close, stringResource(R.string.chat_clear_ink), { strokes = emptyList(); state.draft = "" }, buttonSize = 40.dp, tag = "chat-clear-ink") }
        }
        Column(Modifier.padding(start = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            InkToolButton(InkIcon.Keyboard, stringResource(R.string.chat_by_keyboard), onType, buttonSize = 48.dp, tag = "chat-by-keyboard")
            SendButton(state, state.draft.isNotBlank() && !busy, ::send)
        }
    }
}

private const val READ_AFTER = 700L
private val PadLayers = listOf(InkLayer(id = "ink", name = "Layer 1"))
