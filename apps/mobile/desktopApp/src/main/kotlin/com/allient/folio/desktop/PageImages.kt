package com.allient.folio.desktop

import org.jetbrains.skia.Image
import java.io.File

/** Pictures of notes, read once and kept while there is room. Safe from any thread. */
internal class PageImages(private val limit: Int = 32) {
    private val images = object : LinkedHashMap<String, Image?>(16, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Image?>) = size > limit
    }

    /** The picture at [path], or null when it is missing or not a picture. */
    @Synchronized operator fun get(path: String): Image? {
        if (path in images) return images[path]
        val file = File(path)
        // It may still come.
        if (!file.exists()) return null
        return runCatching { Image.makeFromEncoded(file.readBytes()) }.getOrNull().also { images[path] = it }
    }

    @Synchronized fun clear() = images.clear()
}
