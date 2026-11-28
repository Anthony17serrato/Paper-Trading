package com.papertrading.data

import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.EquityPoint
import com.papertrading.domain.Progression
import com.papertrading.domain.RiskAppetite
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import kotlin.math.exp
import kotlin.math.max
import kotlin.random.Random

/**
 * Generates a league of simulated rival traders with deterministic, realistic histories so the
 * leaderboard is populated on first launch. Each rival has a latent *skill* (edge per trade) and
 * *riskiness* (position sizing / volatility), which the score engine then has to discover from
 * the raw trades – exactly as it does for real users.
 *
 * Replace with a remote leaderboard service once a backend exists.
 */
/** A simulated league member: their account plus the hidden traits that drive their decisions. */
data class Rival(
    val account: Account,
    /** 0 = careful, 1 = reckless. Drives position sizing, stop distance and activity. */
    val riskiness: Double,
    /** Roughly -0.8..1.2. Higher means better stock selection and loss discipline. */
    val skill: Double,
)

object CompetitorGenerator {

    private data class Persona(val name: String, val handle: String, val emoji: String, val bio: String, val risk: Double)

    private val personas = listOf(
        Persona("Ava Chen", "avaquant", "🦊", "Mean reversion maximalist.", 0.35),
        Persona("Marcus Webb", "thetamarcus", "🐺", "Small size, high conviction.", 0.45),
        Persona("Priya Nair", "priyaprofits", "🦋", "Momentum and patience.", 0.3),
        Persona("Leo Martins", "leoleverage", "🦁", "Go big or go home.", 0.95),
        Persona("Sofia Rossi", "sofiaswing", "🐬", "Swing trader. Coffee first.", 0.5),
        Persona("Kenji Sato", "kenjicharts", "🐉", "Charts don't lie (often).", 0.55),
        Persona("Amara Okafor", "amaraalpha", "🦒", "Hunting asymmetric bets.", 0.7),
        Persona("Noah Fischer", "noahfills", "🐻", "Slow and steady compounding.", 0.1),
        Persona("Isla Novak", "islaindex", "🐧", "Diversify everything.", 0.15),
        Persona("Diego Alvarez", "diegodips", "🐯", "Buying every dip since forever.", 0.6),
        Persona("Hana Kim", "hanahedge", "🦉", "Risk first, returns second.", 0.05),
        Persona("Omar Haddad", "omaroptions", "🦅", "Volatility is opportunity.", 0.8),
        Persona("Freya Lund", "freyafundamentals", "🦌", "Valuation nerd.", 0.25),
        Persona("Mateo Silva", "mateomomentum", "🐆", "Trend is my friend.", 0.65),
        Persona("Zara Patel", "zaraz", "🦄", "Quant by day, DJ by night.", 0.5),
        Persona("Elias Berg", "eliasbreakout", "🐙", "Breakouts only.", 0.7),
        Persona("Chloe Dubois", "chloecandles", "🐝", "Candlestick whisperer.", 0.55),
        Persona("Yusuf Demir", "yusufyield", "🐢", "Dividends and discipline.", 0.12),
        Persona("Maya Johnson", "mayamacro", "🦜", "Macro tourist.", 0.45),
        Persona("Tomas Horvat", "tomastape", "🦈", "Reading the tape.", 0.4),
        Persona("Nia Mensah", "niamoves", "🐼", "Small caps, big dreams.", 0.85),
        Persona("Arjun Rao", "arjunarb", "🦓", "Spreads and stat-arb.", 0.2),
        Persona("Lena Vogel", "lenalongterm", "🐨", "Holding through the noise.", 0.2),
        Persona("Kai Nakamura", "kaiyolo", "🚀", "YOLO, responsibly.", 1.0),
        Persona("Rosa Ortega", "rosarisk", "🌵", "Position sizing is everything.", 0.15),
        Persona("Felix Grant", "felixflow", "🐳", "Following the flow.", 0.5),
        Persona("Ines Costa", "inescompounder", "🌻", "Compounding quietly.", 0.1),
        Persona("Samir Aziz", "samirscalps", "⚡", "Scalping the open.", 0.75),
        Persona("Mila Petrov", "milavalue", "🍀", "Deep value, deep patience.", 0.3),
        Persona("Jonah Price", "jonahgamma", "🎯", "Precision entries.", 0.4),
    )

