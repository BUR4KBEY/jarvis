package dev.burakbey.jarvis.vis

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import dev.burakbey.jarvis.service.JarvisService
import dev.burakbey.jarvis.ui.MainActivity

/** See-through entry for ACTION_ASSIST: wakes Jarvis and closes, so the user sees the Jarvis island. */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Without microphone permission Jarvis can't listen; the main screen asks for it.
        if (!JarvisService.start(this, JarvisService.ACTION_LISTEN)) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
