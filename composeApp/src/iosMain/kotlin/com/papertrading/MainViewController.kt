package com.papertrading

import androidx.compose.ui.window.ComposeUIViewController
import com.papertrading.ui.debug.PlatformDebug
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIViewController
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform

@OptIn(ExperimentalNativeApi::class)
@Suppress("FunctionName", "unused") // Called from Swift.
fun MainViewController(): UIViewController {
    val graph = AppGraph.get(storageDirectory(), network = IosNetworkMonitor())
    // Notifications are asked for only from onboarding / Profile, never on launch.
    val notifications = IosNotifications().also { it.refreshSchedule() }
    // Debug menu (Profile) only in debug binaries.
    val debug = if (Platform.isDebugBinary) PlatformDebug() else null
    return ComposeUIViewController { App(graph, debug, notifications) }
}

private fun storageDirectory(): String {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: error("Application Support directory unavailable")
    return "$base/PaperTrading"
}
