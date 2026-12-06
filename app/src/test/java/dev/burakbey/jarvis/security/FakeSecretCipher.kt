package dev.burakbey.jarvis.security

import android.security.keystore.KeyPermanentlyInvalidatedException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Software AES-GCM standing in for AndroidKeyStore, which Robolectric doesn't provide.
 * Other tests install it with `SecretStore.defaultCipher = FakeSecretCipher()`.
 */
class FakeSecretCipher : SecretCipher {
    private var key = newKey()
    /** Simulates the Keystore key being invalidated (e.g. lock screen removed). */
    var lost = false
    var resets = 0

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    override fun encrypt(plain: ByteArray): Pair<ByteArray, ByteArray> {
        if (lost) throw KeyPermanentlyInvalidatedException()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        return c.iv to c.doFinal(plain)
    }

    override fun decrypt(iv: ByteArray, ct: ByteArray): ByteArray {
        if (lost) throw KeyPermanentlyInvalidatedException()
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }.doFinal(ct)
    }

    override fun reset() {
        key = newKey()
        lost = false
        resets++
    }
}
