package com.allient.folio.desktop

import com.sun.jna.Callback
import com.sun.jna.Function
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

/**
 * An item right under “About Folio”, where a Mac app has its updates. Java can't add one, so this asks AppKit itself. When any
 * of it fails, nothing is added and the item of the Help menu is the only one.
 */
internal object MacMenu {
    private interface Method : Callback { fun invoke(self: Pointer?, selector: Pointer?, argument: Pointer?) }
    private val objc by lazy { NativeLibrary.getInstance("objc") }
    private fun call(name: String, vararg with: Any?): Pointer? = objc.getFunction(name).invokePointer(with)
    private fun type(name: String) = call("objc_getClass", name) ?: error(name)
    private fun selector(name: String) = call("sel_registerName", name) ?: error(name)
    private fun Pointer.send(name: String, vararg with: Any?): Pointer? = (objc.getFunction("objc_msgSend") as Function).invokePointer(arrayOf(this, selector(name), *with))
    private fun text(words: String) = type("NSString").send("stringWithUTF8String:", (words + "\u0000").toByteArray())

    // AppKit keeps only their addresses, so they are held here.
    private var chosen: () -> Unit = {}
    private var title = ""
    private var item: Pointer? = null
    private var target: Pointer? = null
    private val choose = object : Method { override fun invoke(self: Pointer?, selector: Pointer?, argument: Pointer?) = chosen() }
    private val add = object : Method { override fun invoke(self: Pointer?, selector: Pointer?, argument: Pointer?) { runCatching(::insert) } }

    /** Adds the item [title] or gives it a new name. [onChoose] is called on AppKit's thread. */
    fun show(title: String, onChoose: () -> Unit) { runCatching {
        chosen = onChoose; this.title = title
        val to = target ?: run {
            val made = call("objc_allocateClassPair", type("NSObject"), "FolioUpdatesItem", 0L) ?: error("class")
            call("class_addMethod", made, selector("folioChoose:"), choose, "v@:@"); call("class_addMethod", made, selector("folioAdd:"), add, "v@:@")
            call("objc_registerClassPair", made)
            made.send("new")!!.also { target = it }
        }
        // Menus belong to AppKit's main thread.
        to.send("performSelectorOnMainThread:withObject:waitUntilDone:", selector("folioAdd:"), null, 0)
    } }

    private fun insert() {
        val words = text(title)
        item?.let { it.send("setTitle:", words); return }
        val menu = type("NSApplication").send("sharedApplication")?.send("mainMenu")?.send("itemAtIndex:", 0L)?.send("submenu") ?: return
        val new = type("NSMenuItem").send("alloc")!!.send("initWithTitle:action:keyEquivalent:", words, selector("folioChoose:"), text(""))!!
        new.send("setTarget:", target); menu.send("insertItem:atIndex:", new, 1L)
        item = new
    }
}
