package dev.burakbey.jarvis.ui

import androidx.annotation.StringRes
import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
import android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
import android.provider.Settings.Secure
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import dev.burakbey.jarvis.R
import dev.burakbey.jarvis.accessibility.JarvisAccessibilityService
import dev.burakbey.jarvis.databinding.ItemCheckBinding
import dev.burakbey.jarvis.voice.Kokoro
import dev.burakbey.jarvis.voice.ModelDownloader
import dev.burakbey.jarvis.voice.SpeechModel
import dev.burakbey.jarvis.shizuku.ShizukuShell
import dev.burakbey.jarvis.shizuku.ShizukuState
import dev.burakbey.jarvis.vis.AssistantRole
import dev.burakbey.jarvis.voice.WakeModel

/** The things Jarvis needs before it can work, shared by onboarding, home and settings. */
object Setup {

    enum class Item(
        @DrawableRes val icon: Int,
        @StringRes val title: Int,
        @StringRes val subtitle: Int,
        @StringRes val action: Int,
        val required: Boolean,
    ) {
        MICROPHONE(R.drawable.ic_mic, R.string.item_mic_title, R.string.item_mic_sub, R.string.allow, true),
        PHONE_CONTROL(R.drawable.ic_touch, R.string.item_control_title, R.string.item_control_sub, R.string.enable, true),
        BACKGROUND(R.drawable.ic_battery, R.string.item_bg_title, R.string.item_bg_sub, R.string.allow, false),
        WAKE_WORD(R.drawable.ic_wave, R.string.item_wake_title, R.string.item_wake_sub, R.string.download, false),
        SPEECH(R.drawable.ic_mic, R.string.item_speech_title, R.string.item_speech_sub, R.string.download, false),
        VOICE(R.drawable.ic_voice, R.string.item_voice_title, R.string.item_voice_sub, R.string.download, false),
        SHIZUKU(R.drawable.ic_bolt, R.string.item_shizuku_title, R.string.item_shizuku_sub, R.string.allow, false),
        ASSISTANT(R.drawable.ic_home, R.string.item_assistant_title, R.string.item_assistant_sub, R.string.choose, false),
    }

    val PERMISSIONS: Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    fun isDone(context: Context, item: Item): Boolean = when (item) {
        Item.MICROPHONE -> ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        Item.PHONE_CONTROL -> isAccessibilityEnabled(context)
        Item.BACKGROUND -> context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        Item.WAKE_WORD -> WakeModel.isInstalled(context)
        Item.SPEECH -> SpeechModel.isInstalled(context)
        Item.VOICE -> Kokoro.isInstalled(context)
        // Connecting means the permission is granted and the shell service is starting.
        Item.SHIZUKU -> ShizukuShell.state.let { it == ShizukuState.CONNECTED || it == ShizukuState.CONNECTING }
        Item.ASSISTANT -> AssistantRole.isHeld(context)
    }

    fun remaining(context: Context) = Item.entries.filter { !isDone(context, it) }

