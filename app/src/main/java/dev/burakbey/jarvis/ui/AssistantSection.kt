package dev.burakbey.jarvis.ui

import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.ViewGroup
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import dev.burakbey.jarvis.R
import dev.burakbey.jarvis.Settings
import dev.burakbey.jarvis.contacts.PermissionActivity
import dev.burakbey.jarvis.memory.MemoryActivity

/** The "Assistant" card on the Settings page: safety and memory switches. */
object AssistantSection {
    /** Adds the card to [parent]. */
    fun attach(context: Context, settings: Settings, parent: ViewGroup) {
        val view = LayoutInflater.from(context).inflate(R.layout.view_assistant_section, parent, false)
        parent.addView(view)

        view.findViewById<MaterialSwitch>(R.id.confirmSwitch).apply {
            isChecked = settings.confirmSensitive
            setOnCheckedChangeListener { _, checked -> settings.confirmSensitive = checked }
        }
        view.findViewById<MaterialSwitch>(R.id.shareMemorySwitch).apply {
            isChecked = settings.shareMemoryWithCloud
            setOnCheckedChangeListener { _, checked -> settings.shareMemoryWithCloud = checked }
        }
        view.findViewById<MaterialButton>(R.id.permissionsButton).setOnClickListener {
            context.startActivity(PermissionActivity.intent(context))
        }
        view.findViewById<MaterialButton>(R.id.memoriesButton).setOnClickListener {
            context.startActivity(Intent(context, MemoryActivity::class.java))
        }
        view.findViewById<MaterialSwitch>(R.id.rememberTasksSwitch).apply {
            isChecked = settings.rememberTasks
            setOnCheckedChangeListener { _, checked -> settings.rememberTasks = checked }
        }
    }
}
