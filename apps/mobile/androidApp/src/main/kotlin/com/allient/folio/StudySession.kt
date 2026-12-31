package com.allient.folio

import com.allient.folio.home.examsOf
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * The study session under way and the length the person likes, kept in the `study` preferences so a session survives the
 * app being closed. One object for the process: the library, the editor and the reader (its own activity) show one clock.
 */
internal class StudyStore private constructor(context: Context) {
    private val preferences = context.getSharedPreferences("study", Context.MODE_PRIVATE)

    var run: StudyRun? by mutableStateOf(preferences.getString("run", null)?.let(StudyRun::decode))
        private set
    var length: Int by mutableIntStateOf(preferences.getInt("length", StudyPlan.DEFAULT_LENGTH).takeIf { it in StudyPlan.lengths } ?: StudyPlan.DEFAULT_LENGTH)
        private set

    /** The person's own list and the notebooks whose cards they left out. */
    var choice: StudyChoice by mutableStateOf(StudyChoice.decode(preferences.getString("choice", "").orEmpty()))
        private set
    fun choose(value: StudyChoice) { choice = value; preferences.edit().putString("choice", value.encode()).apply() }

    /** Whether the person has seen how Study works. */
    /** The example notebook that was made on this device, or "" before; "-" when the person closed the offer. */
    var example: String by mutableStateOf(preferences.getString("example", "").orEmpty())
        private set
    fun keepExample(id: String) { example = id; preferences.edit().putString("example", id).apply() }

    /** The notebooks new cards were written in on this device: one without a folder, and one for each folder with an exam. */
    val cardNotes: Set<String> get() = preferences.getStringSet("card-notes", null).orEmpty()
    fun keepCardNote(id: String) = preferences.edit().putStringSet("card-notes", cardNotes + id).apply()

    /** The notebook the Study screen opened to make cards in, until its editor has started. */
    var makingCardsIn: String? by mutableStateOf(null)

    fun update(value: StudyRun?) {
        run = value
        preferences.edit().apply { if (value == null) remove("run") else putString("run", value.encode()) }.apply()
    }

    fun chooseLength(minutes: Int) { length = minutes; preferences.edit().putInt("length", minutes).apply() }

    companion object {
        @Volatile private var instance: StudyStore? = null
        fun get(context: Context): StudyStore = instance ?: synchronized(this) { instance ?: StudyStore(context.applicationContext).also { instance = it } }
    }
}

/** The bar of the running session, or nothing. [onNext] is called after the store moved on (its run is null after the last step). */
@Composable
internal fun StudySessionBar(store: StudyStore, onNext: () -> Unit, modifier: Modifier = Modifier) {
    val run = store.run ?: return
    SessionBar(run, System::currentTimeMillis, store::update, onNext = { store.update(run.next(System.currentTimeMillis())); onNext() }, onEnd = { store.update(null) }, modifier)
}

/** The day, kept right when the app comes back after midnight. */
@Composable
internal fun rememberStudyToday(): Int {
    var today by remember { mutableIntStateOf(studyToday()) }
    LifecycleResumeEffect(Unit) { today = studyToday(); onPauseOrDispose {} }
    return today
}

/** What every notebook has to review on [today]; notebooks without cards are left out. */
internal fun studyCards(notebooks: List<Notebook>, today: Int): List<CardCount> = notebooks.mapNotNull { note ->
    if (note.deletedAt > 0) return@mapNotNull null
    var total = 0; var due = 0; var next = 0
    for (page in note.pages) for (block in page.blocks) if (block.kind == InkBlock.Cover) {
        total++
        val review = SpacedRepetition.decode(block.review)
        if (SpacedRepetition.isDue(review, today)) due++ else if (review != null && (next == 0 || review.due < next)) next = review.due
    }
    if (total == 0) null else CardCount(note.id, note.title, note.folderId, due, total - due, total, next)
}

/** One card to ask: a cover on a page of a notebook. */
internal data class StudyCard(val notebookId: String, val pageId: String, val coverId: String) {
    fun encode() = "$notebookId|$pageId|$coverId"
    companion object { fun decode(text: String) = text.split('|').takeIf { it.size == 3 }?.let { StudyCard(it[0], it[1], it[2]) } }
}

