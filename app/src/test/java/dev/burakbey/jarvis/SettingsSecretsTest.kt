package dev.burakbey.jarvis

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import dev.burakbey.jarvis.security.FakeSecretCipher
import dev.burakbey.jarvis.security.SecretStore
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** API keys saved by Settings never sit in the prefs file as plain text, and older plain-text keys get moved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsSecretsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val prefs: SharedPreferences = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
    private val cipher = FakeSecretCipher()

    @Before fun setUp() {
        prefs.edit().clear().commit()
        SecretStore.defaultCipher = cipher
    }

    /** Checks both the in-memory prefs and the XML file Android writes them to. */
    private fun assertNowhere(vararg plain: String) {
        prefs.edit().commit() // waits for earlier apply() writes to reach the file
        val xml = File(ctx.dataDir, "shared_prefs/jarvis.xml").readText()
        for (p in plain) {
            assertFalse("$p in prefs", prefs.all.values.any { it.toString().contains(p) })
            assertFalse("$p in jarvis.xml", xml.contains(p))
        }
    }

    @Test fun savedKeysAreEncrypted() {
        val settings = Settings(ctx)
        settings.saveProfile(ModelProfile(id = "m1", name = "Claude", providerId = "anthropic", baseUrl = "https://api.anthropic.com", apiKey = "sk-ant-secret", model = "m"))
        settings.saveCloudVoice(CloudVoiceConfig("elevenlabs", "el-secret", "eleven_flash_v2_5", "v", "https://api.elevenlabs.io/v1"))

        assertNowhere("sk-ant-secret", "el-secret")
        val fresh = Settings(ctx)
        assertEquals("sk-ant-secret", fresh.profiles().single().apiKey)
        assertEquals("el-secret", fresh.cloudVoice("elevenlabs").apiKey)

        fresh.deleteProfile("m1")
        assertEquals(listOf("tts_elevenlabs_key"), SecretStore(prefs).names())
    }

    @Test fun plainKeysFromEarlierVersionsAreMovedOnce() {
        // How earlier versions saved a profile: the key inside the JSON.
        val profile = ModelProfile(id = "m1", name = "GPT", providerId = "openai", baseUrl = "https://api.openai.com/v1", apiKey = "", model = "gpt-5")
            .toJson().put("key", "sk-profile-plain")
        prefs.edit()
            .putString("profiles", JSONArray().put(profile).toString())
            .putString("primary", "m1")
            .putString("tts_fish_key", "fish-plain")
            .putString("p.groq.key", "groq-legacy-plain")
            .commit()

        Settings(ctx).migrateSecrets()

        assertNowhere("sk-profile-plain", "fish-plain", "groq-legacy-plain")
        assertFalse(prefs.contains("tts_fish_key"))
        assertFalse(prefs.contains("p.groq.key"))
        val settings = Settings(ctx)
        assertEquals("sk-profile-plain", settings.profiles().single().apiKey)
        assertEquals("fish-plain", settings.cloudVoice("fish").apiKey)
        // Profiles replaced the per-provider keys; the encrypted copy is dropped too.
        assertEquals(listOf("profile.m1.key", "tts_fish_key"), SecretStore(prefs).names().sorted())

        val before = prefs.all.toMap()
        Settings(ctx).migrateSecrets()
        assertEquals(before, prefs.all)
    }

    @Test fun legacyProviderKeysStillCreateProfiles() {
        prefs.edit().putString("p.anthropic.key", "sk-old-plain").putString("provider", "anthropic").commit()

        Settings(ctx).migrateSecrets()

        assertEquals(listOf("anthropic"), Settings(ctx).profiles().map { it.providerId })
        assertNowhere("sk-old-plain")
        assertTrue(SecretStore(prefs).names().isEmpty())
    }

    @Test fun lostKeysAreListedUntilEnteredAgain() {
        Settings(ctx).apply {
            saveProfile(ModelProfile(id = "m1", name = "Claude", providerId = "anthropic", baseUrl = "https://api.anthropic.com", apiKey = "sk-1", model = "m"))
            saveCloudVoice(CloudVoiceConfig("elevenlabs", "el-1", "eleven_flash_v2_5", "v", "https://api.elevenlabs.io/v1"))
        }
        cipher.lost = true // e.g. the screen lock was removed

        val settings = Settings(ctx)
        assertEquals("", settings.profiles().single().apiKey)
        assertEquals(listOf("Claude", "ElevenLabs voice"), settings.lostKeys())

        // Leaving the key field empty doesn't count as entering it again.
        settings.saveCloudVoice(settings.cloudVoice("elevenlabs"))
        assertEquals(listOf("Claude", "ElevenLabs voice"), settings.lostKeys())

        settings.saveCloudVoice(settings.cloudVoice("elevenlabs").copy(apiKey = "el-2"))
        assertEquals("el-2", Settings(ctx).cloudVoice("elevenlabs").apiKey)
        assertEquals(listOf("Claude"), settings.lostKeys())

        settings.forgetLostKeys()
        assertEquals(emptyList<String>(), settings.lostKeys())
        assertEquals("el-2", Settings(ctx).cloudVoice("elevenlabs").apiKey)
    }
}
