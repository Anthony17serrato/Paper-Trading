package com.papertrading.data.feed

import com.papertrading.data.Connectivity
import com.papertrading.domain.Tier
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** The window and publish time every feed file carries (see docs/FEED.md). */
data class FeedMeta(val asOf: Long, val windowStart: Long, val windowEnd: Long, val marketOpen: Boolean, val feed: String)

/** `quotes.json`: symbol -> [price, previousClose, sessionOpen]. */
data class FeedQuotes(val meta: FeedMeta, val prices: Map<String, FeedPrice>)

data class FeedPrice(val price: Double, val previousClose: Double, val sessionOpen: Double)

/** `bars/{SYMBOL}.json`: the latest session's 15-minute closes and ~30 daily closes, oldest first. */
data class FeedBars(val day: List<Pair<Long, Double>>, val month: List<Pair<Long, Double>>)

/** `ai/{LEAGUE}.json`. */
data class FeedAiLeague(val meta: FeedMeta, val traders: List<FeedAiTrader>)

data class FeedAiTrader(
    val id: String,
    val name: String,
    val handle: String,
    val emoji: String,
    val shape: Int,
    val hue: Float,
    val bio: String,
    val appetite: String,
    val baseAt: Long,
    val baseCash: Double,
    /** symbol -> (quantity, average cost) */
    val basePositions: List<Triple<String, Int, Double>>,
    val trades: List<FeedAiTrade>,
    val equity: List<Pair<Long, Double>>,
)

data class FeedAiTrade(val id: String, val timestamp: Long, val symbol: String, val buy: Boolean, val quantity: Int, val price: Double)

/** The server answered with an error status (so the network itself works). */
class FeedHttpException(val status: Int, path: String) : Exception("Feed HTTP $status for $path")

/**
 * Reads the static feed (docs/FEED.md) from [baseUrl]. Every request reports to [connectivity].
 * A per-minute cache-busting parameter lets the CDN serve one copy per minute to everyone.
 */
class FeedClient(
    private val baseUrl: String,
    private val client: HttpClient,
    private val connectivity: Connectivity,
    private val clock: () -> Long,
) {
    private suspend fun fetch(path: String): JsonElement {
        val response = try {
            client.get("${baseUrl.trimEnd('/')}/$path") { parameter("m", clock() / 60_000) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            connectivity.unreachable()
            throw e
        }
        connectivity.reachable()
        if (!response.status.isSuccess()) throw FeedHttpException(response.status.value, path)
        return json.parseToJsonElement(response.bodyAsText())
    }

    suspend fun quotes(): FeedQuotes {
        val root = fetch("quotes.json").jsonObject
        val prices = root["q"]?.jsonObject.orEmpty().mapNotNull { (symbol, value) ->
            val a = value.jsonArray
            val price = a.getOrNull(0).num() ?: return@mapNotNull null
            symbol to FeedPrice(price, a.getOrNull(1).num() ?: price, a.getOrNull(2).num() ?: price)
        }.toMap()
        return FeedQuotes(meta(root), prices)
    }

    suspend fun bars(symbol: String): FeedBars {
        val root = fetch("bars/${fileName(symbol)}.json").jsonObject
        return FeedBars(points(root["day"]), points(root["month"]))
    }

    suspend fun aiLeague(league: Tier): FeedAiLeague {
        val root = fetch("ai/${league.name}.json").jsonObject
        val traders = root["traders"]?.jsonArray.orEmpty().map { element ->
            val t = element.jsonObject
            val base = t["base"]?.jsonObject
            FeedAiTrader(
                id = t.str("id"),
                name = t.str("name"),
                handle = t.str("handle"),
                emoji = t.str("emoji"),
                shape = t["shape"].num()?.toInt() ?: 0,
                hue = t["hue"].num()?.toFloat() ?: 0f,
                bio = t.str("bio"),
                appetite = t.str("appetite"),
                baseAt = base?.get("at").num()?.toLong() ?: 0L,
                baseCash = base?.get("cash").num() ?: 10_000.0,
                basePositions = base?.get("positions")?.jsonArray.orEmpty().map { p ->
                    val a = p.jsonArray
                    Triple(a[0].jsonPrimitive.content, a[1].num()!!.toInt(), a[2].num()!!)
                },
                trades = t["trades"]?.jsonArray.orEmpty().map { tr ->
                    val a = tr.jsonArray
                    FeedAiTrade(
                        id = a[0].jsonPrimitive.content,
                        timestamp = a[1].num()!!.toLong(),
                        symbol = a[2].jsonPrimitive.content,
                        buy = a[3].jsonPrimitive.content == "BUY",
                        quantity = a[4].num()!!.toInt(),
                        price = a[5].num()!!,
                    )
                },
                equity = points(t["equity"]),
            )
        }
        return FeedAiLeague(meta(root), traders)
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true }

        /** Matches the job's file naming: `BRK.B` -> `BRK-B`. */
        fun fileName(symbol: String) = symbol.replace('/', '-').replace('.', '-')

        private fun meta(root: JsonObject) = FeedMeta(
            asOf = root["asOf"].num()?.toLong() ?: 0L,
            windowStart = root["windowStart"].num()?.toLong() ?: 0L,
            windowEnd = root["windowEnd"].num()?.toLong() ?: 0L,
            marketOpen = (root["marketOpen"] as? JsonPrimitive)?.booleanOrNull ?: false,
            feed = (root["feed"] as? JsonPrimitive)?.content.orEmpty(),
        )

        private fun points(element: JsonElement?): List<Pair<Long, Double>> =
            (element as? JsonArray).orEmpty().mapNotNull { p ->
                val a = p as? JsonArray ?: return@mapNotNull null
                val t = a.getOrNull(0).num()?.toLong() ?: return@mapNotNull null
                val v = a.getOrNull(1).num() ?: return@mapNotNull null
                t to v
            }

        private fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.longOrNull?.toDouble() }

        private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
    }
}
