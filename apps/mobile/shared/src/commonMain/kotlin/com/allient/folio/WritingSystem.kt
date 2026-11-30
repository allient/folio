package com.allient.folio

/**
 * Writing systems the Office renderer's bundled fonts don't cover (they have Latin, Greek, Cyrillic, Arabic, maths and
 * symbols). A document that uses one needs its Noto font, from the phone (`/system/fonts/<fileStem>…`), a download or
 * Folio's bundled backup. Chinese, Japanese and Korean are left out: their fonts are 15–25 MB.
 */
enum class WritingSystem(val notoFamily: String, private vararg val blocks: IntRange) {
    Hebrew("Noto Sans Hebrew", 0x0590..0x05FF),
    Devanagari("Noto Sans Devanagari", 0x0900..0x097F, 0xA8E0..0xA8FF),
    Bengali("Noto Sans Bengali", 0x0980..0x09FF),
    Gurmukhi("Noto Sans Gurmukhi", 0x0A00..0x0A7F),
    Gujarati("Noto Sans Gujarati", 0x0A80..0x0AFF),
    Oriya("Noto Sans Oriya", 0x0B00..0x0B7F),
    Tamil("Noto Sans Tamil", 0x0B80..0x0BFF),
    Telugu("Noto Sans Telugu", 0x0C00..0x0C7F),
    Kannada("Noto Sans Kannada", 0x0C80..0x0CFF),
    Malayalam("Noto Sans Malayalam", 0x0D00..0x0D7F),
    Sinhala("Noto Sans Sinhala", 0x0D80..0x0DFF),
    Thai("Noto Sans Thai", 0x0E00..0x0E7F),
    Lao("Noto Sans Lao", 0x0E80..0x0EFF),
    Tibetan("Noto Serif Tibetan", 0x0F00..0x0FFF),
    Myanmar("Noto Sans Myanmar", 0x1000..0x109F),
    Georgian("Noto Sans Georgian", 0x10A0..0x10FF),
    Ethiopic("Noto Sans Ethiopic", 0x1200..0x139F),
    Khmer("Noto Sans Khmer", 0x1780..0x17FF),
    Armenian("Noto Sans Armenian", 0x0530..0x058F);

    /** The family without spaces, as Noto names its files (`NotoSansDevanagari-Regular.ttf`). */
    val fileStem: String get() = notoFamily.replace(" ", "")

    operator fun contains(codePoint: Int): Boolean = blocks.any { codePoint in it }
}

/** The [WritingSystem]s that appear in [text] (document XML can be passed as is: markup is ASCII). */
fun writingSystemsIn(text: CharSequence): Set<WritingSystem> {
    val found = mutableSetOf<WritingSystem>()
    for (char in text) {
        // Every listed block is in the Basic Multilingual Plane, so UTF-16 units are code points here.
        if (char.code < 0x0530) continue
        WritingSystem.entries.firstOrNull { char.code in it }?.let(found::add)
    }
    return found
}
