package dev.burakbey.jarvis.policy

import java.util.concurrent.ConcurrentHashMap

/**
 * Decides whether a shell command may run. Each part of a chained command is checked and the strictest verdict wins;
 * within a part an enabled DENY rule beats CONFIRM, which beats ALLOW, and a part no rule matches needs confirmation.
 *
 * Built-in checks run before the rules and cannot be switched off:
 * - command or process substitution, here-documents and unbalanced quotes are denied;
 * - redirection to or from a file outside [appDirs] (other than /dev/null or another descriptor) is denied;
 * - rm, rmdir, unlink, mv, truncate or shred with a path outside [appDirs] is denied ("deletes outside the app folders");
 * - variables, wildcards, environment assignments, eval and xargs raise ALLOW to CONFIRM, since the real words are unknown.
 * `sh -c`, `bash -c` and `su -c` check their inner command; env, nohup, exec, busybox, toybox, eval and xargs are
 * stripped so the command they run is checked.
 */
class CommandPolicy(private val rules: () -> List<CommandRule>, private val appDirs: List<String>) {
    private val dirs = appDirs.map(::normalizePath)
    private val regexes = ConcurrentHashMap<String, Regex>()

    fun check(command: String): PolicyVerdict = check(command, rules().filter { it.enabled }, 0)

    fun checkIntent(action: String?, data: String?, pkg: String?, component: String?, extras: Map<String, String>): PolicyVerdict {
        val active = rules().filter { it.enabled }
        val verdict = check(amStartCommand(action, data, pkg, component, extras), active, 0)
        if (data == null) return verdict
        // REGEX rules also see the bare data URI, so anchored patterns work for it.
        val rule = active.filter { it.type == MatchType.REGEX && regex(it.pattern).containsMatchIn(data) }.maxByOrNull { it.action }
            ?: return verdict
        return if (rule.action > verdict.action) PolicyVerdict(rule.action, rule, data, reason(rule)) else verdict
    }

    private fun check(command: String, active: List<CommandRule>, depth: Int): PolicyVerdict {
        if (depth > MAX_DEPTH) return PolicyVerdict(RuleAction.DENY, null, command, "commands nested too deeply")
        val parts = ShellParser.parse(command)
        if (parts.isEmpty()) return PolicyVerdict(RuleAction.CONFIRM, null, null, "empty command")
        return parts.map { part(it, active, depth) }.reduce { a, b -> if (b.action > a.action) b else a }
    }

    private fun part(part: ShellPart, active: List<CommandRule>, depth: Int): PolicyVerdict {
        fun deny(reason: String) = PolicyVerdict(RuleAction.DENY, null, part.text, reason)
        part.denials.firstOrNull()?.let { return deny(it) }
        part.redirects.firstNotNullOfOrNull(::redirectProblem)?.let { return deny(it) }

        val floors = ArrayList<String>()
        if (part.expands) floors += "uses shell variables"
        if (part.globs) floors += "uses wildcards"
        var tokens = part.tokens
        var unknownArgs = false
        var inner: PolicyVerdict? = null
        unwrap@ while (true) {
            val assignments = tokens.takeWhile { ASSIGNMENT.matches(it) }.size
            if (assignments > 0) {
                floors += "sets environment variables"
                tokens = tokens.drop(assignments)
            }
            val name = tokens.firstOrNull()?.substringAfterLast('/') ?: break
            when (name) {
                "nohup", "exec", "busybox", "toybox" -> tokens = tokens.drop(1)
                "env" -> tokens = dropOptions(tokens, ENV_VALUED)
                "xargs" -> {
                    floors += "xargs adds words it reads from input"
                    unknownArgs = true
                    tokens = dropOptions(tokens, XARGS_VALUED)
                }
                "eval" -> {
                    floors += "eval runs text as a command"
                    inner = check(tokens.drop(1).joinToString(" "), active, depth + 1)
                    tokens = emptyList()
                    break@unwrap
                }
                in SHELLS -> {
                    val flag = tokens.indexOfFirst { it == "-c" || it == "--command" || (name != "su" && SHELL_C.matches(it)) }
                    if (flag > 0) {
                        inner = check(tokens.getOrNull(flag + 1).orEmpty(), active, depth + 1)
                        tokens = emptyList()
                        break@unwrap
                    }
                    // `su 0 cmd …` runs cmd as that user.
                    if (name != "su" || tokens.size < 2) break@unwrap
                    tokens = tokens.drop(if (SU_USER.matches(tokens[1])) 2 else 1)
                }
                else -> break@unwrap
            }
        }

        val words = if (tokens.isEmpty()) tokens else listOf(tokens[0].substringAfterLast('/')) + tokens.drop(1)
        deleteProblem(words, unknownArgs)?.let { return deny(it) }

        val rule = active.filter { matches(it, words, part) }.maxByOrNull { it.action }
        var verdict = when {
            rule != null -> PolicyVerdict(rule.action, rule, part.text, reason(rule))
            inner != null -> inner
            else -> PolicyVerdict(RuleAction.CONFIRM, null, part.text, "no rule matched")
        }
        if (inner != null && inner.action > verdict.action) verdict = inner
        if (verdict.action == RuleAction.ALLOW && floors.isNotEmpty()) verdict = PolicyVerdict(RuleAction.CONFIRM, null, part.text, floors.first())
        return verdict
    }

