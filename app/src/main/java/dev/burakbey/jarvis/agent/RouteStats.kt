package dev.burakbey.jarvis.agent

import android.content.Context
import android.util.Log

/** How an agent step or a fast action reached the phone. */
enum class Route(val label: String) {
    SHELL("shell command"),
    INTENT("intent"),
    INPUT("input event"),
    ACCESSIBILITY("accessibility"),
    FAST_SHELL("fast action via Shizuku"),
    FAST_FALLBACK("fast action without Shizuku"),
}

/** Counts of [Route]s taken, kept on the phone so Settings can show how often Shizuku did the work. */
object RouteStats {
    private const val FILE = "route_stats"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    fun record(context: Context, route: Route) {
        val p = prefs(context)
        p.edit().putInt(route.name, p.getInt(route.name, 0) + 1).apply()
        Log.i("RouteStats", "route=${route.name}")
    }

    fun summary(context: Context): String {
        val p = prefs(context)
        val counts = Route.entries.map { it to p.getInt(it.name, 0) }.filter { it.second > 0 }
        if (counts.isEmpty()) return "No actions recorded yet."
        return counts.joinToString(", ") { (route, n) -> "${route.label}: $n" }
    }

    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
