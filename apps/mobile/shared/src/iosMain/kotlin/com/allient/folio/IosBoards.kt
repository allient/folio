package com.allient.folio

import com.allient.folio.home.HomeBoard

/** Live boards as the library needs them; the files and the web view are the native app's. */
interface IosBoards {
    fun list(): List<HomeBoard>
    /** [listener] runs whenever the list changes, until it is replaced. */
    fun observe(listener: () -> Unit)
    fun create(title: String): String
    fun rename(id: String, title: String)
    fun delete(id: String)
    /** The board's saved picture, or null before it was first opened. */
    fun previewPath(id: String): String?
}
