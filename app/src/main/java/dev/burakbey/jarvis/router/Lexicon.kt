package dev.burakbey.jarvis.router

/** Turns what the speech recognizer heard into one plain, lower-case form the command parser can match. Pure logic. */
object Lexicon {
    private val AM_PM = Regex("""\b([ap])\.\s?m\b\.?""")
    private val PUNCTUATION = Regex("""[^\p{L}\p{M}\p{N}:+\s]""")
    private val LEADING_PHRASES = listOf("can you", "could you", "would you", "will you", "can u")
    private val LEADING = setOf("hey", "hi", "ok", "okay", "jarvis", "please", "plz", "pls", "kindly")
    private val TRAILING = setOf("please", "plz", "pls", "now")

    /** Lower-case, no punctuation, single spaces. */
    fun normalize(raw: String): String {
        var t = raw.lowercase()
        t = AM_PM.replace(t) { "${it.groupValues[1]}m" }
        t = PUNCTUATION.replace(t, " ")
        return t.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** [normalize] plus politeness words dropped from the start and end ("hey jarvis, can you open youtube please"). */
    fun clean(raw: String): String {
        val words = normalize(raw).split(' ').filter { it.isNotEmpty() }.toMutableList()
        var changed = true
        while (changed && words.isNotEmpty()) {
            changed = false
            val head2 = words.take(2).joinToString(" ")
            if (head2 in LEADING_PHRASES) {
                repeat(2) { words.removeAt(0) }
                changed = true
            } else if (words.first() in LEADING) {
                words.removeAt(0)
                changed = true
            }
        }
        while (words.isNotEmpty() && words.last() in TRAILING) words.removeAt(words.lastIndex)
        return words.joinToString(" ")
    }
}
