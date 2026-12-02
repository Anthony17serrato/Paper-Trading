package com.papertrading

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.papertrading.data.SessionState
import com.papertrading.domain.Avatar
import com.papertrading.domain.LeagueResult
import com.papertrading.domain.RiskAppetite
import com.papertrading.domain.Tier
import com.papertrading.domain.TradeSide
import com.papertrading.domain.WeekOutcome
import com.papertrading.ui.debug.PlatformDebug
import com.papertrading.ui.game.WeeklyResultScreen
import com.papertrading.ui.home.HomeScreen
import com.papertrading.ui.leaderboard.LeagueScreen
import com.papertrading.ui.live.FeedRow
import com.papertrading.ui.live.copyState
import com.papertrading.ui.markets.MarketsScreen
import com.papertrading.ui.markets.TicketRequest
import com.papertrading.ui.profile.ProfileScreen
import com.papertrading.ui.onboarding.OnboardingScreen
import com.papertrading.ui.onboarding.NotificationsStep
import com.papertrading.ui.theme.PaperTradingTheme
import com.papertrading.util.nowMillis
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/**
 * Renders the main screens across screen sizes, densities and font scales, to check typography
 * for clipping, overflow and awkward wrapping (Android allows font scale up to 2.0).
 *
 *     TYPOGRAPHY=1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*TypographyMatrix*'
 *
 * Output: composeApp/build/typography/<config>/<screen>.png
 */
class TypographyMatrix {
    private val enabled = System.getenv("TYPOGRAPHY") == "1"
    private val out = File(System.getenv("TYPOGRAPHY_DIR") ?: "build/typography")

    private data class Config(val name: String, val widthDp: Int, val heightDp: Int, val density: Float, val fontScale: Float)

    private val configs = listOf(
        Config("small-320dp-1.0x", 320, 640, 2f, 1.0f),
        Config("phone-360dp-0.85x-xxhdpi", 360, 780, 3f, 0.85f),
        Config("phone-360dp-1.3x", 360, 780, 2.5f, 1.3f),
        Config("phone-412dp-2.0x", 412, 915, 2f, 2.0f),
        Config("phone-320dp-2.0x-mdpi", 320, 640, 1f, 2.0f),
        Config("tablet-1280dp-1.5x", 1280, 800, 1.5f, 1.5f),
    )

    private fun shot(config: Config, name: String, ms: Long = 1500, heightDp: Int = config.heightDp, content: @Composable () -> Unit) {
        val w = (config.widthDp * config.density).toInt()
        val h = (heightDp * config.density).toInt()
        val scene = ImageComposeScene(w, h, AndroidFontDensity(config.density, config.fontScale), content = content)
        var t = 0L
        val end = ms * 1_000_000
        while (t < end) {
            scene.render(t)
            t += 16_000_000
            Thread.sleep(3)
        }
        val dir = File(out, config.name).apply { mkdirs() }
        File(dir, "$name.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }

    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        PaperTradingTheme { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() } }
    }

    @Test
    fun androidCurveMatchesPlatformTable() {
        val d = AndroidFontDensity(1f, 2f)
        with(d) {
            kotlin.test.assertEquals(26f, 14.sp.toDp().value, 0.01f) // Body text nearly doubles…
            kotlin.test.assertTrue(57.sp.toDp().value < 70f) // …display text barely grows.
        }
    }

