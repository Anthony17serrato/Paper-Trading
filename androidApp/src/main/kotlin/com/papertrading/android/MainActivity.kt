package com.papertrading.android

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.papertrading.App
import com.papertrading.AppGraph
import com.papertrading.ui.debug.PlatformDebug

class MainActivity : ComponentActivity() {
    // The notification permission is asked only from the app's explanation (onboarding / Profile),
    // never on launch.
    private val notifications = AndroidNotifications(this)
    private val analytics by lazy { AndroidAnalytics(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = AppGraph.get(filesDir.absolutePath, network = AndroidNetworkMonitor.get(this))
        WeeklyResultNotifier.createChannel(this)
        WeeklyResultNotifier.schedule(this)
        // Debug menu (Profile) only in debuggable builds.
        val debug = if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            PlatformDebug(sendTestNotification = { result ->
                if (!WeeklyResultNotifier.post(this, result, test = true)) {
                    Toast.makeText(this, "Notifications are off. Turn them on in Profile → Settings.", Toast.LENGTH_SHORT).show()
                }
            })
        } else {
            null
        }
        setContent {
            App(graph, debug, notifications, analytics)
        }
    }
}
