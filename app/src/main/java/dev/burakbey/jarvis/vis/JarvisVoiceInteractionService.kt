package dev.burakbey.jarvis.vis

import android.service.voice.VoiceInteractionService
import android.util.Log
import dev.burakbey.jarvis.service.JarvisService

/** Makes Jarvis selectable as the digital assistant app. Each press of the assistant key opens a [JarvisSession]. */
class JarvisVoiceInteractionService : VoiceInteractionService() {
    override fun onLaunchVoiceAssistFromKeyguard() {
        try {
            JarvisService.start(this, JarvisService.ACTION_LISTEN)
        } catch (e: IllegalStateException) {
            Log.w("JarvisVIS", "Could not start Jarvis from the lock screen", e)
        }
    }
}
