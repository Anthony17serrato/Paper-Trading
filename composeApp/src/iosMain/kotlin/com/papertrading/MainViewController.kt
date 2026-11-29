package com.papertrading

import androidx.compose.ui.window.ComposeUIViewController
import com.papertrading.ui.debug.PlatformDebug
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSDateComponents
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeZoneWithName
import platform.UIKit.UIViewController
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter

@OptIn(ExperimentalNativeApi::class)
@Suppress("FunctionName", "unused") // Called from Swift.
fun MainViewController(): UIViewController {
    val graph = AppGraph.get(storageDirectory())
    scheduleWeeklyResultNotification()
    // Debug menu (Profile) only in debug binaries.
    val debug = if (Platform.isDebugBinary) PlatformDebug() else null
    return ComposeUIViewController { App(graph, debug) }
}

private fun storageDirectory(): String {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: error("Application Support directory unavailable")
    return "$base/PaperTrading"
}

/**
 * Repeating local notification a couple of minutes after the league week closes (Friday 21:00 UTC).
 * iOS can't reliably run the app in the background at a set time, so the text is generic; the
 * full-screen result is shown when the app opens. Re-adding the same identifier replaces it.
 */
private fun scheduleWeeklyResultNotification() {
    val center = UNUserNotificationCenter.currentNotificationCenter()
    center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { granted, _ ->
        if (!granted) return@requestAuthorizationWithOptions
        val content = UNMutableNotificationContent().apply {
            setTitle("Your league week is over")
            setBody("The market just closed. Open Paper League to see if you moved up.")
            setSound(UNNotificationSound.defaultSound())
        }
        val whenClosed = NSDateComponents().apply {
            setTimeZone(NSTimeZone.timeZoneWithName("UTC"))
            setWeekday(6) // Friday (Sunday = 1).
            setHour(21)
            setMinute(2)
        }
        val trigger = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(whenClosed, repeats = true)
        center.addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier("weekly-league-result", content, trigger),
            withCompletionHandler = null,
        )
    }
}
