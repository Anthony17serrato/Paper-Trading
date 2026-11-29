package com.papertrading

import platform.Foundation.NSDateComponents
import platform.Foundation.NSTimeZone
import platform.Foundation.NSURL
import platform.Foundation.timeZoneWithName
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * iOS notification authorization, asked only from the app's explanation (onboarding / Profile).
 * Once allowed, a repeating local notification fires after Friday's close (see [scheduleWeeklyResult]).
 */
class IosNotifications : PlatformNotifications {
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    override suspend fun access(): NotificationAccess = suspendCoroutine { continuation ->
        center.getNotificationSettingsWithCompletionHandler { settings ->
            continuation.resume(
                when (settings?.authorizationStatus) {
                    UNAuthorizationStatusNotDetermined -> NotificationAccess.NOT_ASKED
                    UNAuthorizationStatusDenied -> NotificationAccess.DENIED
                    else -> NotificationAccess.GRANTED
                },
            )
        }
    }

    override suspend fun request(): Boolean {
        when (access()) {
            NotificationAccess.GRANTED -> return true
            NotificationAccess.DENIED -> {
                openSettings()
                return false
            }
            NotificationAccess.NOT_ASKED -> Unit
        }
        val granted = suspendCoroutine { continuation ->
            center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { ok, _ ->
                continuation.resume(ok)
            }
        }
        if (granted) scheduleWeeklyResult()
        return granted
    }

    override fun openSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }

    /** On launch: keep the Friday reminder scheduled if notifications are already allowed. Never prompts. */
    fun refreshSchedule() {
        center.getNotificationSettingsWithCompletionHandler { settings ->
            val status = settings?.authorizationStatus
            if (status != null && status != UNAuthorizationStatusNotDetermined && status != UNAuthorizationStatusDenied) {
                scheduleWeeklyResult()
            }
        }
    }

    /**
     * Repeating local notification a couple of minutes after the league week closes (Friday
     * 21:00 UTC). iOS can't reliably run the app at a set time, so the text is generic; the
     * full-screen result is shown when the app opens. Re-adding the same identifier replaces it.
     */
    private fun scheduleWeeklyResult() {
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
