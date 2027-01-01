package com.allient.folio

/** A YouTube video a person linked to (issue #60), told from its address: watch, share, short, live and embed links. */
data class VideoLink(val id: String, val start: Int = 0) {
    /** The address kept in the note, without what the link said about who shared it. */
    val address get() = "https://www.youtube.com/watch?v=$id" + if (start > 0) "&t=$start" else ""
    /** YouTube's own player, from the address that keeps no cookies until something plays. */
    val player get() = "https://www.youtube-nocookie.com/embed/$id?autoplay=1&playsinline=1&rel=0&fs=0" + if (start > 0) "&start=$start" else ""
    val picture get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"

    companion object {
        private val Id = Regex("[A-Za-z0-9_-]{11}"); private val Time = Regex("(?:(\\d{1,2})h)?(?:(\\d{1,3})m)?(?:(\\d{1,5})s?)?")
        private val Hosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtube-nocookie.com", "www.youtube-nocookie.com")

        fun of(typed: String): VideoLink? {
            val address = webAddress(typed) ?: return null
            val rest = address.substringAfter("://"); val host = rest.takeWhile { it != '/' && it != '?' && it != '#' }.lowercase()
            val path = rest.drop(host.length).substringBefore('#').substringBefore('?').trim('/').split('/')
            val asked = rest.substringBefore('#').substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val id = when {
                host == "youtu.be" -> path.first()
                host !in Hosts -> return null
                path.first() == "watch" -> asked["v"].orEmpty()
                path.size > 1 && path.first() in setOf("shorts", "embed", "live", "v") -> path[1]
                else -> return null
            }
            if (!Id.matches(id)) return null
            val start = (asked["t"] ?: asked["start"])?.takeIf { it.isNotEmpty() }?.let(Time::matchEntire)?.destructured?.let { (h, m, s) -> (h.toIntOrNull() ?: 0) * 3600 + (m.toIntOrNull() ?: 0) * 60 + (s.toIntOrNull() ?: 0) } ?: 0
            return VideoLink(id, start.coerceIn(0, 86_400))
        }
    }
}
