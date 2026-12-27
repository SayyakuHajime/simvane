package dev.simvane.app.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import dev.simvane.core.telco.Operator
import dev.simvane.core.telco.SessionToken
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class LinkedSimRecord(
    val simId: String,
    val operatorCode: String,
    val msisdn: String,
    val roleLabel: String,
    val slotIndex: Int = 0,
    val isEmbedded: Boolean = false,
    val token: SessionToken,
) {
    val operator: Operator
        get() = Operator.entries.firstOrNull { it.code == operatorCode } ?: token.operator
}

interface LinkedSessionStore {
    fun loadAll(): List<LinkedSimRecord>
    fun saveAll(records: List<LinkedSimRecord>)
}

class InMemoryLinkedSessionStore(
    initial: List<LinkedSimRecord> = emptyList(),
) : LinkedSessionStore {
    private var records: List<LinkedSimRecord> = initial

    @Synchronized
    override fun loadAll(): List<LinkedSimRecord> = records

    @Synchronized
    override fun saveAll(records: List<LinkedSimRecord>) {
        this.records = records
    }
}

/**
 * Encrypts linked SIM session records at rest using an Android Keystore AES-256-GCM key.
 * Backing SharedPreferences file is excluded from cloud & device-to-device backups via manifest rules.
 */
class KeystoreLinkedSessionStore private constructor(
    private val appContext: Context,
) : LinkedSessionStore {

    private val prefs: SharedPreferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    override fun loadAll(): List<LinkedSimRecord> {
        val blob = prefs.getString(KEY_VAULT_BLOB, null) ?: return emptyList()
        return try {
            val raw = Base64.decode(blob, Base64.NO_WRAP)
            if (raw.size <= GCM_IV_BYTES) {
                throw IllegalStateException("Stored session vault payload is truncated")
            }
            val iv = raw.copyOfRange(0, GCM_IV_BYTES)
            val ciphertext = raw.copyOfRange(GCM_IV_BYTES, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            json.decodeFromString<List<LinkedSimRecord>>(plaintext)
        } catch (t: Throwable) {
            throw IllegalStateException("Failed to unlock stored SIM sessions", t)
        }
    }

    @Synchronized
    override fun saveAll(records: List<LinkedSimRecord>) {
        if (records.isEmpty()) {
            prefs.edit { remove(KEY_VAULT_BLOB) }
            return
        }
        try {
            val plaintext = json.encodeToString(records).toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            val combined = ByteArray(iv.size + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
            val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
            prefs.edit { putString(KEY_VAULT_BLOB, encoded) }
        } catch (t: Throwable) {
            throw IllegalStateException("Failed to encrypt linked SIM sessions", t)
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "simvane_session_vault_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "simvane_secure_vault"
        private const val KEY_VAULT_BLOB = "linked_sims_gcm"

        fun from(context: Context): KeystoreLinkedSessionStore =
            KeystoreLinkedSessionStore(context.applicationContext)
    }
}
