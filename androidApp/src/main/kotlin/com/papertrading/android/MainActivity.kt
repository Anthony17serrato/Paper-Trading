package com.papertrading.android

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.widget.Toast
import com.papertrading.ui.debug.PlatformDebug
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.papertrading.App
import com.papertrading.AppGraph

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = AppGraph.get(filesDir.absolutePath)
        WeeklyResultNotifier.createChannel(this)
        WeeklyResultNotifier.schedule(this)
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Debug menu (Profile) only in debuggable builds.
        val debug = if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            PlatformDebug(sendTestNotification = { result ->
                if (!WeeklyResultNotifier.post(this, result, test = true)) {
                    Toast.makeText(this, "Notifications are off for Paper League", Toast.LENGTH_SHORT).show()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            })
        } else {
            null
        }
        setContent {
            App(graph, debug)
        }
    }
}
