package com.papertrading

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.papertrading.data.GameEvent
import com.papertrading.domain.Avatar
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.WeekOutcome
import com.papertrading.domain.Progression
import com.papertrading.domain.RiskAppetite
import com.papertrading.domain.Tier
import com.papertrading.domain.TradeSide
import com.papertrading.ui.game.WeeklyResultScreen
import com.papertrading.ui.debug.PlatformDebug
import com.papertrading.ui.components.NoConnectionScreen
import com.papertrading.ui.onboarding.NotificationsStep
import com.papertrading.ui.debug.DebugActions
import com.papertrading.ui.debug.DebugMenuCard
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.papertrading.ui.theme.PaperTradingTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/**
 * Renders the real app headlessly (no device or emulator needed) and saves PNGs, for visual review
 * and the README. Opt-in because it runs the live app for ~15s:
 *
 *     SCREENSHOTS=1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*Screenshots*'
 *
 * Output: composeApp/build/screenshots (override with SCREENSHOT_DIR).
 */
class Screenshots {
    private val enabled = System.getenv("SCREENSHOTS") == "1"
    private val out = File(System.getenv("SCREENSHOT_DIR") ?: "build/screenshots")

    private fun ImageComposeScene.frames(start: Long, ms: Long): Long {
        var t = start
        val end = start + ms * 1_000_000
        while (t < end) {
            render(t)
            t += 16_000_000
            Thread.sleep(4)
        }
        return t
    }

    private fun ImageComposeScene.save(name: String, t: Long) {
        File(out, "$name.png").writeBytes(render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    private fun ImageComposeScene.tap(x: Float, y: Float, t: Long): Long {
        sendPointerEvent(PointerEventType.Press, Offset(x, y))
        val time = frames(t, 50)
        sendPointerEvent(PointerEventType.Release, Offset(x, y))
        return frames(time, 900)
    }

    @Test
    fun capture() {
        if (!enabled) return
        out.mkdirs()
        val state = File(out, "state").apply { deleteRecursively(); mkdirs() }
        val graph = AppGraph.get(state.absolutePath, FakeFeed.client())
        // Never the real league: no fake players published, no real players in the pictures.
        check(graph.online.status.value == com.papertrading.data.remote.OnlineStatus.Disabled) { "Online league must be off in harnesses" }
        Thread.sleep(500)
        graph.trading.createProfile("Anthony S", "anthonys", Avatar("🦊", 0, 150f), "Momentum with discipline", RiskAppetite.BALANCED)
        Thread.sleep(300)
        graph.trading.placeOrder("JNJ", TradeSide.BUY, 10)
        Thread.sleep(500)
        graph.trading.placeOrder("JNJ", TradeSide.SELL, 10)
        graph.trading.startNewRun() // Archive run #1 so the career shows history.
        graph.trading.placeOrder("KO", TradeSide.BUY, 25)
        graph.trading.placeOrder("AAPL", TradeSide.BUY, 8)
        Thread.sleep(12_000) // Let the AI league trade so the live feed has content.

        val density = 2f
        val w = (412 * density).toInt()
        val h = (915 * density).toInt()
        val scene = ImageComposeScene(w, h, Density(density)) { App(graph, debug = PlatformDebug()) }
        var t = scene.frames(0, 1500)
        scene.save("home", t)

        t = scene.tap(w - 36 * density, 64 * density, t) // Avatar → Profile.
        t = scene.frames(t, 1200)
        scene.save("profile", t)

        val tabs = 3
        t = scene.tap(w / tabs * 1.5f, h - 40 * density, t) // Trade.
        t = scene.frames(t, 1200)
        scene.save("trade", t)

        t = scene.tap(w / tabs * 2.5f, h - 40 * density, t) // League.
        Thread.sleep(1000)
        t = scene.frames(t, 1200)
        scene.save("league", t)

        // League view toggle: My league | All-time | Live (thirds of the width).
        t = scene.tap(w / 2f, 180 * density, t)
        t = scene.frames(t, 1200)
        scene.save("league-alltime", t)
        t = scene.tap(w * 5 / 6f, 180 * density, t)
        Thread.sleep(1500)
        t = scene.frames(t, 1200)
        scene.save("league-live", t)
        t = scene.tap(w / 6f, 180 * density, t)
        t = scene.frames(t, 800)
        // League picker: tap the third badge (Gold) to browse it.
        t = scene.tap(222 * density, 262 * density, t)
        Thread.sleep(2500)
        t = scene.frames(t, 1500)
        scene.save("league-browse", t)
        // Offline: the banner over the last data, with trading paused.
        graph.connectivity.unreachable()
        t = scene.frames(t, 900)
        scene.save("offline-banner", t)
        graph.connectivity.reachable()
        scene.close()

        val noConnection = ImageComposeScene(w, h, Density(density)) { PaperTradingTheme { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { NoConnectionScreen() } } }
        noConnection.save("offline-first-launch", noConnection.frames(0, 800))
        noConnection.close()

        // Full-screen weekly results: promotion (mid-confetti), a hold and a demotion, plus a tablet.
        fun result(name: String, r: LeagueResult, width: Int = w, height: Int = h, settled: Int = 1) {
            val scene = ImageComposeScene(width, height, Density(density)) {
                PaperTradingTheme { WeeklyResultScreen(r, weeksSettled = settled, onContinue = {}, onViewLeague = {}) }
            }
            scene.save(name, scene.frames(0, 3200))
            scene.close()
        }
        // Onboarding's notification explainer (shown before the system prompt).
        val notificationsScene = ImageComposeScene(w, h, Density(density)) {
            PaperTradingTheme { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { NotificationsStep(onEnable = {}, onSkip = {}) } }
        }
        notificationsScene.save("onboarding-notifications", notificationsScene.frames(0, 1200))
        notificationsScene.close()
        // Debug menu card (Profile, debug builds), rendered on its own.
        val debugScene = ImageComposeScene(w, (380 * density).toInt(), Density(density)) {
            PaperTradingTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(16.dp)) {
                    DebugMenuCard(DebugActions({}, {}, {}), graph.trading.account.value!!)
                }
            }
        }
        debugScene.save("debug-menu", debugScene.frames(0, 500))
        debugScene.close()
        result("result-promoted", LeagueResult(0, Tier.SILVER, 2, 30, 640, WeekOutcome.PROMOTED, 0.063))
        result("result-stayed", LeagueResult(0, Tier.GOLD, 14, 30, 410, WeekOutcome.STAYED, 0.008), settled = 2)
        result("result-demoted", LeagueResult(0, Tier.PLATINUM, 28, 30, 120, WeekOutcome.DEMOTED, -0.041))
        result("result-promoted-tablet", LeagueResult(0, Tier.GOLD, 1, 30, 910, WeekOutcome.PROMOTED, 0.11), width = (1280 * density).toInt(), height = (800 * density).toInt())
        state.deleteRecursively()
    }
}
