package dev.burakbey.jarvis.ai

/**
 * Remembers which providers failed recently so Jarvis stops waiting on them. A failed provider is skipped for
 * [baseMs], doubling after each further failure up to [maxMs]; one success clears it.
 */
class CircuitBreaker(
    private val now: () -> Long,
    private val baseMs: Long = 30_000L,
    private val maxMs: Long = 300_000L,
) {
    private class State(var failures: Int = 0, var openUntil: Long = 0L)

    private val states = HashMap<String, State>()

    @Synchronized
    fun isOpen(id: String): Boolean = (states[id]?.openUntil ?: 0L) > now()

    @Synchronized
    fun failure(id: String) {
        val s = states.getOrPut(id) { State() }
        s.failures++
        val backoff = (baseMs shl (s.failures - 1).coerceAtMost(10)).coerceAtMost(maxMs)
        s.openUntil = now() + backoff
    }

    @Synchronized
    fun success(id: String) {
        states.remove(id)
    }

    /** Recently failed ids move to the end, keeping their order. If all of them failed, all are still tried. */
    fun <T> demote(items: List<T>, id: (T) -> String): List<T> = items.partition { !isOpen(id(it)) }.let { it.first + it.second }
}
