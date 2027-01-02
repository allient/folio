package com.allient.folio

import android.app.Application
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.allient.folio.assistant.AssistantAgent
import com.allient.folio.assistant.AssistantException
import com.allient.folio.assistant.AssistantListener
import com.allient.folio.assistant.AssistantTransport
import com.allient.folio.assistant.Tokens
import com.allient.folio.assistant.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One line of the conversation as it is shown. */
@Stable
internal sealed class ChatEntry {
    class Question(val text: String) : ChatEntry()
    class Answer : ChatEntry() { var text by mutableStateOf(""); var written by mutableStateOf(false) }
    /** Something the assistant did, with what can be done about it. */
    class Done(val text: String, val offer: AssistantOffer?) : ChatEntry() { var taken by mutableStateOf(false) }
    class Problem(val trouble: Trouble, val detail: String, val question: String) : ChatEntry()
}

/**
 * The conversation with the assistant. It belongs to the activity, not to a note's editor: the assistant may open another
 * note while it works. It is kept in memory only, and gone with the activity.
 */
internal class AssistantState(application: Application) : AndroidViewModel(application) {
    val store = AssistantStore.get(application)
    var open by mutableStateOf(false); private set
    val entries = mutableStateListOf<ChatEntry>()
    /** The tool in use, "" while the model thinks, null when nothing goes on. */
    var working by mutableStateOf<String?>(null); private set
    var spent by mutableStateOf(Tokens()); private set
    /** What was written or typed and not sent yet. */
    var draft by mutableStateOf("")
    var settings by mutableStateOf(false)
    /** The next thing written is the topic of study cards. */
    var forCards by mutableStateOf(false)
    /** Writing chosen on the page is being read. */
    var reading by mutableStateOf(false); private set
    /** What the assistant can reach now; set by the screen in front. */
    var desk by mutableStateOf(AssistantDesk(null))
    var transport: AssistantTransport = connection()
    private var job: Job? = null
    private var offered: AssistantOffer? = null
    private var leaving = false
    /** Which question is being worked on: one that was stopped may end later, and must not touch what came after it. */
    private var turn = 0
    private var forget = false
    private var askedOf: String? = null
    private var roomChangedAt = 0L
    /** True while the note's pages take their new size (see WebPanelState.settling). */
    val settling get() = android.os.SystemClock.uptimeMillis() - roomChangedAt < 600
    fun roomChanged() { roomChangedAt = android.os.SystemClock.uptimeMillis() }

    private var resources = application.resources
    private val tools = AssistantTools(application, { resources }, { desk }, { if (it == AssistantOffer.Leave) leaving = true else offered = it })
    private val agent = AssistantAgent(object : AssistantTransport {
        override suspend fun post(url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit) = transport.post(url, headers, body, onLine)
        override suspend fun get(url: String, headers: Map<String, String>) = transport.get(url, headers)
    }, AssistantTools.SYSTEM) { tools.all }

    companion object {
        /** Replaced in tests, so that nothing is ever sent from them. */
        var connection: () -> AssistantTransport = ::AssistantHttp
        /** Whether Folio offers the assistant at all. Off: no button, no setting, and no key can be typed (docs/features/assistant.md, Turning it on). */
        var offered = false
    }

    /** The resources of the screen, which follow the language of the app. */
    fun speak(resources: android.content.res.Resources) { this.resources = resources }

    fun show() { if (!open) { roomChanged(); open = true; AppAnalytics.event("assistant_opened") } }
    /** Opens ready for the topic of new study cards: only the topic has to be written. */
    fun showForCards() { forCards = true; show() }
    /** Writing chosen on the page becomes the question; it is shown before it is sent. */
    fun askInk(ink: List<InkStroke>) {
        show(); if (working != null) return
        viewModelScope.launch { reading = true
            try { draft = tools.words(ink) } catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { draft = "" } finally { reading = false } }
    }
    fun close() { if (open) { roomChanged(); open = false } }
    fun clear() { stop(); entries.clear(); forget = true; forCards = false; spent = Tokens(); draft = "" }
    fun stop() { turn++; job?.cancel(); working = null }

