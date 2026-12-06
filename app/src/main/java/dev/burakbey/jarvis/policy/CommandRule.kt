package dev.burakbey.jarvis.policy

/** Declared from loosest to strictest, so a larger ordinal is stricter. */
enum class RuleAction { ALLOW, CONFIRM, DENY }

enum class MatchType { PREFIX, REGEX, PACKAGE, PATH, SETTING_KEY }

data class CommandRule(
    val id: String,
    val type: MatchType,
    val pattern: String,
    val action: RuleAction,
    val note: String,
    val enabled: Boolean = true,
)

/** [rule] is null when nothing matched or a built-in check decided. [part] is the piece of the command that decided. */
data class PolicyVerdict(val action: RuleAction, val rule: CommandRule?, val part: String?, val reason: String)

/** "command | matched rule | action | user answer", one line. */
fun PolicyVerdict.logLine(command: String, answer: String? = null): String =
    "${command.replace("\n", "\\n")} | ${rule?.id ?: "none ($reason)"} | $action | ${answer ?: "-"}"

/**
 * True when replacing [old] with [new] (same rule id; null = absent) could let a command through with less checking:
 * removing or disabling an enabled DENY/CONFIRM rule, weakening its action, or changing what it matches. Adding,
 * enabling or re-pointing an ALLOW rule also counts, because it turns "ask first" into "run".
 */
fun isLoosening(old: CommandRule?, new: CommandRule?): Boolean {
    val before = old?.takeIf { it.enabled }
    val after = new?.takeIf { it.enabled }
    if (before == null) return after?.action == RuleAction.ALLOW
    if (after == null) return before.action != RuleAction.ALLOW
    if (after.action < before.action) return true
    if (after.type != before.type || after.pattern != before.pattern) {
        return before.action != RuleAction.ALLOW || after.action == RuleAction.ALLOW
    }
    return false
}

/** Whether replacing the whole list [old] with [new] loosens any rule, matched by id. Order never matters. */
fun isLoosening(old: List<CommandRule>, new: List<CommandRule>): Boolean {
    val before = old.associateBy { it.id }
    val after = new.associateBy { it.id }
    return (before.keys + after.keys).any { isLoosening(before[it], after[it]) }
}

object DefaultRules {
    private fun allow(id: String, pattern: String, note: String) = CommandRule("allow-$id", MatchType.PREFIX, pattern, RuleAction.ALLOW, note)
    private fun confirm(id: String, pattern: String, note: String) = CommandRule("confirm-$id", MatchType.PREFIX, pattern, RuleAction.CONFIRM, note)
    private fun deny(id: String, type: MatchType, pattern: String, note: String) = CommandRule("deny-$id", type, pattern, RuleAction.DENY, note)

    val all: List<CommandRule> = listOf(
        allow("getprop", "getprop", "Reads system properties"),
        allow("dumpsys", "dumpsys", "Reads system service state"),
        allow("pm-list", "pm list", "Lists packages, permissions and features"),
        allow("settings-get", "settings get", "Reads a setting"),
        allow("cmd-package-list", "cmd package list", "Lists packages"),
        allow("content-query", "content query", "Reads from a content provider"),
        allow("ls", "ls", "Lists files"),
        allow("cat", "cat", "Reads a file"),
        CommandRule(
            "allow-media-keys", MatchType.REGEX,
            """^input keyevent (KEYCODE_)?(MEDIA_[A-Z_]+|VOLUME_UP|VOLUME_DOWN|VOLUME_MUTE|HEADSETHOOK|MUTE|85|86|87|88|89|90|126|127|24|25|164)$""",
            RuleAction.ALLOW, "Media and volume keys",
        ),
        // The agent's input route; taps on Send/Pay/Delete-style labels still ask first (PhoneAgent).
        allow("input-tap", "input tap", "Taps the screen"),
        allow("input-swipe", "input swipe", "Swipes or scrolls the screen"),
        CommandRule(
            "allow-nav-keys", MatchType.REGEX,
            // No ENTER or DPAD_CENTER: in a chat they send the message.
            """^input keyevent (KEYCODE_)?(BACK|HOME|APP_SWITCH|PAGE_UP|PAGE_DOWN|MOVE_HOME|MOVE_END|3|4|187)$""",
            RuleAction.ALLOW, "Back, home, recents and navigation keys",
        ),
        confirm("settings-put", "settings put", "Changes a setting"),
        confirm("pm-disable", "pm disable", "Disables an app"),
        confirm("pm-disable-user", "pm disable-user", "Disables an app"),
        confirm("pm-enable", "pm enable", "Enables an app"),
        confirm("pm-clear", "pm clear", "Erases an app's data"),
        confirm("pm-grant", "pm grant", "Grants an app a permission"),
        confirm("pm-revoke", "pm revoke", "Takes a permission from an app"),
        confirm("am-force-stop", "am force-stop", "Force-stops an app"),
        confirm("svc", "svc", "Switches Wi-Fi, data, Bluetooth or power"),
        confirm("input-text", "input text", "Types text"),
        deny("reboot", MatchType.PREFIX, "reboot", "Restarts the phone"),
        deny("svc-reboot", MatchType.PREFIX, "svc power reboot", "Restarts the phone"),
        deny("svc-shutdown", MatchType.PREFIX, "svc power shutdown", "Turns the phone off"),
        deny("pm-uninstall", MatchType.PREFIX, "pm uninstall", "Uninstalls an app"),
        deny("cmd-package-uninstall", MatchType.PREFIX, "cmd package uninstall", "Uninstalls an app"),
        deny("vpn-app", MatchType.SETTING_KEY, "always_on_vpn_app", "Changes the always-on VPN"),
        deny("vpn-lockdown", MatchType.SETTING_KEY, "always_on_vpn_lockdown", "Changes the VPN lockdown"),
        deny("tailscale", MatchType.PACKAGE, "com.tailscale.ipn", "Leaves the Tailscale VPN alone"),
        deny("user-cacerts", MatchType.PATH, "/data/misc/user/0/cacerts-added", "Trusted certificates"),
        deny("apex-cacerts", MatchType.PATH, "/apex/com.android.conscrypt/cacerts", "Trusted certificates"),
        deny("system-cacerts", MatchType.PATH, "/system/etc/security/cacerts", "Trusted certificates"),
        deny("dcim", MatchType.PATH, "/sdcard/DCIM", "Camera photos and videos"),
        deny("pictures", MatchType.PATH, "/sdcard/Pictures", "Pictures"),
        deny("movies", MatchType.PATH, "/sdcard/Movies", "Videos"),
        deny("android-media", MatchType.PATH, "/sdcard/Android/media", "App media such as chat photos"),
        deny("cert-install", MatchType.REGEX, """android\.credentials\.INSTALL|com\.android\.certinstaller|INSTALL_AS_USER""", "Installs a certificate"),
        deny("media-uris", MatchType.REGEX, """content://media/[^ ]*/(images|video)(/|\b)""", "Photos and videos in the media store"),
    )
}
