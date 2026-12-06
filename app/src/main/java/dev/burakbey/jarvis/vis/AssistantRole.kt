package dev.burakbey.jarvis.vis

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

object AssistantRole {
    fun isHeld(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
        } else {
            // Before Android 10 the chosen assistant lives in the hidden secure setting "assistant".
            Settings.Secure.getString(context.contentResolver, "assistant")
                ?.let(ComponentName::unflattenFromString)?.packageName == context.packageName
        }

    /**
     * Opens the settings page where the user picks the digital assistant app. Not RoleManager.createRequestRoleIntent:
     * AOSP declares ROLE_ASSISTANT requestable="false", so that request always comes back cancelled.
     */
    fun requestIntent(context: Context): Intent =
        listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            .map(::Intent)
            .firstOrNull { it.resolveActivity(context.packageManager) != null }
            ?: Intent(Settings.ACTION_SETTINGS)
}