    private const val STARTING_BALANCE = Progression.STARTING_BALANCE
    private const val DAY = 86_400_000L

    fun generate(now: Long, seed: Long = 7L): List<Rival> =
        personas.mapIndexed { index, persona -> generateTrader(index, persona, now, seed) }

    private fun generateTrader(index: Int, persona: Persona, now: Long, seed: Long): Rival {
        val rnd = Random(seed * 7_919 + index * 104_729)
        val riskiness = (persona.risk + (rnd.nextDouble() - 0.5) * 0.2).coerceIn(0.0, 1.0) // 0 = careful, 1 = reckless
        val skill = (rnd.nextGaussian() * 0.45 + 0.15).coerceIn(-0.8, 1.2)
        val tradeCount = 6 + rnd.nextInt(55)
        val stocks = StockCatalog.stocks

        val trades = ArrayList<Trade>(tradeCount * 2)
        val curve = ArrayList<EquityPoint>(tradeCount + 1)
        var equity = STARTING_BALANCE
        var time = now - (tradeCount * 4 + 1) * DAY // Max 3.5 days per round trip, so history ends before now.
        curve += EquityPoint(time, equity)

        repeat(tradeCount) { n ->
            val stock = stocks[rnd.nextInt(stocks.size)]
            val sizing = ((0.04 + riskiness * 0.5) * (0.6 + 0.8 * rnd.nextDouble())).coerceAtMost(0.95)
            val entry = stock.basePrice * exp(rnd.nextGaussian() * 0.08)
            val quantity = max(1, (equity * sizing / entry).toInt())
            val tradeVol = 0.015 + riskiness * 0.09
            val tradeReturn = (rnd.nextGaussian() * tradeVol + skill * 0.012 + riskiness * 0.003).coerceAtLeast(-0.6)
            val exit = entry * (1 + tradeReturn)
            val costBasis = entry * quantity
            val pnl = (exit - entry) * quantity

            trades += Trade(
                id = "${persona.handle}-$n-b", symbol = stock.symbol, side = TradeSide.BUY,
                quantity = quantity, price = entry, timestamp = time, portfolioValue = equity,
            )
            val holdDays = 1 + rnd.nextInt(3)
            time += holdDays * DAY + rnd.nextLong(DAY / 2)
            trades += Trade(
                id = "${persona.handle}-$n-s", symbol = stock.symbol, side = TradeSide.SELL,
                quantity = quantity, price = exit, timestamp = time, realizedPnl = pnl,
                costBasis = costBasis, portfolioValue = equity + pnl,
            )
            equity += pnl
            curve += EquityPoint(time, equity)
        }

        val appetite = when {
            riskiness < 0.33 -> RiskAppetite.CONSERVATIVE
            riskiness < 0.66 -> RiskAppetite.BALANCED
            else -> RiskAppetite.AGGRESSIVE
        }
        val profile = TraderProfile(
            id = "bot-${persona.handle}",
            displayName = persona.name,
            handle = persona.handle,
            avatar = Avatar(emoji = persona.emoji, shape = index, hue = (index * 47f) % 360f),
            bio = persona.bio,
            riskAppetite = appetite,
            createdAt = curve.first().timestamp - DAY * (1 + rnd.nextInt(60)),
            isAi = true,
        )
        val account = Account(
            profile = profile,
            startingBalance = STARTING_BALANCE,
            cash = equity,
            trades = trades,
            equityHistory = curve,
        )
        return Rival(account, riskiness, skill)
    }
}
