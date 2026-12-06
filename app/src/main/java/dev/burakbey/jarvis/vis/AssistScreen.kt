package dev.burakbey.jarvis.vis

import android.os.SystemClock

/** The screen the assistant gesture was made on, handed once to the next task. */
object AssistScreen {
    private class Offer(val text: String, val pkg: String?, val at: Long)

    private var offer: Offer? = null

    @Synchronized
    fun offer(text: String, pkg: String?) {
        offer = Offer(text, pkg, SystemClock.elapsedRealtime())
    }

    /** The offered text and its package, or null if none was offered in the last [maxAgeMs]. Clears the offer. */
    @Synchronized
    fun take(maxAgeMs: Long = 30_000): Pair<String, String?>? {
        val taken = offer ?: return null
        offer = null
        return if (SystemClock.elapsedRealtime() - taken.at <= maxAgeMs) taken.text to taken.pkg else null
    }
}
