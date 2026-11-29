package com.papertrading.android

import android.content.Context
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.analytics.FirebaseAnalytics
import com.papertrading.Analytics
import com.papertrading.AppConfig

/**
 * Google Analytics for Firebase. Initialized from build config ([AppConfig]) instead of a
 * google-services.json file. Without Firebase config (e.g. a local build) it does nothing.
 * Collection starts disabled (manifest) and follows the player's setting via [setEnabled].
 */
class AndroidAnalytics(context: Context) : Analytics {
    private val firebase: FirebaseAnalytics? = run {
        if (AppConfig.FIREBASE_API_KEY.isBlank() || AppConfig.FIREBASE_PROJECT_ID.isBlank() || AppConfig.FIREBASE_ANDROID_APP_ID.isBlank()) {
            return@run null
        }
        if (FirebaseApp.getApps(context).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setApiKey(AppConfig.FIREBASE_API_KEY)
                .setApplicationId(AppConfig.FIREBASE_ANDROID_APP_ID)
                .setProjectId(AppConfig.FIREBASE_PROJECT_ID)
                .apply { AppConfig.FIREBASE_DATABASE_URL.takeIf { it.isNotBlank() }?.let { setDatabaseUrl(it) } }
                .build()
            FirebaseApp.initializeApp(context.applicationContext, options)
        }
        FirebaseAnalytics.getInstance(context.applicationContext)
    }

    override fun log(event: String, params: Map<String, String>) {
        firebase?.logEvent(event, Bundle().apply { params.forEach { (key, value) -> putString(key, value) } })
    }

    override fun setEnabled(enabled: Boolean) {
        firebase?.setAnalyticsCollectionEnabled(enabled)
    }
}
