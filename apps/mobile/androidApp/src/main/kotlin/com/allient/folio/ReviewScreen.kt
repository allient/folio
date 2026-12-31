package com.allient.folio

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.allient.folio.SpacedRepetition.Grade

/** Other hidden parts of a card's page: there, but not what is asked, so they stay close to the paper. */
private fun otherCover(paper: Color) = lerp(paper, if (paper.luminance() < .4f) Color.White else Color.Black, .1f)

/** Draws the covers of [page] over its picture: the asked one in marker yellow, [asked] opaque, and the rest in grey. */
internal fun DrawScope.drawCardCovers(page: NotebookPage, asked: String, view: CardView, opacity: Float, paper: Color) {
    val hidden = page.layers.filterNot { it.visible }.map { it.id }.toSet(); val others = otherCover(paper)
    page.blocks.filter { it.kind == InkBlock.Cover && (it.layerId !in hidden || it.id == asked) }.sortedBy { it.id == asked }.forEach { cover ->
        val at = Offset(cover.x * view.pageWidth - view.left, cover.y * view.pageHeight - view.top)
        val size = Size(cover.width * view.pageWidth, cover.height * view.pageHeight)
        val corner = CornerRadius(minOf(4.dp.toPx(), size.minDimension / 4))
        if (cover.id != asked) drawRoundRect(others, at, size, corner)
        else {
            if (opacity > 0f) drawRoundRect(FolioColors.Marker.copy(alpha = opacity), at, size, corner)
            if (opacity < 1f) drawRoundRect(FolioColors.Marker, at, size, corner, style = Stroke(3.dp.toPx()))
        }
    }
}

/** What to put back when a rating is undone. */
private data class Rated(val card: StudyCard, val review: String, val again: Boolean)

/**
 * Asks the due cards one after another, whatever notebook they are in. A card is the page itself, zoomed to the covered
 * part, so the answer is remembered where it was written. Tap the card or Show answer, then say how it went; each rating
 * says when the card comes back. Space shows the answer, 1 to 4 rate it and Z takes the last rating back.
 */
