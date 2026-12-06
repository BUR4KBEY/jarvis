package dev.burakbey.jarvis.vis

// Adapted from OAssist (MIT), app/src/main/kotlin/ru/outsideproarts/oassist/vis/OAssistVoiceInteractionService.kt

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import dev.burakbey.jarvis.service.JarvisService

class JarvisSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = JarvisSession(this)
}

/** Shows no window: it wakes Jarvis, passes on the screen the user was looking at, and closes. */
class JarvisSession(context: Context) : VoiceInteractionSession(context) {
    private val handler = Handler(Looper.getMainLooper())
    private val close = Runnable { finish() }
    private var shown = false
    private var handled = false

    override fun onCreate() {
        super.onCreate()
        setUiEnabled(false)
        // A screen offered by an earlier gesture belongs to that gesture, not this one.
        AssistScreen.take()
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        shown = true
        val started = try {
            JarvisService.start(context, JarvisService.ACTION_LISTEN)
        } catch (e: IllegalStateException) {
            false // background start refused; an activity in front is allowed to start it
        }
        if (!started) startAssistantActivity(Intent(context, AssistActivity::class.java))
        // The screen contents usually arrive after onShow; finishing first would drop them.
        if (handled || (showFlags and SHOW_WITH_ASSIST) == 0) finish() else handler.postDelayed(close, ASSIST_WAIT_MS)
    }

    @Suppress("OVERRIDE_DEPRECATION") // the AssistState overload is API 29; on 29+ it calls this one for the top activity
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: AssistContent?) {
        val pkg = structure?.activityComponent?.packageName
        if (structure != null && pkg != context.packageName) AssistScreen.offer(AssistText.from(structure), pkg)
        handled = true
        if (shown) {
            handler.removeCallbacks(close)
            finish()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(close)
        super.onDestroy()
    }

    private companion object {
        const val ASSIST_WAIT_MS = 2000L
    }
}
