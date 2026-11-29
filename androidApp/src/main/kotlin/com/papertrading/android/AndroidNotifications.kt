package com.papertrading.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.papertrading.NotificationAccess
import com.papertrading.PlatformNotifications
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Android's POST_NOTIFICATIONS permission (API 33+), asked only from the app's own explanation
 * (onboarding step or Profile). Android lets an app show the prompt twice; after that, or when
 * notifications are switched off in settings, [request] opens the system settings instead.
 * Must be created before the activity is started (it registers an activity-result launcher).
 */
class AndroidNotifications(private val activity: ComponentActivity) : PlatformNotifications {
    private var pending: CancellableContinuation<Boolean>? = null
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pending?.resume(granted)
        pending = null
    }
    private val prefs get() = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun permissionGranted() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun canPrompt() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        (!prefs.getBoolean(KEY_ASKED, false) || activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))

    override suspend fun access(): NotificationAccess = when {
        permissionGranted() && NotificationManagerCompat.from(activity).areNotificationsEnabled() -> NotificationAccess.GRANTED
        !permissionGranted() && canPrompt() -> NotificationAccess.NOT_ASKED
        else -> NotificationAccess.DENIED
    }

    override suspend fun request(): Boolean {
        if (access() == NotificationAccess.GRANTED) return true
        if (permissionGranted() || !canPrompt()) {
            openSettings()
            return false
        }
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        val granted = suspendCancellableCoroutine { continuation ->
            pending = continuation
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (granted) WeeklyResultNotifier.createChannel(activity)
        return granted
    }

    override fun openSettings() {
        activity.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName),
        )
    }

    private companion object {
        const val PREFS = "notifications"
        const val KEY_ASKED = "asked"
    }
}
