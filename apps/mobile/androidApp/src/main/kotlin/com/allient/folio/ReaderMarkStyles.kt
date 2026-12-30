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
 */
internal enum class MarkStyle(val id: String, val kind: AnnotationKind, val label: Int, val firstColor: Int) {
    Highlight("highlight", AnnotationKind.HIGHLIGHT, R.string.reader_highlight, 0xFFFFD85A.toInt()),
    Solid("solid", AnnotationKind.UNDERLINE, R.string.reader_solid_underline, 0xFF2F7A68.toInt()),
    Wavy("wavy", AnnotationKind.UNDERLINE, R.string.reader_wavy_underline, 0xFFD9534A.toInt()),
    Dashed("dashed", AnnotationKind.UNDERLINE, R.string.reader_dashed_underline, 0xFF3B78C2.toInt()),
    Inverse("inverse", AnnotationKind.HIGHLIGHT, R.string.reader_mark_inverse, 0xFF1E2B28.toInt()),
    Cover("cover", AnnotationKind.HIGHLIGHT, R.string.reader_mark_cover, 0xFF3E4A47.toInt());

    /** Each style remembers the colour it was last given. */
    fun color(settings: SharedPreferences) = settings.getInt("markColor.$id", firstColor)
    fun rememberColor(settings: SharedPreferences, color: Int) = settings.edit().putInt("markColor.$id", color).apply()

    companion object {
        fun of(kind: AnnotationKind, anchor: String): MarkStyle? = when (kind) {
            AnnotationKind.UNDERLINE -> when { "\"underlineStyle\"" !in anchor -> Solid; else -> when (JSONObject(anchor).optString("underlineStyle")) { "wavy" -> Wavy; "dashed" -> Dashed; else -> Solid } }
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
    remove("underlineStyle"); remove("markStyle"); remove("link")
    if (style.kind == AnnotationKind.UNDERLINE && style != MarkStyle.Solid) put("underlineStyle", style.id)
    if (style == MarkStyle.Inverse || style == MarkStyle.Cover) put("markStyle", style.id)
    if (link != null) put("link", link)
}.toString()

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

internal fun epubMarkTemplates(): HtmlDecorationTemplates = HtmlDecorationTemplates.defaultTemplates(alpha = .3).apply {
    set(EpubMark::class, HtmlDecorationTemplate(HtmlDecorationTemplate.Layout.BOXES, HtmlDecorationTemplate.Width.WRAP, element = { decoration ->
        val mark = decoration.style as EpubMark
        val color = "#%06X".format(mark.color and 0xFFFFFF)
        when (mark.style) {
            MarkStyle.Cover -> if (mark.open) "<div class=\"folio-mark\" style=\"box-shadow:inset 0 0 0 1.5px $color\"></div>" else "<div class=\"folio-mark\" style=\"background:$color\"></div>"
            // Two layers side by side: the words are turned light first, then the dark behind them is lifted to the colour.
            MarkStyle.Inverse -> "<div class=\"folio-mark\"><div class=\"folio-invert\"></div><div style=\"position:absolute;inset:0;background:$color;mix-blend-mode:screen\"></div></div>"
            MarkStyle.Dashed -> "<div class=\"folio-mark\" style=\"border-radius:0;border-bottom:2px dashed $color\"></div>"
            else -> "<div class=\"folio-mark\" style=\"border-radius:0;border-bottom:3px solid transparent;border-image:url(&quot;data:image/svg+xml," +
                "%3Csvg xmlns='http://www.w3.org/2000/svg' width='12' height='3'%3E%3Cpath d='M0 1.5Q3 -1 6 1.5T12 1.5' fill='none' stroke='%23${color.drop(1)}' stroke-width='1.2'/%3E%3C/svg%3E&quot;) 0 0 3 0 repeat\"></div>"
        }
    }, stylesheet = ".folio-mark{border-radius:3px;box-sizing:border-box;margin:-1px -2px;padding:1px 2px}.folio-invert{position:absolute;inset:0;-webkit-backdrop-filter:invert(1);backdrop-filter:invert(1)}"))
}
