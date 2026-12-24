package com.allient.folio.desktop

import java.io.File
import java.util.Properties

/** How the person likes the library to look, kept in [file] between runs. It says nothing about the notes: folders are named by their ids. */
internal class ViewSettings(private val file: File? = null) {
    private val all = Properties().apply { runCatching { file?.takeIf { it.isFile }?.reader()?.use(::load) } }

    operator fun get(name: String): String? = all.getProperty(name)
    /** A setting that can't be written only lasts until Folio closes. */
    operator fun set(name: String, value: String) {
        if (all.setProperty(name, value) != value) runCatching { file?.run { parentFile.mkdirs(); writer().use { all.store(it, null) } } }
    }
}
