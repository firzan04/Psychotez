package com.assessforge.proedge.core.ai

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import id.psychotez.ai.AiPlace
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Closes bytes so that only this app on this phone can open them again. */
interface Locker {
    /** @param label what the bytes are for. They open only with the same label */
    fun lock(plain: ByteArray, label: String): ByteArray
    /** @throws GeneralSecurityException when the bytes were changed, or closed on another phone */
    fun unlock(locked: ByteArray, label: String): ByteArray
    fun forget()
}

/** AES-256-GCM with a key that lies in the Android Keystore and never comes out of it, not even for this app. */
internal object ChipLocker : Locker {
    private const val NAME = "assessforge_ai_keys"; private const val STORE = "AndroidKeyStore"; private const val WAY = "AES/GCM/NoPadding"; private const val TAG_BITS = 128; private const val IV_BYTES = 12
    private val store get() = KeyStore.getInstance(STORE).apply { load(null) }
    private fun key(): SecretKey = store.getKey(NAME, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
        init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); generateKey()
    }
    override fun lock(plain: ByteArray, label: String): ByteArray { val c = Cipher.getInstance(WAY); c.init(Cipher.ENCRYPT_MODE, key()); c.updateAAD(label.encodeToByteArray()); return c.iv + c.doFinal(plain) }
    override fun unlock(locked: ByteArray, label: String): ByteArray {
        if (locked.size <= IV_BYTES) throw GeneralSecurityException("too short")
        val c = Cipher.getInstance(WAY); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, locked, 0, IV_BYTES)); c.updateAAD(label.encodeToByteArray()); return c.doFinal(locked, IV_BYTES, locked.size - IV_BYTES)
    }
    override fun forget() { store.deleteEntry(NAME) }
}

/**
 * The user's own keys for Claude and Gemini. They lie encrypted in a folder that no backup reads, they are never in a
 * log, and nothing but the request itself ever sees them whole.
 */
class KeySafe internal constructor(private val folder: File, private val locker: Locker) {
    private val lock = Mutex(); private val held = MutableStateFlow<Set<AiPlace>?>(null)
    private fun file(place: AiPlace) = File(folder, place.name.lowercase() + ".bin")
    /** The places that have a key. */
    val places: Flow<Set<AiPlace>> = held.onStart { if (held.value == null) look() }.filterNotNull()
    suspend fun has(place: AiPlace): Boolean { if (held.value == null) look(); return place in places.first() }
    suspend fun look() = io { held.value = AiPlace.entries.filter { it.cloud && file(it).isFile }.toSet() }

    suspend fun save(place: AiPlace, key: String) = io {
        folder.mkdirs(); val part = File(folder, file(place).name + ".part"); part.writeBytes(locker.lock(key.trim().encodeToByteArray(), place.name))
        if (!part.renameTo(file(place))) throw IOException("the key was not saved")
        held.value = held.value.orEmpty() + place
    }

    /** Null when there is none. A key that cannot be opened, for example on a new phone, is thrown away and has to be typed again. */
    suspend fun read(place: AiPlace): String? = io {
        val f = file(place); if (!f.isFile) return@io null
        try { locker.unlock(f.readBytes(), place.name).decodeToString() } catch (error: GeneralSecurityException) { lost(place, error) } catch (error: IllegalStateException) { lost(place, error) } // what the Keystore throws on some phones
    }
    private fun lost(place: AiPlace, error: Exception): String? { Log.w(TAG, "a key cannot be opened: ${error::class.simpleName}"); file(place).delete(); held.value = held.value.orEmpty() - place; return null }
    /** All that is ever shown of a key. */
    suspend fun ending(place: AiPlace): String? = read(place)?.takeLast(4)

    suspend fun delete(place: AiPlace) = io { file(place).delete(); held.value = held.value.orEmpty() - place; if (folder.list().isNullOrEmpty()) locker.forget() }
    private suspend fun <T> io(act: () -> T): T = lock.withLock { withContext(Dispatchers.IO) { act() } }

    companion object {
        private const val TAG = "KeySafe"
        /** Keys are one piece of plain letters. Anything else was copied wrongly, and a header could not carry it. */
        fun looksRight(key: String) = key.trim().let { k -> k.length in 20..400 && k.all { it in '!'..'~' } }
    }
}
