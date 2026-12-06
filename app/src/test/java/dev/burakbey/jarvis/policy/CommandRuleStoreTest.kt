package dev.burakbey.jarvis.policy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CommandRuleStoreTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val custom = listOf(
        CommandRule("user-1", MatchType.PREFIX, "getprop", RuleAction.DENY, "no props"),
        CommandRule("user-2", MatchType.REGEX, "^ls( |$)", RuleAction.ALLOW, "", enabled = false),
        CommandRule("user-3", MatchType.PATH, "/sdcard/Secret", RuleAction.DENY, "it's \"secret\""),
    )

    @Test fun seedsDefaults() {
        assertEquals(DefaultRules.all, CommandRuleStore(ctx).rules())
    }

    @Test fun exportImportRoundTrip() {
        val store = CommandRuleStore(ctx)
        store.save(custom)
        val json = store.exportJson()
        store.resetToDefaults()
        assertEquals(DefaultRules.all, store.rules())
        assertEquals(custom, store.importJson(json))
        assertEquals(custom, CommandRuleStore(ctx).rules())
    }

    @Test fun invalidImportsChangeNothing() {
        val store = CommandRuleStore(ctx)
        store.save(custom)
        fun rule(id: String, type: String, pattern: String, action: String = "DENY") =
            """{"id":"$id","type":"$type","pattern":"$pattern","action":"$action"}"""
        val bad = listOf(
            """{"rules":[${rule("a", "REGEX", "(")}]}""",
            """{"rules":[${rule("a", "GLOB", "x")}]}""",
            """{"rules":[${rule("a", "PREFIX", "x", "MAYBE")}]}""",
            """{"rules":[${rule("a", "PREFIX", "x")},${rule("a", "PREFIX", "y")}]}""",
            """{"rules":[${rule("a", "PATH", "sdcard")}]}""",
            """{"rules":[{"id":"a"}]}""",
            "not json",
        )
        for (json in bad) {
            assertThrows(json, IllegalArgumentException::class.java) { store.importJson(json) }
            assertEquals(json, custom, store.rules())
        }
        assertThrows(IllegalArgumentException::class.java) { store.save(custom + custom.first()) }
        assertEquals(custom, store.rules())
    }

    @Test fun policyReadsEditsLive() {
        val store = CommandRuleStore(ctx)
        val policy = CommandPolicy(store::rules, listOf(ctx.dataDir.path))
        assertEquals(RuleAction.ALLOW, policy.check("getprop").action)
        CommandRuleStore(ctx).save(custom)
        assertEquals(RuleAction.DENY, policy.check("getprop").action)
        assertEquals(RuleAction.CONFIRM, policy.check("ls").action)
    }
}