/** The due cards of [notebooks] (of one of them with [only]), notebook by notebook, the fullest first. */
internal fun studyQueue(notebooks: List<Notebook>, today: Int, only: String? = null): List<StudyCard> {
    val live = notebooks.associateBy { it.id }
    return StudyPlan.order(studyCards(notebooks, today)).filter { only == null || it.notebookId == only }.flatMap { count ->
        SpacedRepetition.queue(flashcards(live.getValue(count.notebookId)), { SpacedRepetition.decode(it.second.review) }, today).map { StudyCard(count.notebookId, it.first.id, it.second.id) }
    }
}

/** Where a card's page lies behind its box: the page's size in pixels and the point of it at the box's top left corner. */
internal data class CardView(val pageWidth: Float, val pageHeight: Float, val left: Float, val top: Float)

/**
 * Shows the covered part large enough to read with what stands around it. A page is never narrower than the card and
 * never runs out inside it; an infinite canvas has no edges to keep to.
 */
internal fun cardView(cover: InkBlock, width: Float, height: Float, pageRatio: Float, infinite: Boolean, maxZoom: Float, room: CardPaper.Room? = null): CardView {
    // A card written on card paper is shown alone and whole.
    if (room != null) {
        val tall = (room.bottom - room.top + 2 * CardPaper.AROUND) * pageRatio
        val pageWidth = minOf(width, height / tall); val pageHeight = pageWidth * pageRatio
        return CardView(pageWidth, pageHeight, (pageWidth - width) / 2, (room.top - CardPaper.AROUND) * pageHeight - (height - tall * pageWidth) / 2)
    }
    // On a page every card has the same size, unless its cover would not fit; on a canvas things have any size.
    val zoom = if (infinite) (.44f / cover.width.coerceAtLeast(.02f)).coerceIn(.1f, maxOf(4f, maxZoom)) else (.8f / cover.width.coerceAtLeast(.02f)).coerceIn(1f, maxZoom)
    val pageWidth = width * zoom; val pageHeight = pageWidth * pageRatio
    // What is asked usually starts at the left of its answer, so that side is never cut close.
    val centred = (cover.x + cover.width / 2) * pageWidth - width / 2
    val left = if (infinite) centred else minOf(centred, (cover.x - .06f) * pageWidth)
    val top = (cover.y + cover.height / 2) * pageHeight - height / 2
    return if (infinite) CardView(pageWidth, pageHeight, left, top)
        else CardView(pageWidth, pageHeight, left.coerceIn(0f, maxOf(0f, pageWidth - width)), if (pageHeight <= height) (pageHeight - height) / 2 else top.coerceIn(0f, pageHeight - height))
}

/**
 * How far a card's page is enlarged at most: as wide as a tablet shows it, so words can be read on a phone. The size of
 * a cover must not change it much, or every card jumps and a small cover pushes its own question off the screen.
 */
internal fun cardZoom(boxDp: Float): Float = (600f / boxDp.coerceAtLeast(1f)).coerceAtMost(1.6f).let { if (it < 1.15f) 1f else it }

/** The part of [page] behind a card, drawn off the main thread; null until it is ready. */
@Composable
internal fun rememberCardPicture(page: NotebookPage, view: CardView?, box: IntSize): android.graphics.Bitmap? {
    val filesDir = LocalContext.current.filesDir
    val paths = page.images.map { it.path }
    var images by remember(paths) { mutableStateOf<Map<String, android.graphics.Bitmap>>(emptyMap()) }
    DisposableEffect(paths, filesDir) {
        val cancel = NotebookImageStore.preload(page.images, filesDir, maxPixels = 2 * 1024 * 1024) { images = it }
        onDispose(cancel)
    }
    // Ratings change the page object but not what it looks like, so the picture is kept by what is drawn.
    val content = listOf(page.id, page.strokes, page.texts, page.images, page.blocks.filter { it.kind != InkBlock.Cover }, page.layers, page.paperColor, page.template, view, box)
    var picture by remember(page.id, view, box) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(content, images) {
        if (view == null || box.width <= 0 || box.height <= 0) return@LaunchedEffect
        if (!images.keys.containsAll(paths)) kotlinx.coroutines.delay(1200)
        picture = ThumbnailCache.renderCard(page, view, box.width, box.height, filesDir, images)
    }
    return picture
}

