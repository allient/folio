package com.allient.folio

import android.content.SharedPreferences
import android.os.Parcel
import android.os.Parcelable
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import org.json.JSONObject
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.html.HtmlDecorationTemplate
import org.readium.r2.navigator.html.HtmlDecorationTemplates

/**
 * How a marked passage looks. [Inverse] (the words light on a colour) and [Cover] (the words hidden until a tap) are
 * highlights with a `markStyle` in their anchor, written only then: a version that does not know it shows a highlight.
 * [Word] is a word of the vocabulary, underlined twice: a tap on it opens the dictionary, and the bar does not offer it.
 */
internal enum class MarkStyle(val id: String, val kind: AnnotationKind, val label: Int, val firstColor: Int) {
    Highlight("highlight", AnnotationKind.HIGHLIGHT, R.string.reader_highlight, 0xFFFFD85A.toInt()),
    Solid("solid", AnnotationKind.UNDERLINE, R.string.reader_solid_underline, 0xFF2F7A68.toInt()),
    Wavy("wavy", AnnotationKind.UNDERLINE, R.string.reader_wavy_underline, 0xFFD9534A.toInt()),
    Dashed("dashed", AnnotationKind.UNDERLINE, R.string.reader_dashed_underline, 0xFF3B78C2.toInt()),
    Inverse("inverse", AnnotationKind.HIGHLIGHT, R.string.reader_mark_inverse, 0xFF1E2B28.toInt()),
    Cover("cover", AnnotationKind.HIGHLIGHT, R.string.reader_mark_cover, 0xFF3E4A47.toInt()),
    Word("double", AnnotationKind.UNDERLINE, R.string.reader_vocabulary, 0xFF2F7A68.toInt());

    /** Each style remembers the colour it was last given. */
    fun color(settings: SharedPreferences) = settings.getInt("markColor.$id", firstColor)
    fun rememberColor(settings: SharedPreferences, color: Int) = settings.edit().putInt("markColor.$id", color).apply()

    companion object {
        /** What the bar offers. */
        val choices = entries - Word
        fun of(kind: AnnotationKind, anchor: String): MarkStyle? = when (kind) {
            AnnotationKind.UNDERLINE -> when { "\"underlineStyle\"" !in anchor -> Solid; else -> when (JSONObject(anchor).optString("underlineStyle")) { "wavy" -> Wavy; "dashed" -> Dashed; "double" -> Word; else -> Solid } }
            AnnotationKind.HIGHLIGHT -> when { "\"markStyle\"" !in anchor -> Highlight; else -> when (JSONObject(anchor).optString("markStyle")) { "inverse" -> Inverse; "cover" -> Cover; else -> Highlight } }
            else -> null
        }
    }
}

internal val ReaderAnnotation.markStyle: MarkStyle? get() = MarkStyle.of(kind, anchor)
/** Where a linked passage goes, as [ReaderLink] writes it. */
internal val ReaderAnnotation.link: String? get() = if ("\"link\"" !in anchor) null else JSONObject(anchor).optString("link").ifBlank { null }

/** The anchor of a passage marked as [style], going to [link]. Nothing is written for what is plain. */
internal fun markAnchor(passage: String, style: MarkStyle, link: String? = null): String = JSONObject(passage).apply {
    remove("underlineStyle"); remove("markStyle"); remove("link"); remove("meaning"); remove("translated")
    if (style.kind == AnnotationKind.UNDERLINE && style != MarkStyle.Solid) put("underlineStyle", style.id)
    if (style == MarkStyle.Inverse || style == MarkStyle.Cover) put("markStyle", style.id)
    if (link != null) put("link", link)
}.toString()

/** [anchor] of a word with what it means, one line at most, and whether that is a translation of Google's. */
internal fun wordAnchor(anchor: String, meaning: WordMeaning?): String = if (meaning == null) anchor else
    JSONObject(anchor).put("meaning", meaning.text).apply { if (meaning.translated) put("translated", true) }.toString()
internal val ReaderAnnotation.meaning: String get() = if ("\"meaning\"" !in anchor) "" else JSONObject(anchor).optString("meaning")
internal val ReaderAnnotation.meaningTranslated: Boolean get() = "\"translated\"" in anchor && JSONObject(anchor).optBoolean("translated")

/** White or near-black, whichever reads better on [color]. */
internal fun wordsOn(color: Int): Int = if (androidx.core.graphics.ColorUtils.calculateLuminance(color) > .42) 0xFF14201D.toInt() else 0xFFFFFFFF.toInt()

