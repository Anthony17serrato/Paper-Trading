package com.papertrading

import com.papertrading.data.StockCatalog
import com.papertrading.data.feed.FeedClient
import com.papertrading.domain.Tier
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.math.sin
import kotlin.random.Random

/**
 * A deterministic stand-in for the published feed (docs/FEED.md), for screenshots and the
 * typography matrix: catalog prices, chart bars, and an AI league with trades in the latest window.
 */
object FakeFeed {
    private const val MINUTE = 60_000L
    private const val DAY = 24 * 3_600_000L

    /**
     * [boost] multiplies a symbol's current price at request time (store screenshots move the market
     * after the demo player buys, so their holdings show gains).
     */
    fun client(now: Long = System.currentTimeMillis(), boost: (String) -> Double = { 1.0 }): HttpClient {
        // Published "now", so the latest window's AI trades are revealed over the next few seconds.
        val asOf = now
        val windowStart = now - 15 * MINUTE
        val windowEnd = now - 16 * MINUTE + 15 * MINUTE
        val meta = """"v":1,"asOf":$asOf,"windowStart":$windowStart,"windowEnd":$windowEnd,"marketOpen":true,"feed":"delayed_sip""""
        fun price(symbol: String, t: Long): Double {
            val base = StockCatalog.bySymbol[symbol]?.basePrice ?: 100.0
            val phase = symbol.hashCode() % 100 / 10.0
            return base * (1 + 0.04 * sin(t / 7_200_000.0 + phase) + 0.02 * sin(t / 900_000.0 + phase))
        }
        fun quotes() = StockCatalog.stocks.joinToString(",", prefix = "{$meta,\"q\":{", postfix = "}}") { s ->
            "\"${s.symbol}\":[${price(s.symbol, windowEnd) * boost(s.symbol)},${price(s.symbol, windowEnd - DAY)},${price(s.symbol, windowEnd - 6 * 3_600_000)}]"
        }
        fun bars(symbol: String): String {
            val day = (0 until 26).map { windowEnd - (25 - it) * 15 * MINUTE }.joinToString(",") { "[$it,${price(symbol, it)}]" }
            val month = (0 until 22).map { windowEnd - (21 - it) * DAY }.joinToString(",") { "[$it,${price(symbol, it)}]" }
            return """{"asOf":$windowEnd,"day":[$day],"month":[$month]}"""
        }
        val names = listOf("Ava Chen", "Marcus Webb", "Priya Nair", "Leo Martins", "Sofia Rossi", "Kenji Sato", "Amara Okafor",
            "Noah Fischer", "Isla Novak", "Diego Alvarez", "Hana Kim", "Omar Haddad", "Freya Lund", "Mateo Silva", "Zara Patel",
            "Elias Berg", "Chloe Dubois", "Yusuf Demir", "Maya Johnson", "Tomas Horvat", "Nia Mensah", "Arjun Rao", "Lena Vogel",
            "Kai Nakamura", "Rosa Ortega", "Felix Grant", "Ines Costa", "Samir Aziz", "Mila Petrov", "Jonah Price")
        val emojis = listOf("🦊", "🐺", "🦋", "🦁", "🐬", "🐉", "🦒", "🐻", "🐧", "🐯", "🦉", "🦅", "🦌", "🐆", "🦄", "🐙", "🐝", "🐢", "🦜", "🦈", "🐼", "🦓", "🐨", "🚀", "🌵", "🐳", "🌻", "⚡", "🍀")
        fun league(tier: Tier): String {
            val traders = (0 until 29).joinToString(",") { i ->
                val rnd = Random(tier.ordinal * 100 + i)
                val name = names[(i + tier.ordinal) % names.size] + if (i >= names.size) " ${i / names.size + 1}" else ""
                val handle = name.lowercase().filter { it in 'a'..'z' } + i
                var cash = 10_000.0
                val trades = ArrayList<String>()
                var t = windowEnd - 10 * DAY + rnd.nextLong(DAY)
                var n = 0
                while (t < windowStart - 2 * 3_600_000) {
                    val symbol = StockCatalog.stocks[rnd.nextInt(StockCatalog.stocks.size)].symbol
                    val buy = price(symbol, t)
                    val qty = maxOf(1, (cash * (0.1 + rnd.nextDouble() * 0.3) / buy).toInt())
                    val sellAt = minOf(t + 30 * MINUTE + rnd.nextLong(6 * 3_600_000), windowStart - 3_600_000)
                    if (sellAt <= t || qty * buy > cash) break
                    val sell = price(symbol, sellAt) * (1 + (tier.ordinal - 2) * 0.002)
                    trades += "[\"$handle-${n++}\",$t,\"$symbol\",\"BUY\",$qty,$buy]"
                    trades += "[\"$handle-${n++}\",$sellAt,\"$symbol\",\"SELL\",$qty,$sell]"
                    cash += qty * (sell - buy)
                    t = sellAt + 2 * 3_600_000 + rnd.nextLong(12 * 3_600_000)
                }
                // One trade in the latest window, revealed ~i × 0.4 s after publishing (trickle-in).
                val recent = windowStart + i * 400L
                val symbol = StockCatalog.stocks[(i * 7 + tier.ordinal) % StockCatalog.stocks.size].symbol
                val qty = maxOf(1, (cash * 0.2 / price(symbol, recent)).toInt())
                trades += "[\"$handle-${n++}\",$recent,\"$symbol\",\"BUY\",$qty,${price(symbol, recent)}]"
                """{"id":"ai-${tier.name.lowercase()}-$i","name":"$name","handle":"$handle","emoji":"${emojis[i % emojis.size]}","shape":$i,
                   |"hue":${(i * 47) % 360}.0,"bio":"Charts and coffee.","appetite":"BALANCED","base":{"at":0,"cash":10000.0,"positions":[]},
                   |"trades":[${trades.joinToString(",")}],"equity":[]}""".trimMargin()
            }
            return "{$meta,\"traders\":[$traders]}"
        }
        return HttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            val body = when {
                path.endsWith("/quotes.json") -> quotes()
                path.contains("/bars/") -> {
                    val file = path.substringAfterLast('/').removeSuffix(".json")
                    val symbol = StockCatalog.stocks.firstOrNull { FeedClient.fileName(it.symbol) == file }?.symbol
                        ?: return@MockEngine respondError(HttpStatusCode.NotFound)
                    bars(symbol)
                }
                path.contains("/ai/") -> league(Tier.valueOf(path.substringAfterLast('/').removeSuffix(".json")))
                else -> return@MockEngine respondError(HttpStatusCode.NotFound)
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
        })
    }
}
