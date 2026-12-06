package dev.burakbey.jarvis.shizuku

import android.content.Context

/** Phone control through [ShizukuShell]. All calls block; run them on a worker thread. False/null when Shizuku isn't connected. */
object ShellActions {
    private const val UI_DUMP_FILE = "/data/local/tmp/jarvis_ui.xml"
    private val KEY_CODE = Regex("[A-Za-z0-9_]+")

    /** `input keyevent`: a `KEYCODE_*` name or number. */
    fun keyEvent(code: String): Boolean = KEY_CODE.matches(code) && ok("input keyevent $code")

    fun tap(x: Int, y: Int): Boolean = ok("input tap $x $y")

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 300): Boolean =
        ok("input swipe $x1 $y1 $x2 $y2 $durationMs")

    /** A full-resolution PNG of the screen (a few MB, so it comes through a pipe, not the binder reply). */
    fun screenshotPng(): ByteArray? = ShizukuShell.execBytes("screencap -p")?.takeIf { it.isNotEmpty() }

    /** The active window as uiautomator XML. Null if the dump failed (e.g. "could not get idle state" while animating). */
    fun uiautomatorDump(): String? =
        ShizukuShell.execBytes("uiautomator dump $UI_DUMP_FILE >/dev/null && cat $UI_DUMP_FILE; rm -f $UI_DUMP_FILE", 15_000)
            ?.toString(Charsets.UTF_8)?.takeIf { "<hierarchy" in it }

    /** [uiautomatorDump] as the numbered element list ScreenReader produces. */
    fun readScreen(context: Context, maxElements: Int = UiDump.MAX_ELEMENTS): UiDump.Screen? {
        val xml = uiautomatorDump() ?: return null
        val metrics = context.resources.displayMetrics
        return runCatching {
            UiDump.parse(xml, metrics.widthPixels, metrics.heightPixels, context.packageName, maxElements)
        }.getOrNull()
    }

    /** [arg] as a single `sh` word: single-quoted, embedded quotes escaped. */
    fun quote(arg: String): String = "'" + arg.replace("'", "'\\''") + "'"

    /** Whether an `am start` run actually started something; `am` reports some failures with exit code 0. */
    fun amStarted(result: ExecResult): Boolean =
        result.exitCode == 0 && "Error" !in result.stdout && "Error" !in result.stderr && "Exception" !in result.stderr

    private fun ok(cmd: String) = ShizukuShell.exec(cmd)?.exitCode == 0
}
