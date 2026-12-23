package com.allient.folio

/**
 * Tells an editor's own changes, coming back from the store it sent them to, from changes made elsewhere. The editor
 * is always at the last value it sent, so an own value coming back is never news, and when it is an older one,
 * taking it would undo what was written since. Values are compared by identity.
 */
class OwnEdits<T : Any> {
    private val pending = ArrayDeque<T>()

    /** The editor shows [value] and sends it to the store. */
    fun sent(value: T) {
        pending.addLast(value)
        while (pending.size > LIMIT) pending.removeFirst()
    }

    /** Whether [value], now in the store, is one the editor sent; if not, the editor has to take it. */
    fun returned(value: T): Boolean {
        val index = pending.indexOfFirst { it === value }
        // The store may skip values when several arrive before it is read, so the ones before it are done too.
        if (index < 0) pending.clear() else repeat(index) { pending.removeFirst() }
        return index >= 0
    }

    private companion object { const val LIMIT = 32 }
}