@Composable
internal fun ReviewScreen(
    notebooks: List<Notebook>, today: Int, only: String?,
    /** Stores a card's next review ("" for never reviewed). */
    onReview: (StudyCard, String) -> Unit,
    onOpenPage: (StudyCard) -> Unit, onClose: () -> Unit,
    /** What leads on once every card was asked: the next step of a session, or back. */
    doneLabel: String, onDone: () -> Unit,
    /** The exams of a notebook's folder: its cards come back before them. */
    examsOf: (Notebook) -> List<Int>,
    /** In a session its own bar has the way out, so this screen shows no second one. */
    inSession: Boolean,
    /** After the example: makes a card oneself. */
    onMakeOne: (() -> Unit)? = null,
    /** Offers the daily reminder at the end while it is off. */
    reminder: com.allient.folio.home.ReminderHost? = null,
) {
    var queueText by rememberSaveable { mutableStateOf(studyQueue(notebooks, today, only).map { it.encode() }) }
    var total by rememberSaveable { mutableIntStateOf(queueText.size) }
    var asked by rememberSaveable { mutableIntStateOf(1) }
    var shown by rememberSaveable { mutableStateOf(false) }
    var history by remember { mutableStateOf(emptyList<Rated>()) }
    val paperChoice = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("study", android.content.Context.MODE_PRIVATE)
    var chosenPaper by remember { mutableStateOf(if (paperChoice.contains("review-paper")) paperChoice.getBoolean("review-paper", false) else null) }
    // How many cards there were, and those forgotten so far (one entry each time).
    val cards = rememberSaveable { queueText.size }
    var forgotten by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // A card whose cover, page or notebook is gone is passed over.
    fun find(card: StudyCard): Triple<Notebook, NotebookPage, InkBlock>? {
        val note = notebooks.firstOrNull { it.id == card.notebookId && it.deletedAt == 0L } ?: return null
        val page = note.pages.firstOrNull { it.id == card.pageId } ?: return null
        return Triple(note, page, page.blocks.firstOrNull { it.id == card.coverId } ?: return null)
    }
    val queue = queueText.mapNotNull(StudyCard::decode).filter { find(it) != null }
    val card = queue.firstOrNull()
    val current = card?.let(::find)
    // Cards written by hand are answered by hand, until the person says otherwise.
    val paper = chosenPaper ?: (current != null && current.second.template == CardPaper.ID)

    fun latest() = current?.let { (note, _, cover) -> SpacedRepetition.beforeExam(examsOf(note), today, cover.id) }
    fun rate(grade: Grade) {
        val here = card ?: return; val cover = current?.third ?: return
        if (!shown) return
        history = (history + Rated(here, cover.review, grade == Grade.Again)).takeLast(50)
        onReview(here, SpacedRepetition.encode(SpacedRepetition.next(SpacedRepetition.decode(cover.review), grade, today, latest())))
        // Again asks the card once more at the end.
        queueText = (queue.drop(1) + if (grade == Grade.Again) listOf(here) else emptyList()).map { it.encode() }
        if (grade == Grade.Again) { total += 1; forgotten = forgotten + here.encode() }
        asked += 1; shown = false
    }
    fun undo() {
        val last = history.lastOrNull() ?: return
        history = history.dropLast(1)
        onReview(last.card, last.review)
        queueText = (listOf(last.card) + if (last.again) queue.dropLast(1) else queue).map { it.encode() }
        if (last.again) { total -= 1; forgotten = forgotten - last.card.encode() }
        asked -= 1; shown = true
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(FolioColors.Background).focusRequester(focus).focusable().onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (event.key) {
            Key.Spacebar, Key.Enter -> { if (card != null) shown = true; true }
            Key.One -> { rate(Grade.Again); true }
            Key.Two -> { rate(Grade.Hard); true }
            Key.Three -> { rate(Grade.Good); true }
            Key.Four -> { rate(Grade.Easy); true }
            Key.Z -> { undo(); true }
            else -> false
        }
    }.testTag("review-screen")) {
        val wide = maxWidth >= 720.dp && maxHeight >= 480.dp
        CompositionLocalProvider(LocalIndication provides PressIndication) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val closeLabel = stringResource(R.string.review_close)
                if (!inSession) IconButton(onClose, Modifier.size(48.dp).testTag("review-close").semantics { contentDescription = closeLabel }) { LucideGlyph(FolioIcons.Close, Modifier.size(22.dp), FolioColors.Ink) }
                val place = current?.let { (note, page, _) -> if (note.infiniteCanvas) note.title else stringResource(R.string.review_place, note.title, note.pages.indexOf(page) + 1) }.orEmpty()
                Column(Modifier.weight(1f).padding(start = if (inSession) 12.dp else 6.dp)) {
                    if (card != null) Text(place, color = FolioColors.Ink, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (card != null) Text(stringResource(R.string.review_place_of, asked.coerceAtMost(total), total), Modifier.testTag("review-position"), color = FolioColors.Muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1)
                }
                if (card != null) QuietAction(FolioIcons.Pencil, stringResource(R.string.review_paper), wide, "review-paper-toggle") { chosenPaper = !paper; paperChoice.edit().putBoolean("review-paper", !paper).apply() }
                if (history.isNotEmpty()) QuietAction(FolioIcons.Undo, stringResource(R.string.review_undo), wide, "review-undo", ::undo)
                if (card != null) QuietAction(FolioIcons.Notebook, stringResource(R.string.review_open_page), wide, "review-open-page") { onOpenPage(card) }
            }
            if (card == null) Finished(cards - forgotten.distinct().size, cards, doneLabel, onDone, Modifier.weight(1f).fillMaxWidth(), onMakeOne,
                next = remember(notebooks, today) { StudyPlan.nextDue(studyCards(notebooks, today)) }?.let { it - today }?.takeIf { it > 0 }, reminder = reminder.takeIf { !inSession && onMakeOne == null })
            else {
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CardAndPaper(paper, asked, Modifier.weight(1f).fillMaxWidth()) { place -> AnimatedContent(card to asked, place, transitionSpec = {
                        // The answered card leaves to the side it is filed on; undoing brings it back from there.
                        val direction = if (targetState.second >= initialState.second) 1 else -1
                        (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 8 * direction } + fadeIn(tween(200, 60))) togetherWith
                            (slideOutHorizontally(tween(200)) { -it / 6 * direction } + fadeOut(tween(140)))
                    }, label = "card") { (shownCard, number) ->
                        val found = find(shownCard)
                        if (found != null) BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            val cardWidth = if (wide) minOf(maxWidth, 920.dp, maxHeight * 1.5f) else maxWidth
                            Card(found.first, found.second, found.third, revealed = shown && number == asked, onShow = { shown = true },
                                CardPaper.room(found.second, found.third)?.let { room ->
                                    val tall = (room.bottom - room.top + 2 * CardPaper.AROUND) * found.first.pageRatio
                                    Modifier.align(Alignment.Center).width(minOf(cardWidth, maxHeight / tall)).aspectRatio(1 / tall)
                                } ?: Modifier.width(cardWidth).fillMaxHeight())
                        }
                    } }
                    Text(stringResource(if (shown) R.string.study_example_remembered else R.string.study_example_ask), Modifier.padding(top = 18.dp).testTag("review-prompt"), color = FolioColors.Ink, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    // What the days on the buttons mean. The line keeps its room, so the card stays where it is when the answer shows.
                    Text(if (shown) stringResource(R.string.review_comes_back) else "", Modifier.padding(top = 2.dp), color = FolioColors.Muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 1)
                    Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = if (wide) 32.dp else 20.dp).height(68.dp), contentAlignment = Alignment.Center) {
                        if (!shown) Row(Modifier.height(60.dp).widthIn(min = 176.dp).clickable(role = Role.Button) { shown = true }.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)).padding(horizontal = 24.dp).testTag("review-show"),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.review_show), color = MaterialTheme.colorScheme.onPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        } else Row(Modifier.widthIn(max = 640.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 8.dp)) {
                            val review = current?.third?.let { SpacedRepetition.decode(it.review) }
                            Grade.entries.forEach { grade -> RateButton(grade, SpacedRepetition.interval(review, grade, today, latest()), Modifier.weight(1f)) { rate(grade) } }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun QuietAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, wide: Boolean, tag: String, onClick: () -> Unit) =
    Row(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).testTag(tag).then(if (wide) Modifier else Modifier.semantics { contentDescription = label }).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        LucideGlyph(icon, Modifier.size(22.dp), FolioColors.Ink)
        if (wide) Text(label, Modifier.padding(start = 10.dp), color = FolioColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }

