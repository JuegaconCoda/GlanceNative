// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM, app-private AtomicFile, no backup/export/logging and no plaintext fallback. */
internal class AndroidDurableStore(context: Context) : DurableStateStore {
    /** Persisted-data identity. External contract: these names must never change (existing installs read them). */
    internal companion object {
        const val STATE_FILE = "ei-durable-v1.bin"
        const val CONTINUATION_FILE = "ei-durable-v1.active"
        const val KEY_ALIAS = "com.evenintelligence.durable.v1"
        const val AAD = "EI-DURABLE-1"
    }
    /** Fixed when the store is built from the real package name; read() and write() each re-check it independently. */
    internal val official: Boolean = isOfficial(context.packageName)
    private val file = AtomicFile(File(context.noBackupFilesDir, STATE_FILE))
    private val continuation = AtomicFile(File(context.noBackupFilesDir, CONTINUATION_FILE))
    private val alias = KEY_ALIAS
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "Durable key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
            generateKey()
        }
    }
    @Synchronized override fun read(): DurableState {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) {
            return DurableState(mainMode = com.glancenative.content.MainDisplayMode.PINNED_ONLY)
        }
        val envelope = file.openRead().use { input ->
            val output = ByteArrayOutputStream(); val buffer = ByteArray(1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count); check(output.size() <= 8192) { "Durable storage invalid" } }
            output.toByteArray()
        }
        check(envelope.size in 31..8192 && envelope[0] == 1.toByte()) { "Durable storage invalid" }
        val plain = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, envelope.copyOfRange(1, 13)))
            updateAAD(AAD.toByteArray(Charsets.US_ASCII)); doFinal(envelope.copyOfRange(13, envelope.size))
        }
        return try {
            val saved = DurableStateCodec.decode(plain)
            check(saved.pair?.let { it.official == official } != false) { "Pairing belongs to another environment" }
            val active = runCatching { continuation.openRead().use { it.read() == 1 && it.read() == -1 } }.getOrDefault(false)
            if (active) saved else saved.copy(observe = false, transmit = false)
        } finally { plain.fill(0) }
    }
    /** Revoke persisted continuation even when configuration cannot currently be decrypted/read. */
    @Synchronized fun revokeContinuation() {
        continuation.delete()
        check(!continuation.baseFile.exists() && !File(continuation.baseFile.path + ".bak").exists()) { "Durable consent revocation failed" }
    }
    @Synchronized override fun write(value: DurableState) {
        check(value.pair?.let { it.official == official } != false) { "Pairing belongs to another environment" }
        // Deleting this non-secret opt-in marker first makes a failed Stop write fail closed.
        if (!value.observe) revokeContinuation()
        val plain = DurableStateCodec.encode(value)
        val encrypted = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, key(true)); updateAAD(AAD.toByteArray(Charsets.US_ASCII))
                check(iv.size == 12); byteArrayOf(1) + iv + doFinal(plain)
            }
        } finally { plain.fill(0) }
        val output = file.startWrite()
        try { output.write(encrypted); file.finishWrite(output) }
        catch (failure: Exception) { file.failWrite(output); throw failure }
        if (value.observe) {
            val active = continuation.startWrite()
            try { active.write(1); continuation.finishWrite(active) }
            catch (failure: Exception) { continuation.failWrite(active); throw failure }
        }
    }
    @Synchronized fun claimOrigin(pairId: String, origin: String): Boolean {
        val saved = read()
        if (!saved.observe || !saved.transmit || saved.pair?.id != pairId ||
            !DurableOriginPolicy.permits(origin, saved.origin, saved.allowLocalPortChanges)) return false
        if (saved.origin == null) write(saved.withFirstOrigin(origin))
        return true
    }
    // Explicit native Unlink can recover from a tampered/unreadable file without ever reading it.
    @Synchronized fun reset() {
        continuation.delete(); file.delete()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
    }
}