    private fun reason(rule: CommandRule) = "${rule.id}: ${rule.note.ifBlank { rule.pattern }}"

    private fun matches(rule: CommandRule, words: List<String>, part: ShellPart): Boolean = when (rule.type) {
        MatchType.PREFIX -> {
            val prefix = rule.pattern.trim().split(SPACE)
            words.size >= prefix.size && prefix.indices.all { words[it] == prefix[it] }
        }
        MatchType.REGEX -> regex(rule.pattern).containsMatchIn(words.joinToString(" "))
        MatchType.PACKAGE -> {
            val pkg = rule.pattern.trim()
            words.any { it == pkg || it.startsWith("$pkg/") || it == "package:$pkg" }
        }
        MatchType.PATH -> {
            val dir = normalizePath(rule.pattern.trim())
            // Every word of the part, wrappers included, and every redirection target.
            (part.tokens.asSequence() + part.redirects.asSequence().mapNotNull { it.target }).flatMap(::pathsIn).any { inside(it, dir) }
        }
        MatchType.SETTING_KEY -> settingKey(words) == rule.pattern.trim()
    }

    private fun regex(pattern: String) = regexes.getOrPut(pattern) { Regex(pattern) }

    private fun redirectProblem(redirect: Redirect): String? {
        val target = redirect.target ?: return "redirection without a file"
        if ((redirect.op == ">&" || redirect.op == "<&") && DESCRIPTOR.matches(target)) return null
        if (target == "/dev/null" || isInApp(target)) return null
        val direction = if (redirect.op.startsWith("<")) "from" else "to"
        return "redirects $direction $target outside the app folders"
    }

    private fun deleteProblem(words: List<String>, unknownArgs: Boolean): String? {
        val name = words.firstOrNull() ?: return null
        if (name !in DELETERS) return null
        if (unknownArgs) return DELETES_OUTSIDE
        val valued = DELETE_VALUED[name].orEmpty()
        var options = true
        var i = 1
        while (i < words.size) {
            val word = words[i]
            when {
                options && word == "--" -> options = false
                options && word.length > 1 && word.startsWith("-") -> if (word in valued) i++
                !isInApp(word) -> return DELETES_OUTSIDE
            }
            i++
        }
        return null
    }

    private fun isInApp(path: String) = path.startsWith("/") && normalizePath(path).let { p -> dirs.any { inside(p, it) } }

    private fun settingKey(words: List<String>): String? {
        val args = if (words.getOrNull(0) == "cmd") words.drop(1) else words
        if (args.getOrNull(0) != "settings") return null
        var i = 1
        while (i < args.size && args[i].startsWith("-")) i += if (args[i] == "--user") 2 else 1
        if (args.getOrNull(i) != "put" && args.getOrNull(i) != "delete") return null
        return args.getOrNull(i + 2)
    }

