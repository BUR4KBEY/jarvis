package dev.burakbey.jarvis.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandPolicyTest {
    private val app = "/data/user/0/dev.burakbey.jarvis"
    private var rules = DefaultRules.all
    private val policy = CommandPolicy({ rules }, listOf(app))

    private fun action(command: String) = policy.check(command).action

    @Test fun prefixRules() {
        val verdict = policy.check("getprop ro.build.version.sdk")
        assertEquals(RuleAction.ALLOW, verdict.action)
        assertEquals("allow-getprop", verdict.rule?.id)
        assertEquals(RuleAction.ALLOW, action("/system/bin/getprop ro.build.version.sdk"))
        assertEquals(RuleAction.CONFIRM, action("pm clear com.example"))
        assertEquals(RuleAction.DENY, action("pm uninstall com.example"))
        assertEquals(RuleAction.CONFIRM, action("pm uninstallx com.example"))
    }

    @Test fun regexRules() {
        assertEquals(RuleAction.ALLOW, action("input keyevent KEYCODE_MEDIA_PLAY_PAUSE"))
        assertEquals(RuleAction.ALLOW, action("input keyevent 85"))
        assertEquals(RuleAction.CONFIRM, action("input keyevent 26"))
        assertEquals(RuleAction.ALLOW, action("input tap 540 1200"))
        assertEquals(RuleAction.ALLOW, action("input keyevent KEYCODE_BACK"))
        assertEquals(RuleAction.CONFIRM, action("input keyevent KEYCODE_ENTER"))
        assertEquals(RuleAction.CONFIRM, action("input tap 540 1200; input text hi"))
        assertEquals(RuleAction.DENY, action("am start -a android.credentials.INSTALL"))
    }

    @Test fun packageRules() {
        assertEquals(RuleAction.DENY, action("am start -n com.tailscale.ipn/.MainActivity"))
        assertEquals(RuleAction.DENY, action("am force-stop com.tailscale.ipn"))
        assertEquals(RuleAction.DENY, action("pm clear package:com.tailscale.ipn"))
        assertEquals(RuleAction.DENY, policy.checkIntent(null, null, "com.tailscale.ipn", null, emptyMap()).action)
        assertEquals(RuleAction.DENY, policy.checkIntent("android.intent.action.MAIN", null, null, "com.tailscale.ipn/.MainActivity", emptyMap()).action)
        assertEquals(RuleAction.CONFIRM, action("am force-stop com.tailscale.ipnx"))
    }

    @Test fun pathRules() {
        assertEquals(RuleAction.DENY, action("cat /sdcard/DCIM/../DCIM/x"))
        assertEquals(RuleAction.DENY, action("cat /storage/emulated/0/DCIM/x"))
        assertEquals(RuleAction.DENY, action("ls /storage/self/primary/Pictures/"))
        assertEquals(RuleAction.DENY, action("cat //sdcard/./Movies//a.mp4"))
        assertEquals(RuleAction.DENY, action("ls /proc/self/root/sdcard/DCIM"))
        assertEquals(RuleAction.ALLOW, action("cat /sdcard/Download/x"))
        assertEquals(RuleAction.ALLOW, action("ls /sdcard/DCIMx"))
    }

    @Test fun settingKeyRules() {
        assertEquals(RuleAction.DENY, action("settings put secure always_on_vpn_app x"))
        assertEquals(RuleAction.DENY, action("settings --user 0 put secure always_on_vpn_lockdown 1"))
        assertEquals(RuleAction.CONFIRM, action("settings put system screen_brightness 100"))
        assertEquals(RuleAction.ALLOW, action("settings get secure always_on_vpn_app"))
    }

    @Test fun denyWinsThenConfirmThenAllow() {
        val verdict = policy.check("svc power reboot")
        assertEquals(RuleAction.DENY, verdict.action)
        assertEquals("deny-svc-reboot", verdict.rule?.id)
        assertEquals(RuleAction.DENY, action("content query --uri content://media/external/images/media"))
    }

    @Test fun unmatchedNeedsConfirmation() {
        val verdict = policy.check("whoami")
        assertEquals(RuleAction.CONFIRM, verdict.action)
        assertNull(verdict.rule)
        assertEquals("no rule matched", verdict.reason)
    }

    @Test fun disabledRulesAreIgnored() {
        rules = DefaultRules.all.map { if (it.id == "deny-pm-uninstall") it.copy(enabled = false) else it }
        assertEquals(RuleAction.CONFIRM, action("pm uninstall com.example"))
    }

    @Test fun chainedCommandsTakeTheStrictestPart() {
        for (command in listOf("getprop; pm uninstall x", "getprop && pm uninstall x", "getprop || pm uninstall x", "getprop\npm uninstall x", "getprop & pm uninstall x")) {
            val verdict = policy.check(command)
            assertEquals(command, RuleAction.DENY, verdict.action)
            assertEquals(command, "pm uninstall x", verdict.part)
        }
        assertEquals(RuleAction.CONFIRM, action("getprop | sh"))
        assertEquals(RuleAction.ALLOW, action("getprop && getprop ro.product.model"))
    }

    @Test fun quotesKeepOperatorsInsideOnePart() {
        val parts = ShellParser.parse("echo 'a;b'")
        assertEquals(1, parts.size)
        assertEquals(listOf("echo", "a;b"), parts[0].tokens)
        assertEquals(listOf("echo", "a b\"c", "d\\e"), ShellParser.parse("echo \"a b\\\"c\" d\\\\e")[0].tokens)
    }

    @Test fun substitutionIsDenied() {
        for (command in listOf("getprop $(pm uninstall x)", "getprop `id`", "getprop \"$(id)\"", "cat <(id)", "getprop > >(sh)")) {
            val verdict = policy.check(command)
            assertEquals(command, RuleAction.DENY, verdict.action)
            assertNull(command, verdict.rule)
        }
        assertEquals(RuleAction.ALLOW, action("getprop '$(id)'"))
    }

    @Test fun redirection() {
        assertEquals(RuleAction.DENY, action("getprop > /sdcard/x"))
        assertEquals(RuleAction.DENY, action("getprop >> /sdcard/x"))
        assertEquals(RuleAction.DENY, action("getprop &> /sdcard/x"))
        assertEquals(RuleAction.DENY, action("cat < /sdcard/Download/x"))
        assertEquals(RuleAction.DENY, action("getprop > out.txt"))
        assertEquals(RuleAction.DENY, action("getprop >"))
        assertEquals(RuleAction.ALLOW, action("getprop 2>&1"))
        assertEquals(RuleAction.ALLOW, action("getprop >&2"))
        assertEquals(RuleAction.ALLOW, action("getprop 2>/dev/null"))
        assertEquals(RuleAction.ALLOW, action("getprop > $app/files/out"))
        assertEquals(RuleAction.ALLOW, action("getprop > /data/data/dev.burakbey.jarvis/files/out"))
    }

    @Test fun deletingOutsideTheAppFoldersIsDenied() {
        val verdict = policy.check("rm /sdcard/DCIM/a.jpg")
        assertEquals(RuleAction.DENY, verdict.action)
        assertEquals(CommandPolicy.DELETES_OUTSIDE, policy.check("rm -rf /sdcard/Download/a").reason)
        assertEquals(RuleAction.DENY, action("mv $app/files/a /sdcard/Download/a"))
        assertEquals(RuleAction.DENY, action("rm cache/x"))
        assertEquals(RuleAction.DENY, action("xargs rm"))
        assertEquals(RuleAction.DENY, action("busybox rm /sdcard/a"))
        assertNotEquals(RuleAction.DENY, action("rm $app/cache/x"))
        assertNotEquals(RuleAction.DENY, action("rm -f -- $app/cache/x $app/files/y"))
        assertNotEquals(RuleAction.DENY, action("truncate -s 0 $app/files/log"))
    }

    @Test fun wrappersAreLookedThrough() {
        assertEquals(RuleAction.DENY, action("sh -c 'pm uninstall x'"))
        assertEquals(RuleAction.DENY, action("bash -ec \"getprop; reboot\""))
        assertEquals(RuleAction.DENY, action("su -c 'pm uninstall x'"))
        assertEquals(RuleAction.DENY, action("su 0 pm uninstall x"))
        assertEquals(RuleAction.DENY, action("nohup env FOO=1 pm uninstall x"))
        assertEquals(RuleAction.DENY, action("eval 'pm uninstall x'"))
        assertEquals(RuleAction.ALLOW, action("sh -c getprop"))
        assertEquals(RuleAction.CONFIRM, action("eval getprop"))
        assertEquals(RuleAction.CONFIRM, action("FOO=1 getprop"))
        assertEquals(RuleAction.CONFIRM, action("cat \$HOME/x"))
        assertEquals(RuleAction.CONFIRM, action("cat /sdcard/*/x"))
    }

    @Test fun intentData() {
        assertEquals(RuleAction.DENY, policy.checkIntent(null, "content://media/external/images/media/5", null, null, emptyMap()).action)
        assertEquals(RuleAction.DENY, policy.checkIntent("android.intent.action.VIEW", "file:///sdcard/DCIM/a.jpg", null, null, emptyMap()).action)
    }

    @Test fun amStartCommandQuotesEveryValue() {
        val command = amStartCommand("android.intent.action.VIEW", "https://x.test/?a=1&b=2", "com.example", "com.example/.Main", mapOf("q" to "it's \$(id)"))
        assertEquals(
            "am start -a 'android.intent.action.VIEW' -d 'https://x.test/?a=1&b=2' -p 'com.example' -n 'com.example/.Main' --es 'q' 'it'\\''s \$(id)'",
            command,
        )
        val parts = ShellParser.parse(command)
        assertEquals(1, parts.size)
        assertTrue(parts[0].denials.isEmpty())
        assertEquals("it's \$(id)", parts[0].tokens.last())
    }

    @Test fun normalizesPaths() {
        assertEquals("/storage/emulated/0/DCIM/x", CommandPolicy.normalizePath("/sdcard//DCIM/./a/../x/"))
        assertEquals("/storage/emulated/0", CommandPolicy.normalizePath("/mnt/user/0/primary"))
        assertEquals("/data/user/0/p/files", CommandPolicy.normalizePath("/data/data/p/files"))
        assertEquals("/", CommandPolicy.normalizePath("/../.."))
    }

    @Test fun logLine() {
        val verdict = policy.check("reboot")
        assertEquals("reboot | deny-reboot | DENY | no", verdict.logLine("reboot", "no"))
        assertEquals("a\\nb | none (no rule matched) | CONFIRM | -", PolicyVerdict(RuleAction.CONFIRM, null, "b", "no rule matched").logLine("a\nb"))
    }

    @Test fun loosening() {
        val deny = CommandRule("r", MatchType.PREFIX, "reboot", RuleAction.DENY, "")
        val allow = CommandRule("a", MatchType.PREFIX, "ls", RuleAction.ALLOW, "")
        assertTrue(isLoosening(deny, null))
        assertTrue(isLoosening(deny, deny.copy(enabled = false)))
        assertTrue(isLoosening(deny, deny.copy(action = RuleAction.CONFIRM)))
        assertTrue(isLoosening(deny, deny.copy(pattern = "rebootx")))
        assertTrue(isLoosening(deny, deny.copy(type = MatchType.REGEX)))
        assertTrue(isLoosening(null, allow))
        assertTrue(isLoosening(allow.copy(enabled = false), allow))
        assertTrue(isLoosening(allow, allow.copy(pattern = "cat")))
        assertFalse(isLoosening(deny, deny.copy(note = "changed")))
        assertFalse(isLoosening(deny.copy(action = RuleAction.CONFIRM), deny))
        assertFalse(isLoosening(null, deny))
        assertFalse(isLoosening(deny.copy(enabled = false), deny))
        assertFalse(isLoosening(deny.copy(enabled = false), null))
        assertFalse(isLoosening(allow, null))
        assertFalse(isLoosening(allow, allow.copy(action = RuleAction.CONFIRM)))

        assertFalse(isLoosening(listOf(deny, allow), listOf(allow, deny)))
        assertTrue(isLoosening(DefaultRules.all + deny.copy(id = "user-x"), DefaultRules.all))
        assertFalse(isLoosening(DefaultRules.all, DefaultRules.all + deny.copy(id = "user-x")))
    }
}
