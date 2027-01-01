package com.allient.folio

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em

/** Text boxes and sticky notes whose parts have their own styles ([TextStyles]), measured and drawn in one way everywhere. */
internal object StyledWords {
    private fun Paint.wear(run: TextRun, base: Typeface, size: Float, underlined: Boolean) {
        textSize = size * run.scale
        val bold = run.bold || base.isBold; val italic = run.italic || base.isItalic
        val style = when { bold && italic -> Typeface.BOLD_ITALIC; bold -> Typeface.BOLD; italic -> Typeface.ITALIC; else -> Typeface.NORMAL }
        typeface = when { run.code -> Typeface.create(Typeface.MONOSPACE, style); style != base.style -> Typeface.create(base, style); else -> base }
        isUnderlineText = underlined || run.underline; isStrikeThruText = run.strike
    }

    /** Goes through [from] until [to] in pieces of one style, [paint] set for each, and leaves it as it was. */
    private inline fun pieces(text: InkText, from: Int, to: Int, paint: Paint, each: (Int, Int) -> Unit) {
        val base = paint.typeface ?: Typeface.DEFAULT; val size = paint.textSize; val underlined = paint.isUnderlineText; var at = from
        for (run in text.runs) {
            if (run.end <= at) continue
            if (run.start >= to) break
            if (run.start > at) { each(at, run.start); at = run.start }
            val end = minOf(run.end, to); paint.wear(run, base, size, underlined); each(at, end); at = end
            paint.typeface = base; paint.textSize = size; paint.isUnderlineText = underlined; paint.isStrikeThruText = false
        }
        if (at < to) each(at, to)
    }

    /** How wide the characters from [from] until [to] of [text] are, all in one line. [paint] has the text's own face and size. */
    fun width(text: InkText, from: Int, to: Int, paint: Paint): Float {
        if (text.runs.isEmpty()) return paint.measureText(text.text, from, to)
        var width = 0f; pieces(text, from, to, paint) { start, end -> width += paint.measureText(text.text, start, end) }
        return width
    }

    /** Draws one line of [text], which has styles, at ([x], [y]), which is its start, middle or end as [Paint.getTextAlign] says. */
    fun draw(canvas: Canvas, text: InkText, from: Int, to: Int, x: Float, y: Float, paint: Paint) {
        val align = paint.textAlign; val width = if (align == Paint.Align.LEFT) 0f else width(text, from, to, paint)
        var at = x - when (align) { Paint.Align.CENTER -> width / 2f; Paint.Align.RIGHT -> width; else -> 0f }
        paint.textAlign = Paint.Align.LEFT
        pieces(text, from, to, paint) { start, end -> canvas.drawText(text.text, start, end, at, y, paint); at += paint.measureText(text.text, start, end) }
        paint.textAlign = align
    }

    /** A sticky note's words for Android's text layout. */
    fun spanned(block: InkBlock): CharSequence {
        val runs = block.runs; if (runs.isEmpty()) return block.text
        return SpannableString(block.text).apply {
            for (run in runs) {
                fun put(span: Any) = setSpan(span, run.start, run.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (run.bold || run.italic) put(StyleSpan((if (run.bold) Typeface.BOLD else 0) or if (run.italic) Typeface.ITALIC else 0))
                if (run.code) put(TypefaceSpan("monospace")); if (run.underline) put(UnderlineSpan()); if (run.strike) put(StrikethroughSpan()); if (run.scale != 1f) put(RelativeSizeSpan(run.scale))
            }
        }
    }

    fun annotated(text: StyledText): AnnotatedString = AnnotatedString(text.text, TextStyles.runs(text.styles, text.text).map { run ->
        AnnotatedString.Range(SpanStyle(
            fontWeight = if (run.bold) FontWeight.Bold else null, fontStyle = if (run.italic) FontStyle.Italic else null, fontFamily = if (run.code) FontFamily.Monospace else null,
            fontSize = if (run.scale != 1f) run.scale.em else androidx.compose.ui.unit.TextUnit.Unspecified,
            textDecoration = listOfNotNull(TextDecoration.Underline.takeIf { run.underline }, TextDecoration.LineThrough.takeIf { run.strike }).let { if (it.isEmpty()) null else TextDecoration.combine(it) },
        ), run.start, run.end)
    })
}

/** Shows [styles] in a field while it is written in. */
internal class StyledField(private val styles: String) : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(StyledWords.annotated(StyledText(text.text, styles)), OffsetMapping.Identity)
    override fun equals(other: Any?) = other is StyledField && other.styles == styles
    override fun hashCode() = styles.hashCode()
}

/**
 * The device's clipboard, remembering what a field took from it: the field itself gets only the plain words. It reads nothing by
 * itself, so Android says "pasted from" only when the person pastes.
 */
internal class PasteWatch(private val real: Clipboard) : Clipboard by real {
    private var taken: ClipEntry? = null
    override suspend fun getClipEntry(): ClipEntry? = real.getClipEntry().also { taken = it }

    /**
     * The field after [new] came in place of [old], whose words had [styles]. What was pasted keeps its look, and Markdown becomes
     * it; a keyboard's own paste button gives only words, which are told from typing by their length.
     */
    fun read(old: TextFieldValue, new: TextFieldValue, styles: String): Pair<TextFieldValue, String> {
        val start = old.selection.min; val end = new.selection.end; val left = old.text.length - old.selection.max
        val added = if (end > start + 1 && new.text.length - left == end && new.text.startsWith(old.text.substring(0, start)) && new.text.endsWith(old.text.substring(old.selection.max))) new.text.substring(start, end) else null
        val item = taken?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0); taken = null
        val pasted = added?.let { words ->
            if (item?.text?.toString() == words) PastedText.read(words, item.htmlText)
            else if (words.trim().any { it.isWhitespace() }) PastedText.markdown(words) else null
        } ?: return new to TextStyles.adjusted(styles, old.text, new.text)
        val whole = TextStyles.inserted(StyledText(old.text, styles), start, old.selection.max, pasted)
        return TextFieldValue(whole.text, TextRange(start + pasted.text.length)) to whole.styles
    }
}

/** A place for fields that take styled text: [content] gets the watch to ask about each change. */
@Composable
internal fun WithStyledPaste(content: @Composable (PasteWatch) -> Unit) {
    val real = LocalClipboard.current; val watch = remember(real) { PasteWatch(real) }
    CompositionLocalProvider(LocalClipboard provides watch) { content(watch) }
}
