// Adapted from OAssist (MIT), core/device/src/main/kotlin/ru/outsideproarts/oassist/core/device/PrivServiceClient.kt + ShizukuExecutor.kt
package dev.burakbey.jarvis.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import rikka.shizuku.Shizuku
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class ShizukuState { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, CONNECTING, CONNECTED }

/**
 * Runs shell commands as the shell user through Shizuku. Call [init] once from Application.onCreate.
 * [exec] and [execBytes] block, so they must run on a worker thread.
 */
object ShizukuShell {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 0x5A11
    private const val BIND_TIMEOUT_MS = 5_000L

    private lateinit var app: Context
    private lateinit var args: Shizuku.UserServiceArgs
    @Volatile private var service: IShellService? = null
    private var binding: CountDownLatch? = null
    private val listeners = CopyOnWriteArraySet<(ShizukuState) -> Unit>()

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) service = IShellService.Stub.asInterface(binder)
            synchronized(this@ShizukuShell) { binding?.countDown() }
            changed()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            changed()
        }
    }

    fun init(context: Context) {
        app = context.applicationContext
        args = Shizuku.UserServiceArgs(ComponentName(app, ShellUserService::class.java))
            .daemon(false) // dies with the app
            .processNameSuffix("shell")
            .tag("shell")
            .version(1)
        // Sticky: also fires now if Shizuku already sent its binder. Fires again whenever Shizuku restarts.
        Shizuku.addBinderReceivedListenerSticky {
            if (hasPermission()) bind()
            changed()
        }
        Shizuku.addBinderDeadListener {
            service = null
            changed()
        }
        Shizuku.addRequestPermissionResultListener { requestCode, result ->
            if (requestCode == REQUEST_CODE) {
                if (result == PackageManager.PERMISSION_GRANTED) bind()
                changed()
            }
        }
    }

    val state: ShizukuState
        get() = when {
            isConnected -> ShizukuState.CONNECTED
            !binderAlive() -> if (installed()) ShizukuState.NOT_RUNNING else ShizukuState.NOT_INSTALLED
            !hasPermission() -> ShizukuState.NO_PERMISSION
            else -> ShizukuState.CONNECTING
        }

    val isConnected: Boolean get() = service?.asBinder()?.isBinderAlive == true

    /** Called on the main thread whenever [state] may have changed. */
    fun addListener(listener: (ShizukuState) -> Unit) = listeners.add(listener)

    fun removeListener(listener: (ShizukuState) -> Unit) = listeners.remove(listener)

    /**
     * Shows Shizuku's permission dialog; the result arrives through the listeners. False when no dialog
     * can be shown: Shizuku isn't running, or the user chose "deny and don't ask again" (grant it in the
     * Shizuku app instead).
     */
    fun requestPermission(): Boolean {
        if (!binderAlive()) return false
        if (hasPermission()) return true
        if (Shizuku.shouldShowRequestPermissionRationale()) return false
        Shizuku.requestPermission(REQUEST_CODE)
        return true
    }

    /** Runs `sh -c [cmd]` as the shell user. Null when Shizuku isn't connected or the call failed. */
    fun exec(cmd: String, timeoutMs: Long = 10_000): ExecResult? =
        connect()?.let { runCatching { it.exec(cmd, timeoutMs) }.getOrNull() }

    /** Like [exec], but returns all of stdout as bytes (no size cap; stderr dropped). Null if not connected. */
    fun execBytes(cmd: String, timeoutMs: Long = 10_000): ByteArray? {
        val pipe = connect()?.let { runCatching { it.execStream(cmd, timeoutMs) }.getOrNull() } ?: return null
        return runCatching { ParcelFileDescriptor.AutoCloseInputStream(pipe).use { it.readBytes() } }.getOrNull()
    }

    private fun connect(): IShellService? {
        service?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
        if (!binderAlive() || !hasPermission()) return null
        // The connection callback runs on the main thread, so waiting there would always time out.
        check(Looper.myLooper() != Looper.getMainLooper()) { "ShizukuShell blocks; call it off the main thread" }
        val latch = synchronized(this) {
            // Checked under the lock: onServiceConnected sets service before it takes the lock to count down.
            service?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
            binding ?: CountDownLatch(1).also { binding = it; bind() }
        }
        latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        synchronized(this) { if (binding === latch) binding = null }
        return service?.takeIf { it.asBinder().isBinderAlive }
    }

    private fun bind() {
        runCatching { Shizuku.bindUserService(args, connection) }
    }

    private fun binderAlive() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun hasPermission() = binderAlive() && !Shizuku.isPreV11() &&
        runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)

    private fun installed() = runCatching { app.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0) }.isSuccess

    private fun changed() {
        val now = state
        listeners.forEach { it(now) }
    }
}
