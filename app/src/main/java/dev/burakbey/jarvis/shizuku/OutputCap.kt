package dev.burakbey.jarvis.shizuku

import java.io.ByteArrayOutputStream
import java.io.InputStream

object OutputCap {
    const val LIMIT = 8192

    /**
     * Reads [input] to the end, keeping at most [limit] bytes: the start and the end, joined by
     * `…[N bytes omitted]…`. Memory stays bounded however much a command prints.
     */
    fun cap(input: InputStream, limit: Int = LIMIT): String {
        val headSize = limit / 2
        val tailSize = limit - headSize
        val head = ByteArrayOutputStream(headSize)
        // Twice the tail size, compacted when full, so each byte is copied O(1) times.
        val tail = ByteArray(tailSize * 2)
        var tailLen = 0
        var total = 0L
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            val toHead = minOf(n, headSize - head.size())
            head.write(buf, 0, toHead)
            var off = toHead
            var len = n - toHead
            if (len > tailSize) { off += len - tailSize; len = tailSize }
            if (tailLen + len > tail.size) {
                System.arraycopy(tail, tailLen - tailSize, tail, 0, tailSize)
                tailLen = tailSize
            }
            System.arraycopy(buf, off, tail, tailLen, len)
            tailLen += len
        }
        val kept = minOf(tailLen, tailSize)
        val end = String(tail, tailLen - kept, kept, Charsets.UTF_8)
        val omitted = total - head.size() - kept
        return if (omitted > 0) head.toString(Charsets.UTF_8.name()) + "…[$omitted bytes omitted]…" + end
        else head.toString(Charsets.UTF_8.name()) + end
    }
}
