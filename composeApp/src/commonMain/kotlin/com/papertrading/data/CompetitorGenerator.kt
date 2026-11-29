package com.papertrading.data

import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.EquityPoint
import com.papertrading.domain.LeagueCalendar
import com.papertrading.domain.LeagueRules
import com.papertrading.domain.Progression
import com.papertrading.domain.RiskAppetite
import com.papertrading.domain.Trade
import com.papertrading.domain.Tier
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import kotlin.math.exp
import kotlin.math.max
import kotlin.random.Random

/** A simulated league member: their account plus the hidden traits that drive their decisions. */
data class Rival(
    val account: Account,
    /** 0 = careful, 1 = reckless. Drives position sizing, stop distance and activity. */
    val riskiness: Double,
    /** Roughly -0.8..1.2. Higher means better stock selection and loss discipline. */
    val skill: Double,
    /** The league this AI plays in (AI don't change leagues). */
    val league: Tier = Tier.BRONZE,
)

/**
 * The AI league population: [AI_PER_LEAGUE] stable AI traders in every league, stronger in higher
 * leagues, so every weekly group is full from day one. Histories are generated on a fixed absolute
 * timeline (12-hour slots since [CAREER_START]) with per-slot seeds, so every device and every
 * launch agrees on past trades and weekly results. Each AI has hidden *skill* and *riskiness* that
 * the score engine has to discover from the raw trades, as it does for real players.
 */
object CompetitorGenerator {

    private data class Persona(val name: String, val handle: String, val emoji: String, val bio: String, val risk: Double)