/** The next due card of [notebook] as it will be asked, small: the pile on Today. */
@Composable
internal fun CardPreview(notebook: Notebook, today: Int, modifier: Modifier) {
    val card = remember(notebook, today) { studyQueue(listOf(notebook), today).firstOrNull() }
    val page = notebook.pages.firstOrNull { it.id == card?.pageId } ?: return
    val asked = page.blocks.firstOrNull { it.id == card?.coverId } ?: return
    var box by remember { mutableStateOf(IntSize.Zero) }
    val view = if (box.width == 0) null else cardView(asked, box.width.toFloat(), box.height.toFloat(), notebook.pageRatio, notebook.infiniteCanvas, 1.8f, CardPaper.room(page, asked))
    val picture = rememberCardPicture(page, view, box)
    Canvas(modifier.onSizeChanged { box = it }) {
        drawIntoCanvas { canvas -> picture?.let { canvas.nativeCanvas.drawBitmap(it, 0f, 0f, null) } }
        if (picture != null && view != null) drawCardCovers(page, asked.id, view, 1f, cardPaper(notebook, page))
    }
}

/** The paper a card lies on. */
internal fun cardPaper(note: Notebook, page: NotebookPage) = androidx.compose.ui.graphics.Color(PagePaper.argb(if (note.infiniteCanvas) InfinitePaper.parse(page.template)?.color.orEmpty() else page.paperColor))

/** Height over width of this notebook's pages. */
internal val Notebook.pageRatio: Float get() = widePageAspect ?: 1.6f

/** A day as people say it: today and yesterday by name, the last week by weekday, then the date. In the app's language. */
internal fun friendlyDate(time: Long, now: Long): String {
    val zone = java.time.ZoneId.systemDefault(); val locale = java.util.Locale.getDefault()
    val day = java.time.Instant.ofEpochMilli(time).atZone(zone).toLocalDate(); val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val ago = java.time.temporal.ChronoUnit.DAYS.between(day, today)
    if (ago in 0..1) android.icu.text.RelativeDateTimeFormatter.getInstance(android.icu.util.ULocale.forLocale(locale))
        .format(if (ago == 0L) android.icu.text.RelativeDateTimeFormatter.Direction.THIS else android.icu.text.RelativeDateTimeFormatter.Direction.LAST, android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit.DAY)
        .let { return it.replaceFirstChar { c -> c.titlecase(locale) } }
    val pattern = when { ago in 2..6 -> "EEEE"; day.year == today.year -> "dMMM"; else -> "dMMMy" }
    return day.format(java.time.format.DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, pattern), locale)).replaceFirstChar { it.titlecase(locale) }
}

/** [notebooks] with the cards of folders that got an exam, or were moved into one with an exam, brought forward, so none waits until after it. */
internal fun beforeNewExams(notebooks: List<Notebook>, before: List<com.allient.folio.home.NoteFolder>, after: List<com.allient.folio.home.NoteFolder>, today: Int): List<Notebook> = notebooks.map { note ->
    val exams = after.examsOf(note.folderId, today) - before.examsOf(note.folderId, today).toSet()
    if (exams.isEmpty()) return@map note
    fun moved(block: InkBlock): InkBlock {
        val latest = exams.mapNotNull { SpacedRepetition.forNewExam(it, today, block.id) }.minOrNull() ?: return block
        val review = SpacedRepetition.decode(block.review)?.takeIf { block.kind == InkBlock.Cover } ?: return block
        return SpacedRepetition.broughtForward(review, latest).let { if (it == review) block else block.copy(review = SpacedRepetition.encode(it)) }
    }
    if (note.pages.none { page -> page.blocks.any { moved(it) !== it } }) note else note.copy(pages = note.pages.map { page -> page.copy(blocks = page.blocks.map(::moved)) })
}

/** The example notebook of Study in the app's language, in handwriting. */
internal fun studyExample(context: Context, resources: android.content.res.Resources, dark: Boolean): Notebook {
    fun text(id: Int) = resources.getString(id)
    fun asked(questions: Int, answers: Int) = resources.getStringArray(questions).zip(resources.getStringArray(answers))
    val words = StudyExample.Words(text(R.string.study_example_title), text(R.string.study_example_title), asked(R.array.study_example_questions, R.array.study_example_answers), text(R.string.study_example_planet_question), text(R.string.study_example_planet),
        text(R.string.study_example_turn), resources.getString(R.string.study_example_turn_hint, text(R.string.study_example_try)), asked(R.array.study_example_turn_questions, R.array.study_example_turn_answers),
        text(R.string.study_example_wrong), resources.getString(R.string.study_example_wrong_hint, text(R.string.editor_rail_study), text(R.string.mistake_save)),
        text(R.string.study_example_exercise), text(R.string.study_example_answer), text(R.string.study_example_solution))
    return StudyExample.notebook(words, dark, fontCovering(context, words.heading, FontChoice(hand = HandFont.PatrickHand)).storedFiles(context))
}