/** The styles Readium has no drawing for. [open] is a covered passage being shown. */
internal class EpubMark(val style: MarkStyle, val color: Int, val open: Boolean) : Decoration.Style {
    override fun equals(other: Any?) = other is EpubMark && other.style == style && other.color == color && other.open == open
    override fun hashCode() = (style.ordinal * 31 + color) * 2 + if (open) 1 else 0
    override fun describeContents() = 0
    override fun writeToParcel(dest: Parcel, flags: Int) { dest.writeInt(style.ordinal); dest.writeInt(color); dest.writeInt(if (open) 1 else 0) }
    companion object {
        @JvmField val CREATOR = object : Parcelable.Creator<EpubMark> {
            override fun createFromParcel(source: Parcel) = EpubMark(MarkStyle.entries[source.readInt()], source.readInt(), source.readInt() == 1)
            override fun newArray(size: Int) = arrayOfNulls<EpubMark>(size)
        }
    }
}

internal fun epubDecoration(mark: ReaderAnnotation, open: Boolean): Decoration.Style = when (val style = mark.markStyle) {
    MarkStyle.Solid -> Decoration.Style.Underline(mark.color)
    null, MarkStyle.Highlight -> Decoration.Style.Highlight(mark.color)
    else -> EpubMark(style, mark.color, open)
}

/** The bubble at the end of a passage that has a note, in a book that flows. */
internal class EpubNote(val color: Int) : Decoration.Style {
    override fun equals(other: Any?) = other is EpubNote && other.color == color
    override fun hashCode() = color
    override fun describeContents() = 0
    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeInt(color)
    companion object {
        @JvmField val CREATOR = object : Parcelable.Creator<EpubNote> {
            override fun createFromParcel(source: Parcel) = EpubNote(source.readInt())
            override fun newArray(size: Int) = arrayOfNulls<EpubNote>(size)
        }
    }
}

internal fun epubMarkTemplates(): HtmlDecorationTemplates = HtmlDecorationTemplates.defaultTemplates(alpha = .3).apply {
    // Every line of the passage gets the element, in the order they are read; only the last one shows its bubble.
    set(EpubNote::class, HtmlDecorationTemplate(HtmlDecorationTemplate.Layout.BOXES, HtmlDecorationTemplate.Width.WRAP, element = { decoration ->
        val color = (decoration.style as EpubNote).color
        "<div class=\"folio-note\"><b data-activable=\"1\"><i style=\"background:%s;color:%s\"></i></b></div>".format("#%06X".format(color and 0xFFFFFF), "#%06X".format(wordsOn(color) and 0xFFFFFF))
    }, stylesheet = ".folio-note b{display:none}.folio-note:last-child b{display:block;position:absolute;right:-18px;top:-16px;width:36px;height:36px}" +
        ".folio-note i{position:absolute;left:10px;top:10px;width:16px;height:16px;border-radius:50%;box-sizing:border-box;border:1px solid currentColor}" +
        ".folio-note i::after{content:'';position:absolute;left:5.8px;top:5.8px;width:2.4px;height:2.4px;border-radius:50%;background:currentColor;box-shadow:-3.6px 0 currentColor,3.6px 0 currentColor}"))
    set(EpubMark::class, HtmlDecorationTemplate(HtmlDecorationTemplate.Layout.BOXES, HtmlDecorationTemplate.Width.WRAP, element = { decoration ->
        val mark = decoration.style as EpubMark
        val color = "#%06X".format(mark.color and 0xFFFFFF)
        when (mark.style) {
            MarkStyle.Cover -> if (mark.open) "<div class=\"folio-mark\" style=\"box-shadow:inset 0 0 0 1.5px $color\"></div>" else "<div class=\"folio-mark\" style=\"background:$color\"></div>"
            // Two layers side by side: the words are turned light first, then the dark behind them is lifted to the colour.
            MarkStyle.Inverse -> "<div class=\"folio-mark\"><div class=\"folio-invert\"></div><div style=\"position:absolute;inset:0;background:$color;mix-blend-mode:screen\"></div></div>"
            MarkStyle.Word -> "<div class=\"folio-mark\" style=\"border-radius:0;margin-bottom:-4px;border-bottom:4px double $color\"></div>"
            MarkStyle.Dashed -> "<div class=\"folio-mark\" style=\"border-radius:0;border-bottom:2px dashed $color\"></div>"
            else -> "<div class=\"folio-mark\" style=\"border-radius:0;border-bottom:3px solid transparent;border-image:url(&quot;data:image/svg+xml," +
                "%3Csvg xmlns='http://www.w3.org/2000/svg' width='12' height='3'%3E%3Cpath d='M0 1.5Q3 -1 6 1.5T12 1.5' fill='none' stroke='%23${color.drop(1)}' stroke-width='1.2'/%3E%3C/svg%3E&quot;) 0 0 3 0 repeat\"></div>"
        }
    }, stylesheet = ".folio-mark{border-radius:3px;box-sizing:border-box;margin:-1px -2px;padding:1px 2px}.folio-invert{position:absolute;inset:0;-webkit-backdrop-filter:invert(1);backdrop-filter:invert(1)}"))
}
