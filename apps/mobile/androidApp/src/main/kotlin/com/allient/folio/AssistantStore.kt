package com.allient.folio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.allient.folio.assistant.AssistantService
import com.allient.folio.assistant.AssistantSetup
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The service the person chose for the assistant and their key for it. The key is encrypted with one that never leaves the
 * Android Keystore, bound to the address it was given for, and is in no backup, sync folder, log or error report. Without a
 * key the assistant is off and nothing is ever sent.
 */
@Stable
internal class AssistantStore private constructor(context: Context) {
    private val preferences = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    var setup by mutableStateOf(read()); private set
    var ready by mutableStateOf(setup.complete && preferences.contains(KEY)); private set

    private fun read() = AssistantService.of(preferences.getString("service", null)).let { AssistantSetup(it, preferences.getString("address", "").orEmpty(), preferences.getString("model", null) ?: it.model) }

    /** Saves what was chosen; [key] null keeps the one that is there. For a worker: the Keystore can be slow. */
    fun save(chosen: AssistantSetup, key: String?) {
        val address = checkNotNull(chosen.address)
        val edit = preferences.edit().putString("service", chosen.service.id).putString("address", chosen.customAddress).putString("model", chosen.model.trim())
        if (key != null) {
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, wrapper(create = true)); updateAAD(address.toByteArray()) }
            edit.putString(KEY, text(cipher.doFinal(key.trim().toByteArray()))).putString(NONCE, text(cipher.iv)).putString(OWNER, address)
        }
        edit.apply(); refresh()
    }

    /** Whether the kept key was given for the address of [chosen]. */
    fun hasKeyFor(chosen: AssistantSetup) = preferences.contains(KEY) && chosen.address != null && preferences.getString(OWNER, null) == chosen.address

    /** The key, only for the address it was given for; null when there is none or this device can no longer read it. */
    fun key(chosen: AssistantSetup = setup): String? {
        if (!hasKeyFor(chosen)) return null
        return try {
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, checkNotNull(wrapper(create = false)), GCMParameterSpec(128, bytes(NONCE))); updateAAD(checkNotNull(chosen.address).toByteArray()) }
            String(cipher.doFinal(bytes(KEY)))
        } catch (_: Exception) { null }
    }

    fun forget() { preferences.edit().clear().apply(); refresh() }

    private fun refresh() { setup = read(); ready = setup.complete && hasKeyFor(setup) }

    private fun wrapper(create: Boolean): SecretKey? = (KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey) ?: if (!create) null else
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    private fun text(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun bytes(name: String): ByteArray = Base64.decode(checkNotNull(preferences.getString(name, null)), Base64.NO_WRAP)

    companion object {
        private const val STORE = "AndroidKeyStore"
        private const val ALIAS = "folio-assistant"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val KEY = "key"; private const val NONCE = "nonce"; private const val OWNER = "owner"
        @Volatile private var one: AssistantStore? = null
        /** One for the app: the library and the reader see the same choice. */
        fun get(context: Context) = one ?: synchronized(this) { one ?: AssistantStore(context.applicationContext).also { one = it } }
    }
}
