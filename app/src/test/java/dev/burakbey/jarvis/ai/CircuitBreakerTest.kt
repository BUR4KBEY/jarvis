package dev.burakbey.jarvis.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CircuitBreakerTest {
    @Test fun trippedModelsAreDemotedNotDropped() {
        val breaker = CircuitBreaker({ 0L })
        val all = listOf("claude", "groq", "gemini")
        breaker.failure("claude")
        assertEquals(listOf("groq", "gemini", "claude"), breaker.demote(all) { it })
        breaker.failure("groq"); breaker.failure("gemini")
        assertEquals(all, breaker.demote(all) { it })
    }

    @Test fun breakerBacksOffAndRecovers() {
        var now = 0L
        val b = CircuitBreaker({ now }, baseMs = 1000, maxMs = 4000)
        assertFalse(b.isOpen("a"))
        b.failure("a")
        assertTrue(b.isOpen("a"))
        now = 1001
        assertFalse(b.isOpen("a"))
        b.failure("a") // second failure: 2000 ms
        now += 1500
        assertTrue(b.isOpen("a"))
        now += 600
        assertFalse(b.isOpen("a"))
        b.failure("a"); b.failure("a"); b.failure("a") // capped at 4000 ms
        now += 4001
        assertFalse(b.isOpen("a"))
        b.failure("a")
        b.success("a")
        assertFalse(b.isOpen("a"))
    }
}
