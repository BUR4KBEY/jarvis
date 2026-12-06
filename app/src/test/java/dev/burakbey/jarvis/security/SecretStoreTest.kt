package dev.burakbey.jarvis.security

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecretStoreTest {
    private val prefs: SharedPreferences = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("jarvis", Context.MODE_PRIVATE)
    private val cipher = FakeSecretCipher()
    private val store = SecretStore(prefs, cipher)

    @Before fun clear() {
        prefs.edit().clear().commit()
    }

    private fun assertNoPlaintext(vararg secrets: String) {
        for (v in prefs.all.values) for (s in secrets) assertFalse("plaintext leaked: $v", v.toString().contains(s))
    }

    @Test fun roundTripStoresOnlyCiphertext() {
        store.put("tts_openai_key", "sk-live-123456")
        assertEquals("sk-live-123456", store.get("tts_openai_key"))
        assertTrue(store.has("tts_openai_key"))
        assertEquals(setOf("secret.tts_openai_key"), prefs.all.keys)
        assertTrue(prefs.getString("secret.tts_openai_key", null)!!.matches(Regex("[A-Za-z0-9+/=]+:[A-Za-z0-9+/=]+")))
        assertNoPlaintext("sk-live-123456")
        assertEquals(emptyList<String>(), store.unreadable())
        assertEquals(listOf("tts_openai_key"), store.names())
    }

    @Test fun overwriteReplacesValue() {
        store.put("p.groq.key", "first-secret")
        store.put("p.groq.key", "second-secret")
        assertEquals("second-secret", store.get("p.groq.key"))
        assertNoPlaintext("first-secret", "second-secret")
    }

    @Test fun nullOrBlankRemoves() {
        store.put("a", "one")
        store.put("b", "two")
        store.put("a", null)
        store.put("b", "  ")
        assertNull(store.get("a"))
        assertNull(store.get("b"))
        assertFalse(store.has("a"))
        assertTrue(prefs.all.isEmpty())
    }

    @Test fun secretKeyPatternsMatchSettings() {
        for (k in listOf("p.anthropic.key", "p.openai.key", "tts_openai_key", "tts_elevenlabs_key", "p.groq.key"))
            assertTrue(k, SecretStore.isSecretKey(k))
        for (k in listOf("p.openai.model", "p.openai.base", "tts_openai_model", "tts_custom_url", "profiles", "notes",
            "secret.tts_openai_key", "secret.p.groq.key", "secret.p.openai.key"))
            assertFalse(k, SecretStore.isSecretKey(k))
    }

    @Test fun migrationMovesPlainEntriesAndIsIdempotent() {
        prefs.edit()
            .putString("tts_elevenlabs_key", "el-plain-key")
            .putString("p.openai.key", "sk-legacy-plain")
            .putString("p.groq.key", "runtime-plain")
            .putString("tts_fish_key", "")
            .putString("tts_elevenlabs_model", "eleven_flash_v2_5")
            .putInt("max_steps", 40)
            .commit()

        store.migratePlain()

        assertEquals("el-plain-key", store.get("tts_elevenlabs_key"))
        assertEquals("sk-legacy-plain", store.get("p.openai.key"))
        assertEquals("runtime-plain", store.get("p.groq.key"))
        assertFalse(store.has("tts_fish_key"))
        for (k in listOf("tts_elevenlabs_key", "p.openai.key", "p.groq.key", "tts_fish_key")) assertFalse(k, prefs.contains(k))
        assertEquals("eleven_flash_v2_5", prefs.getString("tts_elevenlabs_model", null))
        assertEquals(40, prefs.getInt("max_steps", 0))
        assertNoPlaintext("el-plain-key", "sk-legacy-plain", "runtime-plain")

        val after = prefs.all.toMap()
        store.migratePlain()
        assertEquals(after, prefs.all)
        assertEquals("el-plain-key", store.get("tts_elevenlabs_key"))
    }

    @Test fun keyLossIsReportedWithoutCrashAndReentryWorks() {
        store.put("tts_openai_key", "sk-one")
        store.put("p.groq.key", "rt-two")

        cipher.lost = true
        assertNull(store.get("tts_openai_key"))
        assertFalse(store.has("p.groq.key"))
        assertEquals(listOf("p.groq.key", "tts_openai_key"), store.unreadable())

        // Saving on a lost key replaces the key; the other old secret stays unreadable (now AEADBadTagException).
        store.put("tts_openai_key", "sk-new")
        assertEquals(1, cipher.resets)
        assertEquals("sk-new", store.get("tts_openai_key"))
        assertNull(store.get("p.groq.key"))
        assertEquals(listOf("p.groq.key"), store.unreadable())

        store.put("p.groq.key", "rt-new")
        assertEquals("rt-new", store.get("p.groq.key"))
        assertEquals(emptyList<String>(), store.unreadable())
        assertEquals(1, cipher.resets)
    }

    @Test fun corruptValueIsUnreadableNotACrash() {
        prefs.edit().putString("secret.x", "!!:??").putString("secret.y", "no-separator").commit()
        assertNull(store.get("x"))
        assertNull(store.get("y"))
        assertEquals(listOf("x", "y"), store.unreadable())
    }
}
