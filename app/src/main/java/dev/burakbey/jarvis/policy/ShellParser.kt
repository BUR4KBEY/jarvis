package dev.burakbey.jarvis.policy

/** One simple command of a command line: its words after quote removal, its redirections and what the shell would expand. */
internal class ShellPart(
    val text: String,
    val tokens: List<String>,
    val redirects: List<Redirect>,
    /** Reasons this part must be refused outright, found while reading it. */
    val denials: List<String>,
    /** Uses `$NAME`, `${…}`, `$'…'`, a leading `~` and similar, so the real words are unknown. */
    val expands: Boolean,
    /** Has an unquoted `*`, `?`, `[` or `{`, so the real paths are unknown. */
    val globs: Boolean,
)

/** [target] is null when the operator had no word after it. */
internal class Redirect(val op: String, val target: String?)

/**
 * A POSIX-shell-like reader: single and double quotes, backslash escapes, and the operators `;` `&&` `||` `|` `&`
 * and newline, which split the line into parts. It never expands anything; it records where the shell would.
 */
internal object ShellParser {
    const val SUBSTITUTION = "command substitution can hide another command"
    const val PROCESS_SUBSTITUTION = "process substitution can hide another command"
    const val HEREDOC = "here-documents are not supported"
    const val UNCLOSED = "unbalanced quotes"

    fun parse(command: String): List<ShellPart> = Reader(command).read()

    private fun startsExpansion(c: Char?) = c != null && (c.isLetterOrDigit() || c in "_{@*#?$!-'\"")

    private class Reader(private val s: String) {
        private val parts = ArrayList<ShellPart>()
        private var tokens = ArrayList<String>()
        private var redirects = ArrayList<Redirect>()
        private var denials = ArrayList<String>()
        private var expands = false
        private var globs = false
        private val word = StringBuilder()
        private var inWord = false
        private var wordQuoted = false
        private var pendingOp: String? = null
        private var start = 0
        private var i = 0

        fun read(): List<ShellPart> {
            while (i < s.length) {
                val c = s[i]
                val next = s.getOrNull(i + 1)
                when {
                    c == '\'' -> single()
                    c == '"' -> double()
                    c == '\\' -> {
                        if (next != null && next != '\n') append(next, quoted = true)
                        i += 2
                    }
                    c == '`' -> { denials += SUBSTITUTION; append(c); i++ }
                    c == '$' -> {
                        if (next == '(') denials += SUBSTITUTION else if (startsExpansion(next)) expands = true
                        append(c); i++
                    }
                    c == ' ' || c == '\t' -> { endWord(); i++ }
                    c == ';' || c == '\n' -> split(1)
                    c == '|' -> split(if (next == '|' || next == '&') 2 else 1)
                    c == '&' -> when (next) {
                        '>' -> { endWord(); i += 2; operator(if (s.getOrNull(i) == '>') "&>>".also { i++ } else "&>") }
                        '&' -> split(2)
                        else -> split(1)
                    }
                    c == '>' || c == '<' -> redirect(c, next)
                    else -> {
                        if (c == '*' || c == '?' || c == '[' || c == '{') globs = true
                        if (c == '~' && !inWord) expands = true
                        append(c); i++
                    }
                }
            }
            endPart(s.length)
            return parts
        }

        private fun append(c: Char, quoted: Boolean = false) {
            word.append(c)
            inWord = true
            if (quoted) wordQuoted = true
        }

        private fun single() {
            val close = s.indexOf('\'', i + 1)
            inWord = true
            wordQuoted = true
            if (close < 0) {
                denials += UNCLOSED
                word.append(s, i + 1, s.length)
                i = s.length
            } else {
                word.append(s, i + 1, close)
                i = close + 1
            }
        }

        private fun double() {
            inWord = true
            wordQuoted = true
            i++
            while (i < s.length && s[i] != '"') {
                val c = s[i]
                val next = s.getOrNull(i + 1)
                if (c == '\\' && next != null && next in "\"\\$`\n") {
                    if (next != '\n') word.append(next)
                    i += 2
                    continue
                }
                if (c == '`') denials += SUBSTITUTION
                if (c == '$') { if (next == '(') denials += SUBSTITUTION else if (startsExpansion(next)) expands = true }
                word.append(c)
                i++
            }
            if (i >= s.length) denials += UNCLOSED else i++
        }

        private fun redirect(c: Char, next: Char?) {
            if (next == '(') {
                denials += PROCESS_SUBSTITUTION
                endWord()
                i += 2
                return
            }
            // An unquoted number right before the operator is the file descriptor, not a word.
            if (inWord && !wordQuoted && word.all { it.isDigit() }) {
                word.setLength(0)
                inWord = false
            } else {
                endWord()
            }
            i++
            var op = c.toString()
            if (c == '<' && s.getOrNull(i) == '<') {
                denials += HEREDOC
                while (s.getOrNull(i) == '<') i++
                op = "<<"
            } else if (s.getOrNull(i) == c) {
                op += c
                i++
            }
            when (s.getOrNull(i)) {
                '&' -> { op += '&'; i++ }
                '|' -> if (c == '>') i++
                '>' -> if (c == '<') { op += '>'; i++ }
            }
            operator(op)
        }

        private fun operator(op: String) {
            if (pendingOp != null) redirects += Redirect(pendingOp!!, null)
            pendingOp = op
        }

        private fun endWord() {
            if (!inWord) return
            val text = word.toString()
            val op = pendingOp
            if (op != null) {
                redirects += Redirect(op, text)
                pendingOp = null
            } else {
                tokens += text
            }
            word.setLength(0)
            inWord = false
            wordQuoted = false
        }

        private fun split(width: Int) {
            endPart(i)
            i += width
            start = i
        }

        private fun endPart(end: Int) {
            endWord()
            pendingOp?.let { redirects += Redirect(it, null) }
            pendingOp = null
            if (tokens.isNotEmpty() || redirects.isNotEmpty() || denials.isNotEmpty()) {
                parts += ShellPart(s.substring(start, end).trim(), tokens, redirects, denials, expands, globs)
            }
            tokens = ArrayList()
            redirects = ArrayList()
            denials = ArrayList()
            expands = false
            globs = false
        }
    }
}
