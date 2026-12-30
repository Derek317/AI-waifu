package dev.aichan.companion.pet

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.edit

/** What the settings screen calls to show and hide the corner pet. */
object PetController {
    val isRunning get() = PetOverlayService.running

    /** Whether one of the app's screens is showing. The pet never is at the same time. */
    @Volatile
    internal var appVisible = false
        private set

    fun hasPermission(context: Context) = Settings.canDrawOverlays(context)

    /** The system screen where the user allows drawing over other apps. */
    fun permissionIntent(context: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

    internal fun prefs(context: Context) = context.getSharedPreferences("pet", Context.MODE_PRIVATE)

    /** Whether the pet shows while the app is in the background. */
    fun isEnabled(context: Context) = prefs(context).getBoolean("enabled", false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean("enabled", enabled) }
        if (!enabled) stop(context)
    }

    fun start(context: Context) {
        if (!hasPermission(context)) return
        PetOverlayService.wanted = true
        // Refused when the app is already in the background; then there is simply no pet.
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, PetOverlayService::class.java))
        }
    }

    fun stop(context: Context) {
        PetOverlayService.wanted = false
        // Stopping a service that has not yet called startForeground crashes; it checks `wanted` instead.
        if (isRunning) context.stopService(Intent(context, PetOverlayService::class.java))
    }

    /** Call once from Application.onCreate: hides the pet while the app is visible, shows it otherwise. */
    fun attach(application: Application, onVisible: (Boolean) -> Unit) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var visible = 0

            override fun onActivityStarted(activity: Activity) {
                if (visible++ > 0) return
                appVisible = true
                if (isEnabled(activity)) stop(activity)
                onVisible(true)
            }

            override fun onActivityStopped(activity: Activity) {
                if (--visible > 0 || activity.isChangingConfigurations) return
                appVisible = false
                if (isEnabled(activity)) start(activity)
                onVisible(false)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
