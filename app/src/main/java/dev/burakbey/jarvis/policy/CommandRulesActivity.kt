package dev.burakbey.jarvis.policy

import android.app.KeyguardManager
import android.content.DialogInterface
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputLayout
import dev.burakbey.jarvis.R
import dev.burakbey.jarvis.databinding.ActivityCommandRulesBinding
import dev.burakbey.jarvis.ui.addChoice
import dev.burakbey.jarvis.ui.color
import dev.burakbey.jarvis.ui.padForSystemBars
import dev.burakbey.jarvis.ui.select
import dev.burakbey.jarvis.ui.selectedTag
import java.io.IOException
import java.util.UUID

/** The only place rules change. Anything that loosens them first asks for the screen lock. */
class CommandRulesActivity : AppCompatActivity() {
    private lateinit var ui: ActivityCommandRulesBinding
    private val store by lazy { CommandRuleStore(this) }
    private lateinit var prompt: BiometricPrompt
    private var unlocked: (() -> Unit)? = null
    private val exporter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(::writeRules) }
    private val importer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::readRules) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ActivityCommandRulesBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.root.padForSystemBars()
        ui.toolbar.setNavigationOnClickListener { finish() }
        // Created here, not on demand: BiometricPrompt must be registered before the activity resumes.
        prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlocked?.invoke()
                unlocked = null
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                unlocked = null
                render()
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_CANCELED) {
                    toast(getString(R.string.rules_unlock_failed, errString))
                }
            }
        })
        ui.testCommand.doAfterTextChanged { showTest() }
        ui.actions.addView(button(getString(R.string.rules_add)) { edit(null) })
        ui.actions.addView(button(getString(R.string.rules_reset)) {
            MaterialAlertDialogBuilder(this).setMessage(R.string.rules_reset_ask)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.rules_reset) { _, _ -> change(DefaultRules.all) }.show()
        })
        ui.actions.addView(button(getString(R.string.rules_import)) { importer.launch(arrayOf("application/json", "text/*")) })
        ui.actions.addView(button(getString(R.string.rules_export)) { exporter.launch("jarvis-command-rules.json") })
        render()
    }

    private fun render() {
        ui.rules.removeAllViews()
        val all = store.rules()
        all.forEachIndexed { index, rule -> ui.rules.addView(row(rule, index, all)) }
        showTest()
    }

    private fun row(rule: CommandRule, index: Int, all: List<CommandRule>): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            setBackgroundResource(TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
            contentDescription = getString(R.string.rules_row, actionLabel(rule.action), typeLabel(rule.type), rule.pattern)
            setOnClickListener { menu(index) }
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply {
            text = actionLabel(rule.action)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(actionColor(rule.action)))
            setPadding(0, 0, dp(12), 0)
        })
        top.addView(TextView(this).apply {
            text = typeLabel(rule.type)
            setTextColor(color(R.color.text_dim))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(MaterialSwitch(this).apply {
            isChecked = rule.enabled
            contentDescription = getString(R.string.rules_enabled_named, rule.pattern)
            setOnCheckedChangeListener { _, on -> change(all.toMutableList().also { it[index] = rule.copy(enabled = on) }) }
        })
        row.addView(top)
        row.addView(TextView(this).apply {
            text = rule.pattern
            typeface = Typeface.MONOSPACE
            if (!rule.enabled) setTextColor(color(R.color.text_dim))
        })
        if (rule.note.isNotBlank()) {
            row.addView(TextView(this).apply { text = rule.note; setTextColor(color(R.color.text_dim)) })
        }
        return row
    }

    private fun menu(index: Int) {
        val all = store.rules()
        val options = buildList {
            add(R.string.rules_edit)
            if (index > 0) add(R.string.rules_up)
            if (index < all.lastIndex) add(R.string.rules_down)
            add(R.string.delete)
        }
        MaterialAlertDialogBuilder(this).setTitle(all[index].pattern)
            .setItems(options.map(::getString).toTypedArray()) { _, choice ->
                val next = all.toMutableList()
                when (options[choice]) {
                    R.string.rules_edit -> edit(index)
                    R.string.rules_up -> change(next.apply { add(index - 1, removeAt(index)) })
                    R.string.rules_down -> change(next.apply { add(index + 1, removeAt(index)) })
                    R.string.delete -> MaterialAlertDialogBuilder(this).setMessage(R.string.rules_delete_ask)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.delete) { _, _ -> change(next.apply { removeAt(index) }) }.show()
                }
            }.show()
    }

    private fun edit(index: Int?) {
        val all = store.rules()
        val old = index?.let { all[it] }
        val types = ChipGroup(this).apply { isSingleSelection = true; isSelectionRequired = true }
        MatchType.entries.forEach { types.addChoice(typeLabel(it), it.name) }
        types.select((old?.type ?: MatchType.PREFIX).name)
        val actions = ChipGroup(this).apply { isSingleSelection = true; isSelectionRequired = true }
        RuleAction.entries.forEach { actions.addChoice(actionLabel(it), it.name) }
        actions.select((old?.action ?: RuleAction.CONFIRM).name)
        val pattern = EditText(this).apply { setSingleLine(); typeface = Typeface.MONOSPACE; setText(old?.pattern) }
        val patternField = TextInputLayout(this).apply { hint = getString(R.string.rules_pattern); addView(pattern) }
        val note = EditText(this).apply { setSingleLine(); setText(old?.note) }
        val noteField = TextInputLayout(this).apply { hint = getString(R.string.rules_note); addView(note) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(TextView(context).apply { setText(R.string.rules_match) })
            addView(types)
            addView(TextView(context).apply { setText(R.string.rules_action) })
            addView(actions)
            addView(patternField)
            addView(noteField)
        }
        val dialog = MaterialAlertDialogBuilder(this).setTitle(if (old == null) R.string.rules_add else R.string.rules_edit)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(R.string.save, null).setNegativeButton(R.string.cancel, null).show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val type = MatchType.valueOf(types.selectedTag ?: return@setOnClickListener)
            val action = RuleAction.valueOf(actions.selectedTag ?: return@setOnClickListener)
            val text = pattern.text.toString().trim()
            val problem = when {
                text.isEmpty() -> getString(R.string.rules_pattern_needed)
                type == MatchType.PATH && !text.startsWith("/") -> getString(R.string.rules_path_absolute)
                type == MatchType.REGEX -> runCatching { Regex(text) }.exceptionOrNull()?.let { getString(R.string.rules_regex_invalid, it.message) }
                else -> null
            }
            if (problem != null) {
                patternField.error = problem
                return@setOnClickListener
            }
            val rule = CommandRule(old?.id ?: "user-${UUID.randomUUID().toString().take(8)}", type, text, action,
                note.text.toString().trim(), old?.enabled ?: true)
            dialog.dismiss()
            change(if (index == null) all + rule else all.toMutableList().also { it[index] = rule })
        }
    }

    /** Saves [next], after the screen lock if it loosens anything. A refused change redraws the old rules. */
    private fun change(next: List<CommandRule>, done: () -> Unit = {}) {
        val apply = {
            try {
                store.save(next)
                done()
            } catch (e: IllegalArgumentException) {
                toast(e.message ?: getString(R.string.rules_invalid))
            }
            render()
        }
        if (isLoosening(store.rules(), next)) unlock(apply) else apply()
    }

    @Suppress("DEPRECATION") // setDeviceCredentialAllowed is the only credential option below Android 11
    private fun unlock(action: () -> Unit) {
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            toast(getString(R.string.rules_no_lock))
            render()
            return
        }
        unlocked = action
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.rules_unlock_title))
            .setSubtitle(getString(R.string.rules_unlock_subtitle))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
                else setDeviceCredentialAllowed(true)
            }
            .build()
        prompt.authenticate(info)
    }

    private fun showTest() {
        val command = ui.testCommand.text?.toString().orEmpty()
        ui.testResult.text = if (command.isBlank()) "" else {
            val verdict = CommandPolicies.get(this).check(command)
            getString(R.string.rules_test_result, actionLabel(verdict.action), verdict.reason)
        }
    }

    private fun readRules(uri: Uri) {
        val json = try {
            contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
        if (json == null) return toast(getString(R.string.rules_import_failed, getString(R.string.rules_unreadable)))
        val rules = try {
            CommandRuleStore.parse(json)
        } catch (e: IllegalArgumentException) {
            return toast(getString(R.string.rules_import_failed, e.message ?: getString(R.string.rules_invalid)))
        }
        change(rules) { toast(resources.getQuantityString(R.plurals.rules_imported, rules.size, rules.size)) }
    }

    private fun writeRules(uri: Uri) {
        val ok = try {
            contentResolver.openOutputStream(uri)?.use { it.write(store.exportJson().toByteArray()) } != null
        } catch (e: IOException) {
            false
        } catch (e: SecurityException) {
            false
        }
        toast(getString(if (ok) R.string.rules_exported else R.string.rules_export_failed))
    }

    private fun actionLabel(action: RuleAction) = getString(when (action) {
        RuleAction.ALLOW -> R.string.rules_allow
        RuleAction.CONFIRM -> R.string.rules_confirm
        RuleAction.DENY -> R.string.rules_deny
    })

    private fun actionColor(action: RuleAction) = when (action) {
        RuleAction.ALLOW -> R.color.ok
        RuleAction.CONFIRM -> R.color.warn
        RuleAction.DENY -> R.color.danger
    }

    private fun typeLabel(type: MatchType) = getString(when (type) {
        MatchType.PREFIX -> R.string.rules_type_prefix
        MatchType.REGEX -> R.string.rules_type_regex
        MatchType.PACKAGE -> R.string.rules_type_package
        MatchType.PATH -> R.string.rules_type_path
        MatchType.SETTING_KEY -> R.string.rules_type_setting
    })

    private fun button(label: String, click: () -> Unit) = MaterialButton(this, null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = label
        setOnClickListener { click() }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun dp(value: Int) = (resources.displayMetrics.density * value).toInt()
}
