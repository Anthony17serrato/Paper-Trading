package com.papertrading

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.papertrading.data.SessionState
import com.papertrading.domain.Avatar
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.RiskAppetite
import com.papertrading.domain.Tier
import com.papertrading.domain.TradeSide
import com.papertrading.domain.WeekOutcome
import com.papertrading.ui.game.WeeklyResultScreen
import com.papertrading.ui.markets.MarketsScreen
import com.papertrading.ui.theme.PaperTradingTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/**
 * Raw phone screens for the Google Play listing: the real app with a demo player (not a real
 * user), at 1080 px wide. `tools/store/compose_store_assets.py` frames them with headlines.
 *
 *     STORE=1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*StoreScreenshots*'
 *
 * Output: PNGs in composeApp/build/store/raw. See docs/PLAY_RELEASE.md.
 */
class StoreScreenshots {
    private val enabled = System.getenv("STORE") == "1"
    private val out = File(System.getenv("STORE_DIR") ?: "build/store/raw")

    // 412 × 892 dp at 2.625× = 1081 × 2341 px, a common modern phone. The top 32 dp is left for the
    // status bar the compositor draws.
    private val density = 2.625f
    private val widthDp = 412
    private val heightDp = 892
    private val statusBarDp = 32

    /** Prices the demo player's holdings have moved to (set step by step for a rising curve). */
    @Volatile private var lift = 1.0
    private val held = mapOf("NVDA" to 1.0, "AAPL" to 0.7, "MSFT" to 0.55, "COST" to 0.4)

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

    private fun ImageComposeScene.tap(xDp: Float, yDp: Float, t: Long): Long {
        val at = Offset(xDp * density, (yDp + statusBarDp) * density)
        sendPointerEvent(PointerEventType.Press, at)
        val time = frames(t, 50)
        sendPointerEvent(PointerEventType.Release, at)
        return frames(time, 900)
    }

    private fun scene(content: @Composable () -> Unit) = ImageComposeScene(
        (widthDp * density).toInt(),
        (heightDp * density).toInt(),
        Density(density),
    ) {
        PaperTradingTheme {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(top = statusBarDp.dp)) { content() }
        }
    }

    @Test
    fun capture() {
        if (!enabled) return
        out.mkdirs()
        val state = File(out, "state").apply { deleteRecursively(); mkdirs() }
        val feed = FakeFeed.client(boost = { symbol -> held[symbol]?.let { 1 + (lift - 1) * it } ?: 1.0 })
        val graph = AppGraph.get(state.absolutePath, feed)
        // Never the real league: no fake players published, no real players in the pictures.
        check(graph.online.status.value == com.papertrading.data.remote.OnlineStatus.Disabled) { "Online league must be off in harnesses" }
        Thread.sleep(800)
        graph.trading.createProfile("Jordan Lee", "jordanlee", Avatar("🦊", 0, 150f), "Patient, then decisive", RiskAppetite.BALANCED)
        Thread.sleep(500)
        // A balanced book, each position about a fifth of the portfolio (Bronze allows 25%).
        held.keys.forEach { symbol ->
            val price = graph.market.quotes.value.getValue(symbol).price
            graph.trading.placeOrder(symbol, TradeSide.BUY, maxOf(1, (1_950 / price).toInt()))
            Thread.sleep(300)
        }
        // Walk the market up (with a couple of dips) so the equity curve and the week look real.
        for (step in listOf(1.006, 1.003, 1.014, 1.024, 1.019, 1.033, 1.045, 1.039, 1.056, 1.068, 1.063, 1.079, 1.088)) {
            lift = step
            graph.market.refreshNow()
            Thread.sleep(5_600)
        }
        Thread.sleep(3_000)
        val account = (graph.trading.session.value as SessionState.Active).account

        val home = scene { App(graph) }
        var t = home.frames(0, 2000)
        home.save("1-home", t)
        t = home.tap(widthDp / 6f * 5, (heightDp - statusBarDp) - 40f, t) // League tab.
        Thread.sleep(1500)
        t = home.frames(t, 1500)
        home.save("2-league", t)
        t = home.tap(widthDp * 5 / 6f, 180f, t) // Live.
        Thread.sleep(1500)
        t = home.frames(t, 1500)
        home.save("4-live", t)
        t = home.tap(widthDp - 36f, 64f, home.tap(widthDp / 6f, (heightDp - statusBarDp) - 40f, t)) // Home → avatar → Profile.
        t = home.frames(t, 1500)
        home.save("6-profile", t)
        home.close()

        val stock = scene { MarketsScreen(graph, account, selectedSymbol = "NVDA", onSelect = {}) }
        stock.save("3-stock", stock.frames(0, 2500))
        stock.close()

        val result = scene {
            WeeklyResultScreen(LeagueResult(0, Tier.SILVER, 2, 30, 742, WeekOutcome.PROMOTED, 0.081), weeksSettled = 1, onContinue = {}, onViewLeague = {})
        }
        result.save("5-promoted", result.frames(0, 2600))
        result.close()
        state.deleteRecursively()
    }
}