/** The sheet: the page around the asked part. A tap anywhere lifts the marker off it. */
@Composable
private fun Card(note: Notebook, page: NotebookPage, cover: InkBlock, revealed: Boolean, onShow: () -> Unit, modifier: Modifier) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val place = InkBlock(id = cover.id, kind = cover.kind, x = cover.x, y = cover.y, width = cover.width, height = cover.height)
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val view = remember(place, box, note.pageRatio, density) { if (box.width == 0) null else cardView(cover, box.width.toFloat(), box.height.toFloat(), note.pageRatio, note.infiniteCanvas, cardZoom(box.width / density), CardPaper.room(page, cover)) }
    val picture = rememberCardPicture(page, view, box)
    val hiding = remember(cover.id) { Animatable(if (revealed) 0f else 1f) }
    LaunchedEffect(revealed) { hiding.animateTo(if (revealed) 0f else 1f, tween(if (revealed) 220 else 120)) }
    val paper = cardPaper(note, page)
    val description = stringResource(if (revealed) R.string.review_card_shown else R.string.review_card_hidden)
    Canvas(modifier.shadow(14.dp, RoundedCornerShape(4.dp), clip = false, ambientColor = FolioColors.Scrim.copy(alpha = .5f), spotColor = FolioColors.Scrim.copy(alpha = .5f))
        .clip(RoundedCornerShape(4.dp)).background(paper).clickable(remember { MutableInteractionSource() }, indication = null, enabled = !revealed, onClick = onShow)
        .onSizeChanged { box = it }.testTag("review-card").semantics { contentDescription = description; liveRegion = LiveRegionMode.Polite }) {
        if (picture != null && view != null) {
            drawIntoCanvas { it.nativeCanvas.drawBitmap(picture, 0f, 0f, null) }
            drawCardCovers(page, cover.id, view, hiding.value, paper)
        }
    }
}

