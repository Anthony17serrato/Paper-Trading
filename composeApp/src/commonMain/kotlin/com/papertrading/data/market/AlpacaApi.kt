package com.papertrading.data.market

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Alpaca API key pair. Free keys from alpaca.markets include real-time IEX market data. */
data class AlpacaCredentials(val keyId: String, val secret: String)

class AlpacaException(message: String, val unauthorized: Boolean = false) : Exception(message)

@Serializable
data class AlpacaTrade(val t: String = "", val p: Double)

@Serializable
data class AlpacaBar(
    val t: String,
    val o: Double,
    val h: Double,
    val l: Double,
    val c: Double,
    val v: Double = 0.0,
)

@Serializable
data class AlpacaSnapshot(
    val latestTrade: AlpacaTrade? = null,
    val minuteBar: AlpacaBar? = null,
    val dailyBar: AlpacaBar? = null,
    val prevDailyBar: AlpacaBar? = null,
) {
    /** Best available last price. */
    val price: Double? get() = latestTrade?.p ?: minuteBar?.c ?: dailyBar?.c
}

@Serializable
data class AlpacaAsset(
    val symbol: String,
    val name: String = "",
    val exchange: String = "",
    val status: String = "",
    val tradable: Boolean = false,
)

@Serializable
private data class BarsPage(
    val bars: Map<String, List<AlpacaBar>>? = null,
    @SerialName("next_page_token") val nextPageToken: String? = null,
)

@Serializable
data class AlpacaClock(@SerialName("is_open") val isOpen: Boolean)

/**
 * Minimal client for Alpaca's market data (v2) and the asset/clock endpoints of its paper trading
 * API. Uses the free IEX feed.
 */
class AlpacaApi(
    private val client: HttpClient,
    private val credentials: AlpacaCredentials,
    private val dataBaseUrl: String = "https://data.alpaca.markets",
    private val tradingBaseUrl: String = "https://paper-api.alpaca.markets",
) {
    suspend fun snapshots(symbols: List<String>): Map<String, AlpacaSnapshot> {
        if (symbols.isEmpty()) return emptyMap()
        val result = HashMap<String, AlpacaSnapshot>()
        for (chunk in symbols.chunked(MAX_SYMBOLS_PER_REQUEST)) {
            val body = get("$dataBaseUrl/v2/stocks/snapshots", "symbols" to chunk.joinToString(","), "feed" to FEED)
            val root = json.parseToJsonElement(body).jsonObject
            // The endpoint returns {SYMBOL: snapshot}; tolerate a {"snapshots": {...}} wrapper too.
            val map = (root["snapshots"] as? JsonObject) ?: root
            map.forEach { (symbol, element) ->
                if (element is JsonObject) result[symbol] = json.decodeFromJsonElement(AlpacaSnapshot.serializer(), element)
            }
        }
        return result
    }

    /** Historical bars for many symbols, following pagination. [start] is RFC 3339. */
    suspend fun bars(symbols: List<String>, timeframe: String, start: String): Map<String, List<AlpacaBar>> {
        val result = HashMap<String, MutableList<AlpacaBar>>()
        for (chunk in symbols.chunked(MAX_SYMBOLS_PER_REQUEST)) {
            var pageToken: String? = null
            var pages = 0
            do {
                val params = mutableListOf(
                    "symbols" to chunk.joinToString(","),
                    "timeframe" to timeframe,
                    "start" to start,
                    "limit" to "10000",
                    "feed" to FEED,
                    "adjustment" to "split",
                )
                pageToken?.let { params += "page_token" to it }
                val page = json.decodeFromString(BarsPage.serializer(), get("$dataBaseUrl/v2/stocks/bars", *params.toTypedArray()))
                page.bars?.forEach { (symbol, bars) -> result.getOrPut(symbol) { mutableListOf() } += bars }
                pageToken = page.nextPageToken
                pages++
            } while (pageToken != null && pages < MAX_PAGES)
        }
        return result
    }

    /** Every active, tradable US equity (used for search). Large; fetch once and cache. */
    suspend fun assets(): List<AlpacaAsset> =
        json.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(AlpacaAsset.serializer()),
            get("$tradingBaseUrl/v2/assets", "status" to "active", "asset_class" to "us_equity"),
        ).filter { it.tradable && it.status == "active" }

    suspend fun clock(): AlpacaClock = json.decodeFromString(AlpacaClock.serializer(), get("$tradingBaseUrl/v2/clock"))

    private suspend fun get(url: String, vararg params: Pair<String, String>): String {
        val response = client.get(url) {
            header("APCA-API-KEY-ID", credentials.keyId)
            header("APCA-API-SECRET-KEY", credentials.secret)
            params.forEach { (k, v) -> parameter(k, v) }
        }
        val body = response.bodyAsText()
        if (response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden) {
            throw AlpacaException("Alpaca rejected these API keys.", unauthorized = true)
        }
        if (!response.status.isSuccess()) {
            throw AlpacaException("Alpaca error ${response.status.value}: ${body.take(120)}")
        }
        return body
    }

    companion object {
        private const val FEED = "iex"
        private const val MAX_SYMBOLS_PER_REQUEST = 100
        private const val MAX_PAGES = 20
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}