    @Test
    fun render() {
        if (!enabled) return
        out.mkdirs()
        val state = File(out, "state").apply { deleteRecursively(); mkdirs() }
        val graph = AppGraph.get(state.absolutePath, FakeFeed.client())
        // Never the real league: no fake players published, no real players in the pictures.
        check(graph.online.status.value == com.papertrading.data.remote.OnlineStatus.Disabled) { "Online league must be off in harnesses" }
        Thread.sleep(500)
        graph.trading.createProfile("Alexandria Montgomery-Smith", "alexandria", Avatar("🦊", 0, 150f), "Momentum with discipline", RiskAppetite.BALANCED)
        Thread.sleep(300)
        graph.trading.placeOrder("JNJ", TradeSide.BUY, 10)
        Thread.sleep(300)
        graph.trading.placeOrder("JNJ", TradeSide.SELL, 10)
        graph.trading.placeOrder("KO", TradeSide.BUY, 25)
        graph.trading.placeOrder("BRK.B", TradeSide.BUY, 3)
        Thread.sleep(10_000)
        val account = (graph.trading.session.value as SessionState.Active).account

        configs.forEach { c ->
            // Onboarding: the first screen, and the whole scrolling form in one tall frame.
            shot(c, "0-onboarding") { Themed { OnboardingScreen(handles = com.papertrading.data.LocalHandles(), onCreate = { _, _, _, _, _ -> }) } }
            shot(c, "0-onboarding-notifications") { Themed { NotificationsStep(onEnable = {}, onSkip = {}) } }
            shot(c, "0-onboarding-full", heightDp = 2600) { Themed { OnboardingScreen(handles = com.papertrading.data.LocalHandles(), onCreate = { _, _, _, _, _ -> }) } }
            shot(c, "1-home-shell") { App(graph, debug = PlatformDebug()) }
            shot(c, "2-profile") { Themed { ProfileScreen(graph, graph.trading.account.value ?: account, onBack = {}) } }
            shot(c, "3-trade") { Themed { MarketsScreen(graph, account, selectedSymbol = null, onSelect = {}) } }
            shot(c, "4-stock") { Themed { MarketsScreen(graph, account, selectedSymbol = "TSLA", onSelect = {}) } }
            shot(c, "5-ticket", ms = 2000) {
                Themed { MarketsScreen(graph, account, selectedSymbol = "TSLA", onSelect = {}, ticketRequest = TicketRequest(TradeSide.BUY)) }
            }
            shot(c, "6-league") { Themed { LeagueScreen(graph, account, selectedTraderId = null, onSelect = {}, onCopy = {}) } }
            shot(c, "7-live-rows") {
                Themed {
                    Column {
                        val now = nowMillis()
                        graph.leaderboard.feed.value.take(6).forEach { item ->
                            FeedRow(item, now, onClick = {}, copy = copyState(item, account), onCopy = {})
                        }
                    }
                }
            }
            shot(c, "8-result", ms = 3200) {
                Themed {
                    WeeklyResultScreen(
                        LeagueResult(0, Tier.PLATINUM, 28, 30, 120, WeekOutcome.DEMOTED, -0.041),
                        weeksSettled = 3,
                        onContinue = {},
                        onViewLeague = {},
                    )
                }
            }
            shot(c, "9-trader") {
                Themed {
                    val first = graph.leaderboard.myGroup.value?.members?.firstOrNull { it.profile.isAi }
                    LeagueScreen(graph, account, selectedTraderId = first?.profile?.id, onSelect = {}, onCopy = {})
                }
            }
        }
        state.deleteRecursively()
    }
}

/**
 * A [Density] that scales fonts like Android 14+, which grows large text less than small text
 * (AOSP `FontScaleConverterFactory` tables). Linear scaling would overstate headings at 2×.
 */
class AndroidFontDensity(override val density: Float, override val fontScale: Float) : Density {
    private val fromSp = floatArrayOf(8f, 10f, 12f, 14f, 18f, 20f, 24f, 30f, 100f)
    private val tables = sortedMapOf(
        1.15f to floatArrayOf(9.2f, 11.5f, 13.8f, 16.4f, 19.8f, 21.8f, 25.2f, 30f, 100f),
        1.3f to floatArrayOf(10.4f, 13f, 15.6f, 18.8f, 21.6f, 23.6f, 26.4f, 30f, 100f),
        1.5f to floatArrayOf(12f, 15f, 18f, 22f, 24f, 26f, 28f, 30f, 100f),
        1.8f to floatArrayOf(14.4f, 18f, 21.6f, 24.4f, 27.6f, 30.8f, 32.8f, 34.8f, 100f),
        2.0f to floatArrayOf(16f, 20f, 24f, 26f, 30f, 34f, 36f, 38f, 100f),
    )

    private fun scale(sp: Float): Float {
        val table = tables.entries.minByOrNull { kotlin.math.abs(it.key - fontScale) }?.takeIf { kotlin.math.abs(it.key - fontScale) < 0.01f }?.value
            ?: return sp * fontScale // Not a non-linear step (e.g. 0.85×, 1.0×): linear, as on Android.
        if (sp <= fromSp.first()) return sp * table.first() / fromSp.first()
        if (sp >= fromSp.last()) return sp
        val i = fromSp.indexOfFirst { it >= sp }
        val t = (sp - fromSp[i - 1]) / (fromSp[i] - fromSp[i - 1])
        return table[i - 1] + t * (table[i] - table[i - 1])
    }

    override fun TextUnit.toDp(): Dp = Dp(scale(value))
    override fun Dp.toSp(): TextUnit = (value / fontScale).sp
}