    private fun dropOptions(tokens: List<String>, valued: Set<String>): List<String> {
        var i = 1
        while (i < tokens.size && tokens[i].startsWith("-")) i += if (tokens[i] in valued) 2 else 1
        return tokens.drop(i)
    }

    internal companion object {
        private const val MAX_DEPTH = 8
        const val DELETES_OUTSIDE = "deletes outside the app folders"
        private val SPACE = Regex("\\s+")
        private val ASSIGNMENT = Regex("[A-Za-z_][A-Za-z0-9_]*=.*", RegexOption.DOT_MATCHES_ALL)
        private val DESCRIPTOR = Regex("\\d+|-")
        private val SHELL_C = Regex("-[A-Za-z]*c[A-Za-z]*")
        private val SU_USER = Regex("\\d+|root|shell|system")
        private val SHELLS = setOf("sh", "bash", "mksh", "ash", "dash", "zsh", "su")
        private val ENV_VALUED = setOf("-u", "--unset", "-C", "--chdir")
        private val XARGS_VALUED = setOf("-n", "-L", "-l", "-P", "-s", "-d", "-E", "-e", "-I", "-i", "-a")
        private val DELETERS = setOf("rm", "rmdir", "unlink", "mv", "truncate", "shred")
        private val DELETE_VALUED = mapOf(
            "truncate" to setOf("-s", "-r", "--size", "--reference"),
            "shred" to setOf("-n", "-s", "--iterations", "--size"),
            "mv" to setOf("-S", "--suffix"),
        )

        private const val STORAGE = "/storage/emulated/0"
        private val STORAGE_ALIASES = listOf(
            "/sdcard", "/storage/self/primary", "/mnt/sdcard", "/mnt/user/0/primary", "/mnt/user/0/emulated/0",
            "/mnt/runtime/default/emulated/0", "/mnt/runtime/read/emulated/0", "/mnt/runtime/write/emulated/0",
            "/mnt/pass_through/0/emulated/0", "/data/media/0",
        )
        private val PROC_ROOT = Regex("^/proc/[^/]+/root(?=/|$)")

        /** Resolves `.`, `..`, repeated and trailing slashes, and the many names of shared storage and app data. */
        fun normalizePath(path: String): String {
            val segments = ArrayList<String>()
            for (segment in path.split('/')) when (segment) {
                "", "." -> Unit
                ".." -> segments.removeLastOrNull()
                else -> segments += segment
            }
            var p = "/" + segments.joinToString("/")
            while (PROC_ROOT.containsMatchIn(p)) p = p.replace(PROC_ROOT, "").ifEmpty { "/" }
            STORAGE_ALIASES.firstOrNull { p == it || p.startsWith("$it/") }?.let { p = STORAGE + p.substring(it.length) }
            if (p == "/data/data" || p.startsWith("/data/data/")) p = "/data/user/0" + p.substring("/data/data".length)
            return p
        }

        private fun inside(path: String, dir: String) = dir == "/" || path == dir || path.startsWith("$dir/")

        /** Absolute paths a word names: the word itself, a `--opt=/path` value, or a file:// URI. */
        private fun pathsIn(word: String): Sequence<String> = sequence {
            if (word.startsWith("/")) yield(normalizePath(word))
            if (word.startsWith("file:///")) yield(normalizePath(word.removePrefix("file://")))
            val eq = word.indexOf("=/")
            if (eq >= 0) yield(normalizePath(word.substring(eq + 1)))
        }
    }
}

/** An `am start` command line for an intent, every value single-quoted for the shell. */
fun amStartCommand(action: String?, data: String?, pkg: String?, component: String?, extras: Map<String, String>): String =
    buildString {
        append("am start")
        action?.let { append(" -a ").append(quote(it)) }
        data?.let { append(" -d ").append(quote(it)) }
        pkg?.let { append(" -p ").append(quote(it)) }
        component?.let { append(" -n ").append(quote(it)) }
        for ((key, value) in extras) append(" --es ").append(quote(key)).append(' ').append(quote(value))
    }

private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"
