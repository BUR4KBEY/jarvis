package dev.burakbey.jarvis.ai

import android.os.SystemClock
import dev.burakbey.jarvis.ModelProfile
import dev.burakbey.jarvis.Settings
import dev.burakbey.jarvis.memory.MemoryStore

/** Decides which AI models a request may use and in which order, and learns from how they behave. */
interface ModelGate {
    /** Profiles to try for [task], best first. */
    fun plan(task: String): List<ModelProfile>

    /** Called after each attempt so repeated failures can be skipped for a while. */
    fun report(profile: ModelProfile, ok: Boolean) {}

    /** Notes the user asked Jarvis to keep that are safe to give [profile] (empty if none). */
    fun memoryContext(task: String, profile: ModelProfile): String = ""
}

/** Your saved order (primary first, then the fallbacks), with models that just failed moved to the end for a while. */
class SettingsModelGate(
    private val settings: Settings,
    private val memory: () -> MemoryStore? = { null },
) : ModelGate {
    private val breaker = CircuitBreaker(SystemClock::elapsedRealtime)

    override fun plan(task: String): List<ModelProfile> {
        val saved = settings.modelsInOrder().filter { Endpoints.secure(it.toConfig().baseUrl) }
        return breaker.demote(if (settings.fallbackEnabled) saved else saved.take(1)) { it.id }
    }

    override fun report(profile: ModelProfile, ok: Boolean) {
        if (ok) breaker.success(profile.id) else breaker.failure(profile.id)
    }

    override fun memoryContext(task: String, profile: ModelProfile): String = try {
        memory()?.promptContext(task, settings.shareMemoryWithCloud).orEmpty()
    } catch (_: RuntimeException) {
        ""
    }
}
