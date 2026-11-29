package com.papertrading

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Usage analytics (Google Analytics for Firebase on Android). Events are anonymous: no names,
 * handles, emails, amounts or symbols, only what happened (see [AnalyticsEvent]). Players can
 * switch it off in Profile → Settings; [setEnabled] follows that setting.
 */
interface Analytics {
    fun log(event: String, params: Map<String, String> = emptyMap())
    fun setEnabled(enabled: Boolean)
}

/** No analytics (desktop, tests, builds without Firebase config, and iOS until its SDK is added). */
object NoAnalytics : Analytics {
    override fun log(event: String, params: Map<String, String>) {}
    override fun setEnabled(enabled: Boolean) {}
}

val LocalAnalytics = staticCompositionLocalOf<Analytics> { NoAnalytics }

/**
 * Wraps the platform analytics so nothing is sent until the saved settings have loaded and allow
 * it: a player who switched analytics off never sends even the first launch's events.
 */
class GatedAnalytics(private val delegate: Analytics) : Analytics {
    private var enabled = false

    override fun log(event: String, params: Map<String, String>) {
        if (enabled) delegate.log(event, params)
    }

    override fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
        delegate.setEnabled(enabled)
    }
}

/** Every event the app logs, in one place, so the privacy promise is easy to check. */
object AnalyticsEvent {
    const val ONBOARDING_STARTED = "onboarding_started"
    const val PROFILE_CREATED = "profile_created" // risk_appetite
    const val NOTIFICATIONS_CHOICE = "notifications_choice" // choice: allowed | denied | skipped
    const val TAB_VIEWED = "tab_viewed" // tab
    const val STOCK_VIEWED = "stock_viewed"
    const val SEARCH_USED = "search_used"
    const val TRADE_PLACED = "trade_placed" // side, league, copied
    const val NEW_RUN = "new_run"
    const val RUN_BUSTED = "run_busted"
    const val WEEKLY_RESULT_SEEN = "weekly_result_seen" // outcome, league
    const val LEAGUE_BROWSED = "league_browsed" // league
}