/** How it went. Forgot and Good are what most answers need, so they stand out; Hard and Easy are quiet beside them. */
@Composable
private fun RateButton(grade: Grade, days: Int, modifier: Modifier, onClick: () -> Unit) {
    val good = grade == Grade.Good; val main = good || grade == Grade.Again; val shape = RoundedCornerShape(16.dp)
    Column(modifier.height(68.dp).clip(shape).background(if (good) MaterialTheme.colorScheme.primary else if (main) FolioColors.Surface else androidx.compose.ui.graphics.Color.Transparent)
        .then(if (main) Modifier else Modifier.border(1.dp, FolioColors.Line, shape)).clickable(role = Role.Button, onClick = onClick).testTag("review-${grade.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val ink = if (good) MaterialTheme.colorScheme.onPrimary else FolioColors.Ink
        Text(stringResource(gradeName(grade)), color = ink, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = if (main) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (days == 0) stringResource(R.string.review_soon) else pluralStringResource(R.plurals.review_days, days, days), color = if (good) ink else FolioColors.Muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Every card asked. */
@Composable
private fun Finished(remembered: Int, cards: Int, label: String, onDone: () -> Unit, modifier: Modifier, onMakeOne: (() -> Unit)?, next: Int?, reminder: com.allient.folio.home.ReminderHost?) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
    LucideGlyph(FolioIcons.Flashcards, Modifier.size(44.dp), FolioColors.Ink)
    Text(stringResource(R.string.review_finished), Modifier.padding(top = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = FolioColors.Ink, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-.4).sp, fontWeight = FontWeight.SemiBold)
    if (cards > 0) Text(stringResource(R.string.review_remembered, remembered, cards), Modifier.padding(top = 6.dp).testTag("review-remembered"), color = FolioColors.Muted, fontSize = 16.sp, lineHeight = 22.sp)
    if (next != null) Text(stringResource(R.string.review_next, pluralStringResource(R.plurals.review_days, next, next)), Modifier.testTag("review-next"), color = FolioColors.Muted, fontSize = 16.sp, lineHeight = 22.sp)
    if (onMakeOne != null) {
        androidx.compose.material3.Button(onMakeOne, Modifier.padding(top = 28.dp).heightIn(min = 56.dp).testTag("review-make-one"), shape = RoundedCornerShape(16.dp)) { Text(stringResource(R.string.study_example_make), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        androidx.compose.material3.TextButton(onDone, Modifier.padding(top = 8.dp).heightIn(min = 48.dp).testTag("review-done")) { Text(label, fontSize = 16.sp) }
    } else Box(Modifier.padding(top = 28.dp).height(56.dp).widthIn(min = 160.dp).clickable(role = Role.Button, onClick = onDone).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)).padding(horizontal = 24.dp).testTag("review-done"), contentAlignment = Alignment.Center) {
        Text(label, color = MaterialTheme.colorScheme.onPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
    // Coming back is what makes cards work, so the reminder is offered here, once the first review is done.
    val offered = remember { reminder != null && reminder.at == null }
    if (offered && reminder != null) {
        if (reminder.at == null) androidx.compose.material3.TextButton({ reminder.onChange(DailyTime.DEFAULT) }, Modifier.padding(top = 8.dp).heightIn(min = 48.dp).testTag("review-remind")) { Text(stringResource(R.string.review_remind), fontSize = 16.sp) }
        else Text(stringResource(R.string.review_reminded, reminder.format(reminder.at!!)), Modifier.padding(top = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = FolioColors.Muted, fontSize = 15.sp)
    }
}
