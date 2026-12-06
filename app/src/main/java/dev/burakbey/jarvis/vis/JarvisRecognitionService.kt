package dev.burakbey.jarvis.vis

// Adapted from OAssist (MIT), app/src/main/kotlin/ru/outsideproarts/oassist/vis/OAssistRecognitionService.kt

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Android only lists a voice interaction service as an assistant if it names a recognition service. Jarvis does its
 * own listening, so this one refuses at once instead of leaving a caller waiting.
 */
class JarvisRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) = Unit
}