    fun act(activity: Activity, item: Item) {
        when (item) {
            Item.MICROPHONE -> activity.requestPermissions(PERMISSIONS, 1)
            Item.PHONE_CONTROL -> {
                Toast.makeText(
                    activity,
                    activity.getString(R.string.toast_a11y),
                    Toast.LENGTH_LONG,
                ).show()
                activity.startActivity(Intent(ACTION_ACCESSIBILITY_SETTINGS))
            }
            Item.BACKGROUND -> {
                // Some phones block the direct prompt; fall back to the battery list, then the app's own page.
                val attempts = listOf(
                    Intent(ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}")),
                    Intent(ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")),
                )
                val opened = attempts.indexOfFirst { runCatching { activity.startActivity(it) }.isSuccess }
                if (opened > 0) {
                    Toast.makeText(activity, R.string.toast_battery, Toast.LENGTH_LONG).show()
                }
            }
            Item.WAKE_WORD, Item.SPEECH, Item.VOICE -> Downloads.start(activity.applicationContext, item)
            Item.SHIZUKU -> openShizuku(activity)
            Item.ASSISTANT -> {
                Toast.makeText(activity, R.string.toast_assistant, Toast.LENGTH_LONG).show()
                activity.startActivity(AssistantRole.requestIntent(activity))
            }
        }
    }

    /** What the Shizuku row says for its current state. */
    fun shizukuStatus(context: Context): String = context.getString(
        when (ShizukuShell.state) {
            ShizukuState.NOT_INSTALLED -> R.string.shizuku_not_installed
            ShizukuState.NOT_RUNNING -> R.string.shizuku_not_running
            ShizukuState.NO_PERMISSION -> R.string.shizuku_no_permission
            ShizukuState.CONNECTING -> R.string.shizuku_connecting
            ShizukuState.CONNECTED -> R.string.shizuku_connected
        }
    )

    /** The next thing to do for Shizuku: install it, open it to start it, or allow Jarvis. */
    @StringRes fun shizukuAction(): Int = when (ShizukuShell.state) {
        ShizukuState.NOT_INSTALLED -> R.string.get_shizuku
        ShizukuState.NO_PERMISSION -> R.string.allow
        else -> R.string.open_shizuku
    }

    private fun openShizuku(activity: Activity) {
        when (ShizukuShell.state) {
            ShizukuState.NOT_INSTALLED -> {
                val store = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${ShizukuShell.SHIZUKU_PACKAGE}"))
                val github = Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_RELEASES))
                listOf(store, github).firstOrNull { runCatching { activity.startActivity(it) }.isSuccess }
            }
            ShizukuState.NO_PERMISSION -> if (!ShizukuShell.requestPermission()) {
                // Denied with "don't ask again": only the Shizuku app can grant it now.
                Toast.makeText(activity, R.string.toast_shizuku_grant, Toast.LENGTH_LONG).show()
                launchShizuku(activity)
            }
            else -> launchShizuku(activity)
        }
    }

    private fun launchShizuku(activity: Activity) {
        activity.packageManager.getLaunchIntentForPackage(ShizukuShell.SHIZUKU_PACKAGE)?.let { activity.startActivity(it) }
    }

    private const val SHIZUKU_RELEASES = "https://github.com/RikkaApps/Shizuku/releases"

    private fun isAccessibilityEnabled(context: Context): Boolean {
        if (JarvisAccessibilityService.instance != null) return true
        val enabled = Secure.getString(context.contentResolver, Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(context, JarvisAccessibilityService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(me, ignoreCase = true) }
    }

    /** Adds one row per item to [container]; call the returned function to refresh them. */
    fun bindRows(activity: Activity, container: ViewGroup, items: List<Item>): () -> Unit {
        val rows = items.map { item ->
            val row = ItemCheckBinding.inflate(LayoutInflater.from(activity), container, true)
            row.icon.setImageResource(item.icon)
            row.title.setText(item.title)
            row.subtitle.setText(item.subtitle)
            row.action.setOnClickListener { act(activity, item) }
            item to row
        }
        return {
            for ((item, row) in rows) {
                val progress = Downloads.progress[item]
                val done = isDone(activity, item) && progress == null
                row.done.visibility = if (done) View.VISIBLE else View.GONE
                row.action.setText(if (item == Item.SHIZUKU) shizukuAction() else item.action)
                row.action.visibility = if (done || progress != null) View.GONE else View.VISIBLE
                row.progress.visibility = if (progress != null) View.VISIBLE else View.GONE
                if (progress != null) {
                    row.progress.setProgressCompat(progress, true)
                    row.subtitle.text = if (progress >= 90) activity.getString(R.string.unpacking) else activity.getString(R.string.downloading_percent, progress)
                } else {
                    row.subtitle.text = Downloads.errors[item] ?: if (item == Item.SHIZUKU) shizukuStatus(activity) else activity.getString(item.subtitle)
                }
                row.icon.alpha = if (done) 1f else 0.6f
            }
        }
    }
}

/** Model downloads keep running (and reporting) when the user moves between pages. */
object Downloads {
    val progress = mutableMapOf<Setup.Item, Int>()
    val errors = mutableMapOf<Setup.Item, String>()
    private val listeners = mutableSetOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    private fun notifyListeners() = listeners.toList().forEach { it() }

    fun start(context: Context, item: Setup.Item) {
        if (progress.containsKey(item)) return
        progress[item] = 0
        errors.remove(item)
        notifyListeners()
        Thread {
            val report: (Int) -> Unit = { p -> main.post { if (progress.containsKey(item)) { progress[item] = p; notifyListeners() } } }
            val error = try {
                when (item) {
                    Setup.Item.VOICE -> ModelDownloader.downloadKokoro(context, report)
                    Setup.Item.SPEECH -> ModelDownloader.downloadSpeech(context, report)
                    else -> ModelDownloader.downloadWakeWord(context, report)
                }
                null
            } catch (e: Throwable) {
                context.getString(R.string.download_failed, e.message ?: e.javaClass.simpleName)
            }
            if (error == null && item == Setup.Item.VOICE) {
                val settings = dev.burakbey.jarvis.Settings(context)
                Kokoro.prerender(context, settings.kokoroSpeaker, settings.voiceSpeed)
            }
            main.post {
                progress.remove(item)
                if (error != null) errors[item] = error
                notifyListeners()
                Toast.makeText(context, error ?: context.getString(R.string.item_installed, context.getString(item.title)), Toast.LENGTH_SHORT).show()
            }
        }.start()
    }
}