    private val handcrafted = listOf(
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


    private val firstNames = listOf(
        "Liam", "Olivia", "Ethan", "Mia", "Lucas", "Aria", "Mason", "Layla", "Theo", "Nora", "Ravi", "Elena", "Jonas", "Sara",
        "Tariq", "Yuki", "Bruno", "Clara", "Andre", "Leila", "Owen", "Ivy", "Hugo", "Zoe", "Kofi", "Anya", "Mateus", "Grace",
        "Dev", "Lucia", "Finn", "Maya", "Rohan", "Elsa", "Caleb", "Nadia", "Pablo", "Ruby", "Seth", "Tara",
    )
    private val lastNames = listOf(
        "Shaw", "Ibarra", "Kowalski", "Mendes", "Okoro", "Lindqvist", "Park", "Rahman", "Bauer", "Costa", "Dahl", "Ferreira",
        "Grant", "Hughes", "Iyer", "Jensen", "Keller", "Lopez", "Moreau", "Nakamura", "Olsen", "Petrov", "Quinn", "Rossi",
        "Silva", "Tanaka", "Ueda", "Varga", "Walsh", "Young", "Zhou", "Adler", "Becker", "Chopra", "Duarte", "Engel",
    )
    private val bios = listOf(
        "Trend follower.", "Buy the rumor, sell the news.", "Risk first.", "Earnings season enjoyer.", "Patient capital.",
        "Momentum or nothing.", "Value with a catalyst.", "Small size, many shots.", "Charts and coffee.", "Index plus a little spice.",
    )
    private val emojis = listOf(
        "🦊", "🐺", "🦋", "🦁", "🐬", "🐉", "🦒", "🐻", "🐧", "🐯", "🦉", "🦅", "🦌", "🐆", "🦄", "🐙", "🐝", "🐢", "🦜", "🦈",
        "🐼", "🦓", "🐨", "🚀", "🌵", "🐳", "🌻", "⚡", "🍀", "🎯", "🦔", "🐸", "🦩", "🐞", "🌊", "🔥", "🌙", "⭐", "🍄", "🦭",
    )

    const val AI_PER_LEAGUE = LeagueRules.GROUP_SIZE - 1
    private const val STARTING_BALANCE = Progression.STARTING_BALANCE
    private const val HOUR = 3_600_000L
    private const val SLOT = 12 * HOUR

    /** Fixed start of every AI career (Friday 2026-08-07 21:00 UTC). */
    val CAREER_START: Long = LeagueCalendar.start(LeagueCalendar.weekOf(1_786_309_200_000L))

    /** All AI traders, with history up to [now]. Index ranges map to leagues (29 per league). */
    fun generate(now: Long, seed: Long = 7L): List<Rival> =
        (0 until AI_PER_LEAGUE * Tier.entries.size).map { generateTrader(it, now, seed) }

    /** The AI of one league only. */
    fun generateLeague(league: Tier, now: Long, seed: Long = 7L): List<Rival> =
        (league.ordinal * AI_PER_LEAGUE until (league.ordinal + 1) * AI_PER_LEAGUE).map { generateTrader(it, now, seed) }

    private fun persona(index: Int, rnd: Random): Persona {
        // Spread the hand-written personas across leagues: every 6th AI in a league is one of them.
        val league = index / AI_PER_LEAGUE
        val slot = index % AI_PER_LEAGUE
        if (slot % 6 == 0) {
            val handIndex = league * 5 + slot / 6
            if (handIndex < handcrafted.size) return handcrafted[handIndex]
        }
        val first = firstNames[(index * 7 + 3) % firstNames.size]
        val last = lastNames[(index * 11 + league * 5) % lastNames.size]
        val handle = (first + last).lowercase().filter { it in 'a'..'z' }.take(16) + (index % 97)
        return Persona("$first $last", handle, emojis[index % emojis.size], bios[index % bios.size], rnd.nextDouble())
    }

    private fun generateTrader(index: Int, now: Long, seed: Long): Rival {
        val rnd = Random(seed * 7_919 + index * 104_729)
        val league = Tier.entries[index / AI_PER_LEAGUE]
        val persona = persona(index, rnd)
        val riskiness = (persona.risk + (rnd.nextDouble() - 0.5) * 0.2).coerceIn(0.0, 1.0) // 0 = careful, 1 = reckless
        // Stronger AI in higher leagues, with overlap between neighbouring leagues.
        val skill = (rnd.nextGaussian() * 0.3 - 0.25 + league.ordinal * 0.17).coerceIn(-0.8, 1.2)
        val activity = 0.18 + riskiness * 0.25 + rnd.nextDouble() * 0.12 // Chance of a round trip per 12h slot.
        val stocks = StockCatalog.stocks

        val trades = ArrayList<Trade>()
        val curve = ArrayList<EquityPoint>()
        var equity = STARTING_BALANCE
        curve += EquityPoint(CAREER_START, equity)

        var slotStart = CAREER_START
        var n = 0
        while (slotStart + SLOT <= now + SLOT) {
            val slotRnd = Random(seed * 31 + index * 1_000_003L + (slotStart / SLOT))
            if (slotRnd.nextDouble() < activity) {
                val buyAt = slotStart + slotRnd.nextLong(6 * HOUR)
                val sellAt = buyAt + HOUR + slotRnd.nextLong(5 * HOUR)
                if (sellAt > now) break
                val stock = stocks[slotRnd.nextInt(stocks.size)]
                val sizing = ((0.04 + riskiness * 0.5) * (0.6 + 0.8 * slotRnd.nextDouble())).coerceAtMost(0.95)
                val entry = stock.basePrice * exp(slotRnd.nextGaussian() * 0.08)
                val quantity = max(1, (equity * sizing / entry).toInt())
                val tradeVol = 0.015 + riskiness * 0.06
                val tradeReturn = (slotRnd.nextGaussian() * tradeVol + skill * 0.012 + riskiness * 0.002).coerceAtLeast(-0.5)
                val exit = entry * (1 + tradeReturn)
                val pnl = (exit - entry) * quantity
                trades += Trade("${persona.handle}-$n-b", stock.symbol, TradeSide.BUY, quantity, entry, buyAt, portfolioValue = equity)
                trades += Trade(
                    "${persona.handle}-$n-s", stock.symbol, TradeSide.SELL, quantity, exit, sellAt,
                    realizedPnl = pnl, costBasis = entry * quantity, portfolioValue = equity + pnl,
                )
                equity += pnl
                curve += EquityPoint(sellAt, equity)
                n++
            }
            slotStart += SLOT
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
            createdAt = CAREER_START - HOUR * (1 + rnd.nextInt(24 * 30)),
            isAi = true,
        )
        val account = Account(
            profile = profile,
            startingBalance = STARTING_BALANCE,
            cash = equity,
            trades = trades,
            equityHistory = curve,
            league = league,
        )
        return Rival(account, riskiness, skill, league)
    }
}
