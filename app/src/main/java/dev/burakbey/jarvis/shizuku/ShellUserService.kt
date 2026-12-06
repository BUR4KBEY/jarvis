// Adapted from OAssist (MIT), core/device/src/main/kotlin/ru/outsideproarts/oassist/core/device/PrivUserService.kt + ProcessRunner.kt
package dev.burakbey.jarvis.shizuku

import android.os.ParcelFileDescriptor
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Started by Shizuku in its own process with shell (uid 2000) rights, from this APK; see
 * [ShizukuShell]. There is no app Context here, only plain processes.
 */
class ShellUserService : IShellService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun exec(cmd: String, timeoutMs: Long): ExecResult {
        val process = try {
            ProcessBuilder("/system/bin/sh", "-c", cmd).start()
        } catch (e: IOException) {
            return ExecResult(127, "", e.toString())
        }
        process.outputStream.close()
        val stdout = drain(process.inputStream)
        val stderr = drain(process.errorStream)
        val exited = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!exited) process.destroyForcibly()
        val out = stdout.await()
        val err = stderr.await()
        return if (exited) ExecResult(process.exitValue(), out, err)
        else ExecResult(ExecResult.TIMEOUT_EXIT, out, err + "\n[killed after $timeoutMs ms]")
    }

    override fun execStream(cmd: String, timeoutMs: Long): ParcelFileDescriptor {
        val (read, write) = ParcelFileDescriptor.createPipe()
        val process = try {
            ProcessBuilder("/system/bin/sh", "-c", cmd).redirectError(File("/dev/null")).start()
        } catch (e: IOException) {
            write.close() // the caller reads an empty stream
            return read
        }
        process.outputStream.close()
        thread(isDaemon = true, name = "shell-stream") {
            ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                // The reader may go away mid-copy (EPIPE); the timeout below still kills the command.
                runCatching { process.inputStream.use { it.copyTo(out) } }
            }
        }
        thread(isDaemon = true, name = "shell-stream-timeout") {
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) process.destroyForcibly()
        }
        return read
    }

    private fun drain(stream: InputStream) =
        FutureTask { stream.use { OutputCap.cap(it) } }.also { thread(isDaemon = true, name = "shell-drain") { it.run() } }

    // shortcut: a backgrounded grandchild (`cmd &`) keeps the pipes open after sh exits; its output is
    // dropped after a short grace instead of killing the process group. Upgrade if commands need `&`.
    private fun FutureTask<String>.await() =
        try { get(GRACE_MS, TimeUnit.MILLISECONDS) } catch (e: Exception) { "" }

    private companion object {
        const val GRACE_MS = 1_000L
    }
}
