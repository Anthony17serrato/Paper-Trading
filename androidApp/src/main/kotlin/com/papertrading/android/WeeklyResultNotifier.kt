package com.papertrading.android

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.papertrading.AppGraph
import com.papertrading.domain.LeagueCalendar
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.WeeklyResultCopy
import java.util.concurrent.TimeUnit

/**
 * Posts the weekly league result right after Friday's close (21:00 UTC).
 *
 * A one-off [WeeklyResultWorker] is scheduled for a couple of minutes after the current week ends.
 * It wakes the app graph, waits for the leaderboard to settle the week, posts the result and
 * schedules the next Friday. Tapping the notification opens the app, where the full-screen result
 * is waiting (it's driven by persisted state, so it appears however the app is entered).
 */
object WeeklyResultNotifier {
    private const val CHANNEL_ID = "league_results"
    private const val WORK_NAME = "weekly-league-result"
    private const val NOTIFICATION_ID = 1001
    private const val PREFS = "weekly_result"
    private const val KEY_NOTIFIED_WEEK = "notified_week"

    /** Leaves time for the close to pass and late trades to land before settling. */
    private const val AFTER_CLOSE_MILLIS = 2 * 60_000L

    /** Schedules the next Friday-close check (keeps an already scheduled one). */
    fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val now = System.currentTimeMillis()
        val fireAt = LeagueCalendar.end(LeagueCalendar.weekOf(now)) + AFTER_CLOSE_MILLIS
        val request = OneTimeWorkRequestBuilder<WeeklyResultWorker>()
            .setInitialDelay((fireAt - now).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
    }

    /** Called from the worker: queue the following Friday behind the running check. */
    internal fun scheduleNext(context: Context) = schedule(context, ExistingWorkPolicy.APPEND_OR_REPLACE)

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, "League results", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Your weekly league result when the market closes on Friday"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /**
     * Posts [result]. Returns false when notifications aren't allowed. [test] (debug menu) skips the
     * once-per-week check and doesn't record the week.
     */
    fun post(context: Context, result: LeagueResult, test: Boolean = false): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!test && prefs.getLong(KEY_NOTIFIED_WEEK, -1) >= result.week) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        createChannel(context)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_league)
            .setContentTitle(WeeklyResultCopy.notificationTitle(result))
            .setContentText(WeeklyResultCopy.summary(result))
            .setStyle(NotificationCompat.BigTextStyle().bigText(WeeklyResultCopy.summary(result) + " Tap to see your results."))
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // Checked above.
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        if (!test) prefs.edit().putLong(KEY_NOTIFIED_WEEK, result.week).apply()
        return true
    }
}

class WeeklyResultWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            val graph = AppGraph.get(applicationContext.filesDir.absolutePath, network = AndroidNetworkMonitor.get(applicationContext))
            graph.awaitUnseenWeeklyResult()?.let { WeeklyResultNotifier.post(applicationContext, it) }
        } finally {
            WeeklyResultNotifier.scheduleNext(applicationContext)
        }
        return Result.success()
    }
}
