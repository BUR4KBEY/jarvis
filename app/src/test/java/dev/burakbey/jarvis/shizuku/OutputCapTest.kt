package dev.burakbey.jarvis.shizuku

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FilterInputStream

class OutputCapTest {
    private fun cap(s: String, limit: Int) = OutputCap.cap(ByteArrayInputStream(s.toByteArray()), limit)

    @Test
    fun keepsOutputWithinLimit() {
        assertEquals("", cap("", 10))
        assertEquals("hello", cap("hello", 10))
        assertEquals("0123456789", cap("0123456789", 10))
    }

    @Test
    fun keepsHeadAndTail() {
        assertEquals("01234…[1 bytes omitted]…6789A", cap("0123456789A", 10))
        assertEquals("01234…[10 bytes omitted]…FGHIJ", cap("0123456789ABCDEFGHIJ", 10))
    }

    @Test
    fun smallReadsKeepTheRealTail() {
        val text = (0 until 1000).joinToString("") { ('a' + it % 26).toString() }
        // Three bytes per read, so the tail buffer is compacted many times.
        val trickle = object : FilterInputStream(ByteArrayInputStream(text.toByteArray())) {
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 3))
        }
        assertEquals(text.take(8) + "…[984 bytes omitted]…" + text.takeLast(8), OutputCap.cap(trickle, 16))
    }

    @Test
    fun defaultLimitIs8k() {
        val text = "x".repeat(4096) + "y".repeat(100_000) + "z".repeat(4096)
        assertEquals("x".repeat(4096) + "…[100000 bytes omitted]…" + "z".repeat(4096), OutputCap.cap(ByteArrayInputStream(text.toByteArray())))
    }
}
