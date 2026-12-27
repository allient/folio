package com.allient.folio

import android.content.Context
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

internal sealed interface SpellingAnswer {
    /** The mistakes in each text that was asked about. */
    class Checked(val mistakes: List<List<Mistake>>) : SpellingAnswer
    /** The device has no spell checker, or it is turned off. */
    data object NoChecker : SpellingAnswer
    /** The device's checker does not know the language. */
    data object UnknownLanguage : SpellingAnswer
    data object NoAnswer : SpellingAnswer
}

/**
 * The spell checker of the device (usually the keyboard's): Folio has none of its own, and sends nothing anywhere else.
 *
 * Gboard's judges words by the sentence around them, marks mistakes as grammar and accepts anything in less than four
 * words or in a language it has no data for. So each text is asked about on its own, followed by a sentence with a known
 * mistake in it (joined to a very short text, which it gives something to be judged by), and when the known mistake is not found the checker doesn't know
 * the language ([SpellingAnswer.UnknownLanguage]) instead of the text being right.
 */
internal object SpellChecker {
    private const val TIMEOUT = 8_000L
    private const val SUGGESTIONS = 5
    private const val PIECE = 400
    /** SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR, which has a name from Android 12 on. */
    private const val GRAMMAR = 8

    /** Whether the checker is on. Before Android 12 that only shows when it is used. */
    private fun available(manager: TextServicesManager) = android.os.Build.VERSION.SDK_INT < 31 || manager.isSpellCheckerEnabled

    suspend fun check(context: Context, texts: List<String>, language: String): SpellingAnswer = withContext(Dispatchers.Main) {
        val manager = context.getSystemService(TextServicesManager::class.java) ?: return@withContext SpellingAnswer.NoChecker
        if (!available(manager)) return@withContext SpellingAnswer.NoChecker
        var answer = CompletableDeferred<SentenceSuggestionsInfo?>()
        val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
            override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) = Unit
            override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo?>?) { answer.complete(results?.firstOrNull()) }
        }
        val locale = Locale.forLanguageTag(language).let { if (it.script.isEmpty()) it else Locale.Builder().setLanguage(it.language).setRegion(it.country).build() }
        val session = try { manager.newSpellCheckerSession(null, locale, listener, false) } catch (_: RuntimeException) { null }
            // The same answer for "none", "turned off" and "not in this language": another language tells them apart.
            ?: return@withContext if (hasAny(manager)) SpellingAnswer.UnknownLanguage else SpellingAnswer.NoChecker
        try {
            val known = SpellingText.mistaken(language)
            var knows = known == null
            val mistakes = texts.map { text ->
                SpellingText.pieces(text, PIECE).flatMap { range ->
                    val piece = text.substring(range).replace('\n', ' ')
                    val asked = if (known == null) piece else piece + (if (SpellingText.tokens(piece).size < 5) ", " else ". ") + known
                    answer = CompletableDeferred()
                    session.getSentenceSuggestions(arrayOf(TextInfo(asked, 1, 1)), SUGGESTIONS)
                    val found = withTimeoutOrNull(TIMEOUT) { Mistakes(answer.await()) } ?: return@withContext SpellingAnswer.NoAnswer
                    val all = mistakes(found.info, asked)
                    if (all.any { it.start > piece.length }) knows = true
                    all.filter { it.start + it.length <= piece.length }.map { Mistake(range.first + it.start, it.length, it.suggestions) }
                }
            }
            if (!knows && mistakes.all { it.isEmpty() }) SpellingAnswer.UnknownLanguage else SpellingAnswer.Checked(mistakes)
        } finally { session.close() }
    }

    private class Mistakes(val info: SentenceSuggestionsInfo?)

    private fun hasAny(manager: TextServicesManager): Boolean = listOf(Locale.getDefault(), Locale.ENGLISH).any { locale ->
        val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
            override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) = Unit
            override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) = Unit
        }
        try { manager.newSpellCheckerSession(null, locale, listener, false)?.also { it.close() } != null } catch (_: RuntimeException) { false }
    }

    private fun mistakes(info: SentenceSuggestionsInfo?, text: String): List<Mistake> = info?.let {
        (0 until it.suggestionsCount).flatMap { index ->
            val found = it.getSuggestionsInfoAt(index) ?: return@flatMap emptyList()
            if (found.suggestionsAttributes and (SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or GRAMMAR) == 0) return@flatMap emptyList()
            val start = it.getOffsetAt(index); val length = it.getLengthAt(index)
            if (start < 0 || length <= 0 || start + length > text.length) return@flatMap emptyList()
            SpellingText.words(text.substring(start, start + length), (0 until found.suggestionsCount.coerceAtLeast(0)).map(found::getSuggestionAt),
                sure = found.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0)
                .map { word -> Mistake(start + word.start, word.length, word.suggestions) }
        }
    }.orEmpty()
}
