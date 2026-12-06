package com.kaporvia.android.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class SessionStore(context: Context, private val projectUrl: String) {
    private val baseFile = File(context.noBackupFilesDir, "kaporvia-session-v1")
    private val file = AtomicFile(baseFile)
    private fun exists() = baseFile.exists() || File(baseFile.path + ".bak").exists() || File(baseFile.path + ".new").exists()
    private val alias = "kaporvia.session.v1"
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) throw SessionStorageFailure()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
    fun save(session: Session) {
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(true))
            cipher.updateAAD(projectUrl.toByteArray(Charsets.UTF_8))
            val encrypted = cipher.doFinal(session.encode().toString().toByteArray(Charsets.UTF_8))
            val stream = file.startWrite()
            try {
                stream.write(byteArrayOf(cipher.iv.size.toByte()))
                stream.write(cipher.iv)
                stream.write(encrypted)
                file.finishWrite(stream)
            } catch (e: Exception) { file.failWrite(stream); throw e }
        } catch (_: Exception) { throw SessionStorageFailure() }
    }
    fun load(): Session? {
        try {
            if (!exists()) return null
            val data = file.readFully()
            require(data.size in 30..131072)
            val ivLength = data[0].toInt() and 0xff
            require(ivLength == 12 && data.size > 1 + ivLength + 16)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, data.copyOfRange(1, 1 + ivLength)))
            cipher.updateAAD(projectUrl.toByteArray(Charsets.UTF_8))
            val plain = cipher.doFinal(data.copyOfRange(1 + ivLength, data.size))
            return Session.decode(JSONObject(String(plain, Charsets.UTF_8)))
        } catch (_: Exception) { throw SessionStorageFailure() }
    }
    fun clear() {
        // Delete both encrypted state and key; either failure must not be reported as success.
        try {
            file.delete()
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (store.containsAlias(alias)) store.deleteEntry(alias)
            if (exists() || store.containsAlias(alias)) throw SessionStorageFailure()
        } catch (_: Exception) { throw SessionStorageFailure() }
    }
}
