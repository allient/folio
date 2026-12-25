package com.allient.folio.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.io.IOException

/** Where the key of the kept notes lives: with the person's login, never next to the notes in the clear. */
internal interface KeyVault {
    /** The key, or null when there is none. Throws when the system refuses to give it. */
    fun load(): ByteArray?
    fun save(key: ByteArray)
    fun delete()

    companion object {
        /** This system's vault, or null where Folio knows none: notes are then not kept. */
        fun system(directory: File): KeyVault? = System.getProperty("os.name").let { os ->
            when { os.startsWith("Mac") -> MacKeychain(); os.startsWith("Windows") -> WindowsVault(File(directory, "key")); else -> null }
        }
    }
}

/** Asks [vault] for the key only once while Folio runs: macOS may ask the person about every single read. */
internal class ReadOnceVault(private val vault: KeyVault) : KeyVault {
    private var key: ByteArray? = null

    @Synchronized override fun load() = (key ?: vault.load().also { key = it })?.copyOf()
    @Synchronized override fun save(key: ByteArray) { vault.save(key); this.key = key.copyOf() }
    @Synchronized override fun delete() { key = null; vault.delete() }
}

/** The login keychain. macOS lets the app that saved the key read it and asks the person about any other. */
internal class MacKeychain(service: String = "com.allient.folio.desktop") : KeyVault {
    @Suppress("FunctionName")
    private interface Security : Library {
        fun SecKeychainFindGenericPassword(keychain: Pointer?, serviceLength: Int, service: ByteArray, accountLength: Int, account: ByteArray, length: IntByReference?, data: PointerByReference?, item: PointerByReference?): Int
        fun SecKeychainAddGenericPassword(keychain: Pointer?, serviceLength: Int, service: ByteArray, accountLength: Int, account: ByteArray, length: Int, data: ByteArray, item: PointerByReference?): Int
        fun SecKeychainItemFreeContent(attributes: Pointer?, data: Pointer?): Int
        fun SecKeychainItemDelete(item: Pointer): Int
    }
    @Suppress("FunctionName")
    private interface CoreFoundation : Library { fun CFRelease(item: Pointer) }

    private val security by lazy { Native.load("Security", Security::class.java) }
    private val foundation by lazy { Native.load("CoreFoundation", CoreFoundation::class.java) }
    private val service = service.toByteArray()
    private val account = "library-key".toByteArray()

    private fun check(status: Int) { if (status != 0) throw IOException("Keychain error $status") }

    override fun load(): ByteArray? {
        val length = IntByReference(); val data = PointerByReference()
        val status = security.SecKeychainFindGenericPassword(null, service.size, service, account.size, account, length, data, null)
        if (status == NOT_FOUND) return null
        check(status)
        return try { data.value.getByteArray(0, length.value) } finally { security.SecKeychainItemFreeContent(null, data.value) }
    }

    override fun save(key: ByteArray) {
        delete()
        check(security.SecKeychainAddGenericPassword(null, service.size, service, account.size, account, key.size, key, null))
    }

    override fun delete() {
        val item = PointerByReference()
        val status = security.SecKeychainFindGenericPassword(null, service.size, service, account.size, account, null, null, item)
        if (status == NOT_FOUND) return
        check(status)
        try { check(security.SecKeychainItemDelete(item.value)) } finally { foundation.CFRelease(item.value) }
    }

    private companion object { const val NOT_FOUND = -25300 }
}

/** Windows' data protection (DPAPI): [file] holds the key encrypted for this Windows account on this computer. */
internal class WindowsVault(private val file: File) : KeyVault {
    override fun load(): ByteArray? = if (file.exists()) Crypt32Util.cryptUnprotectData(file.readBytes()) else null
    override fun save(key: ByteArray) { file.parentFile.mkdirs(); file.writeBytes(Crypt32Util.cryptProtectData(key)) }
    override fun delete() { file.delete() }
}
