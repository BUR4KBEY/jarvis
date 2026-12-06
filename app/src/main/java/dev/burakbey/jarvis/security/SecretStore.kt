package dev.burakbey.jarvis.security

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.VisibleForTesting
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts with a key the app can use but never read. The one seam tests replace. */
interface SecretCipher {
    /** Returns (iv, ciphertext). */
    fun encrypt(plain: ByteArray): Pair<ByteArray, ByteArray>
    fun decrypt(iv: ByteArray, ct: ByteArray): ByteArray
    /** Throws the key away; the next [encrypt] makes a fresh one. */
    fun reset()
}

/**
 * AES-256-GCM with a non-exportable AndroidKeyStore key, created on first use. Synchronized so two
 * threads can't both create the key and orphan what the first one encrypted.
 */
class KeystoreCipher(private val alias: String = "jarvis_secrets") : SecretCipher {
    private val keyStore by lazy { KeyStore.getInstance(PROVIDER).apply { load(null) } }

    private fun existingKey(): SecretKey? = keyStore.getKey(alias, null) as? SecretKey

    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(false)
                .build()
        )
        generateKey()
    }

    @Synchronized override fun encrypt(plain: ByteArray): Pair<ByteArray, ByteArray> {
        // Keystore picks the IV itself; GCM keys reject caller-supplied IVs for encryption.
        val c = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, existingKey() ?: newKey()) }
        return c.iv to c.doFinal(plain)
    }

    @Synchronized override fun decrypt(iv: ByteArray, ct: ByteArray): ByteArray {
        val key = existingKey() ?: throw UnrecoverableKeyException("no key under $alias")
        return Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }.doFinal(ct)
    }

    @Synchronized override fun reset() = keyStore.deleteEntry(alias)

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * API keys and tokens, encrypted inside [prefs]. A secret called `name` lives under `secret.<name>` as
 * `base64(iv):base64(ciphertext)`. Secret names are the plain pref names they replace (e.g. `tts_openai_key`).
 * The cipher is [ownCipher], or else [defaultCipher] read on each use so tests can swap it after a store exists.
 */
class SecretStore(private val prefs: SharedPreferences, private val ownCipher: SecretCipher? = null) {
    private val cipher get() = ownCipher ?: defaultCipher
    /** Ciphertext to plaintext: every Keystore decryption is a call into another process. */
    private val decrypted = HashMap<String, String>()

    /** The secret, or null when it is missing or can no longer be decrypted. Never throws. */
    @Synchronized fun get(name: String): String? {
        val stored = prefs.getString(PREFIX + name, null) ?: return null
        decrypted[stored]?.let { return it }
        return decrypt(stored).getOrNull()?.also { decrypted[stored] = it }
    }

    fun has(name: String): Boolean = get(name) != null

    /** Stores [value]; null or blank removes the secret. */
    @Synchronized fun put(name: String, value: String?) {
        prefs.edit().apply { write(this, name, value) }.apply()
    }

    /** Names of every stored secret, readable or not. */
    fun names(): List<String> = prefs.all.keys.filter { it.startsWith(PREFIX) }.map { it.removePrefix(PREFIX) }

    /** Names that are stored but can't be decrypted (key deleted, invalidated, or data restored without it). */
    @Synchronized fun unreadable(): List<String> = prefs.all
        .filter { (k, v) -> k.startsWith(PREFIX) && (v !is String || decrypt(v).isFailure) }
        .keys.map { it.removePrefix(PREFIX) }
        .sorted()

    /** Moves plain-text entries named by [isSecret] into the store and deletes them. Safe to call every start. */
    @Synchronized fun migratePlain(isSecret: (String) -> Boolean = { isSecretKey(it) }) {
        val plain = prefs.all.filter { (k, v) -> v is String && isSecret(k) }
        if (plain.isEmpty()) return
        // One editor: the encrypted copy and the plain-text removal land together.
        val edit = prefs.edit()
        for ((k, v) in plain) {
            if ((v as String).isNotBlank()) write(edit, k, v)
            edit.remove(k)
        }
        edit.apply()
    }

    private fun decrypt(stored: String): Result<String> = try {
        val (iv, ct) = stored.split(':').also { require(it.size == 2) }.map { Base64.getDecoder().decode(it) }
        Result.success(String(cipher.decrypt(iv, ct), Charsets.UTF_8))
    } catch (e: GeneralSecurityException) {
        Result.failure(e)
    } catch (e: ProviderException) {
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    }

    private fun write(edit: SharedPreferences.Editor, name: String, value: String?) {
        if (value.isNullOrBlank()) {
            edit.remove(PREFIX + name)
            return
        }
        val plain = value.toByteArray(Charsets.UTF_8)
        val (iv, ct) = try {
            cipher.encrypt(plain)
        } catch (e: Exception) {
            if (e !is GeneralSecurityException && e !is ProviderException) throw e
            // The key can't encrypt any more, so it can't be saved under; start over with a fresh one.
            cipher.reset()
            cipher.encrypt(plain)
        }
        val b64 = Base64.getEncoder()
        edit.putString(PREFIX + name, b64.encodeToString(iv) + ":" + b64.encodeToString(ct))
    }

    companion object {
        private const val PREFIX = "secret."
        private val SECRET_KEY = Regex("""p\.[^.]+\.key|tts_.+_key""")

        /** Shared by every store so the key is created once per process. Tests swap it: Robolectric has no AndroidKeyStore. */
        @VisibleForTesting var defaultCipher: SecretCipher = KeystoreCipher()

        /**
         * Plain pref names in the `jarvis` prefs file that hold secrets: legacy per-provider LLM keys
         * (`p.<provider>.key`) and cloud voice keys (`tts_<voice>_key`).
         * Model profile keys live inside the `profiles` JSON and are moved by Settings, not here.
         */
        fun isSecretKey(prefName: String): Boolean = SECRET_KEY.matches(prefName)
    }
}