    fun ask(question: String) {
        val asked = question.trim(); if (asked.isEmpty() || working != null) return
        if (!store.ready) { draft = asked; settings = true; return }
        val text = if (forCards) resources.getString(R.string.chat_cards_about, asked) else asked; forCards = false
        // Another service gets nothing of what was said to the one before, and could not read it either.
        if (askedOf != null && askedOf != store.setup.address) clear()
        askedOf = store.setup.address
        entries.removeAll { it is ChatEntry.Problem }
        entries += ChatEntry.Question(text); draft = ""; working = ""
        AppAnalytics.event("assistant_asked", "service" to store.setup.service.id)
        leaving = false
        val before = job; turn++
        job = viewModelScope.launch {
            // A tool that was stopped still writes its end into the conversation.
            ended(before); if (forget) { agent.clear(); forget = false }
            var answer: ChatEntry.Answer? = null
            val listener = object : AssistantListener {
                override fun onText(piece: String) { val now = answer ?: ChatEntry.Answer().also { answer = it; entries += it }; now.text += piece; working = "" }
                override fun onTool(name: String) { working = name; answer = null; offered = null }
                override fun onDone(what: String) { entries += ChatEntry.Done(what, offered); offered = null; answer = null; working = "" }
                override fun onAgain() { answer?.let(entries::remove); answer = null }
            }
            try {
                // Beside a book the notes are read only now.
                while (desk.repository?.loading == true) kotlinx.coroutines.delay(50)
                val setup = store.setup; val key = withContext(Dispatchers.IO) { store.key(setup) } ?: throw AssistantException(Trouble.Key)
                agent.ask(setup, key, text, place(), listener)
                spent = agent.spent; working = null
                if (leaving) close()
            } catch (stopped: CancellationException) { if (!forget) spent = agent.spent; throw stopped }
            catch (error: AssistantException) { failed(error.trouble, error.detail, text) }
            // Not reported with its message: it could hold words of the person.
            catch (error: Exception) { AppAnalytics.recordFailure(error, "assistant"); failed(Trouble.Other, "", text) }
        }
    }

    /** Waits for [before] whatever happens to this one: stopped twice, the third must still find the first ended. */
    private suspend fun ended(before: Job?) { withContext(kotlinx.coroutines.NonCancellable) { before?.join() }; kotlin.coroutines.coroutineContext.ensureActive() }

    private fun failed(trouble: Trouble, detail: String, question: String) { spent = agent.spent; working = null; entries += ChatEntry.Problem(trouble, detail, question) }

    /** Where the person is, told with each question: a line, not the page itself. */
    private fun place(): String {
        val open = desk.open; val book = desk.book?.document?.invoke()
        val note = open?.note?.invoke()?.let { note -> val at = note.pages.indexOfFirst { it.id == open.page().id } + 1
            "Open note: \"${note.title}\" (${note.id.take(8)}), " + if (note.infiniteCanvas) "an infinite canvas" else "page $at of ${note.pages.size}" }
        return listOfNotNull(note, book?.let { "Open book: \"${it.title}\" (${it.id.take(8)}), page ${desk.book!!.page() + 1}" + if (it.pageCount > 0) " of ${it.pageCount}" else "" }).joinToString("\n").ifEmpty { "The library" }
    }

    /** Writes an answer on the open page. It is all here already, so nothing is asked and nothing is spent. */
    fun writeOnPage(answer: ChatEntry.Answer) {
        if (working != null) return
        working = "write"; offered = null
        val before = job; val mine = ++turn
        job = viewModelScope.launch {
            try {
                ended(before)
                val done = tools.write(answer.text.replace("**", ""), newPage = false)
                if (done.failed) entries += ChatEntry.Problem(Trouble.Page, "", "") else { answer.written = true; entries += ChatEntry.Done(done.done.orEmpty(), offered) }
            } catch (stopped: CancellationException) { throw stopped }
            catch (error: Exception) { AppAnalytics.recordFailure(error, "assistant_write"); entries += ChatEntry.Problem(Trouble.Page, "", "") }
            finally { if (turn == mine) { offered = null; working = null } }
        }
    }
    /** Tells that an answer was offensive or harmful, without any of its words. False when statistics are off and nothing can be told. */
    fun report(): Boolean { if (AppAnalytics.isEnabled()) AppAnalytics.event("assistant_reported", "service" to store.setup.service.id); return AppAnalytics.isEnabled() }

    /** Whether the page is still as the assistant left it, so that undoing takes back that and nothing else. */
    fun canUndo(offer: AssistantOffer.Undo): Boolean {
        val open = desk.open ?: return false; val here = open.look(); val pages = open.note().pages.map { if (it.id == here.id) here else it }
        return (listOf(offer.after) + offer.added).all { left -> pages.any { it.id == left.id && it == left } }
    }
    fun isOpen(offer: AssistantOffer.Open) = desk.open?.note?.invoke()?.id == offer.note
    fun take(entry: ChatEntry.Done) {
        when (val offer = entry.offer) {
            is AssistantOffer.Undo -> if (desk.open?.page?.invoke() != null && canUndo(offer)) { desk.open?.takeBack?.invoke(offer.before, offer.added.map { it.id }); entry.taken = true; entries.getOrNull(entries.indexOf(entry) - 1).let { if (it is ChatEntry.Answer) it.written = false } }
            is AssistantOffer.Open -> if (isOpen(offer)) { desk.open?.review?.invoke(); close() } else desk.show?.invoke(offer.note, offer.page)
            AssistantOffer.Leave, null -> Unit
        }
    }
}

/** The assistant of this activity; null where there is none (previews, tests of a part). */
internal val LocalAssistant = staticCompositionLocalOf<AssistantState?> { null }
