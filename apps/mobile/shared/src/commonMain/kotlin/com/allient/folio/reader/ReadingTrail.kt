package com.allient.folio.reader

/**
 * Where the person was reading before each jump (a chapter, a link, a page typed or picked), so that a look elsewhere in
 * the book can be undone and done again. Places are the reader's own anchors; turning a page is no jump.
 */
data class ReadingTrail(val back: List<String> = emptyList(), val ahead: List<String> = emptyList()) {
    /** The person jumps away from [place]: from here on there is nothing to go forward to. */
    fun leaving(place: String): ReadingTrail = ReadingTrail((if (back.lastOrNull() == place) back else back + place).takeLast(LONGEST))

    /** The place to go back to when leaving [here], with the trail as it is then. */
    fun goBack(here: String): Pair<String, ReadingTrail>? =
        back.lastOrNull()?.let { it to ReadingTrail(back.dropLast(1), (ahead + here).takeLast(LONGEST)) }

    fun goForward(here: String): Pair<String, ReadingTrail>? =
        ahead.lastOrNull()?.let { it to ReadingTrail((back + here).takeLast(LONGEST), ahead.dropLast(1)) }

    companion object { const val LONGEST = 30 }
}
