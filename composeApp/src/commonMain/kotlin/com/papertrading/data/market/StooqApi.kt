package com.papertrading.data.market

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlin.time.Instant

class StooqException(message: String) : Exception(message)

/** A delayed quote: last price and when it traded (ISO date `yyyy-MM-dd`). */
data class StooqQuote(val symbol: String, val date: String, val open: Double?, val close: Double)

/** A daily bar close. */
data class StooqDailyClose(val date: String, val close: Double)

/**
 * Free, keyless delayed prices (about 15 minutes) for US stocks from stooq.com, via its CSV
 * endpoints. Unofficial and best-effort: callers must tolerate failures (rate limits, format
 * changes) and fall back to simulated prices.
 */
class StooqApi(
    private val client: HttpClient,
    private val baseUrl: String = "https://stooq.com",
) {
    suspend fun quote(symbol: String): StooqQuote {
        val csv = get("$baseUrl/q/l/", "s" to stooqSymbol(symbol), "f" to "sd2t2ohlcv", "h" to "", "e" to "csv")
        val row = rows(csv).firstOrNull() ?: throw StooqException("No quote for $symbol")
        // Symbol,Date,Time,Open,High,Low,Close,Volume ("N/D" when unknown)
        val close = row.getOrNull(6)?.toDoubleOrNull()?.takeIf { it > 0 } ?: throw StooqException("No price for $symbol")
        return StooqQuote(symbol, row.getOrNull(1).orEmpty(), row.getOrNull(3)?.toDoubleOrNull(), close)
    }

    /** Daily closes between two epoch-millis instants (inclusive), oldest first. */
    suspend fun dailyCloses(symbol: String, fromMillis: Long, toMillis: Long): List<StooqDailyClose> {
        val csv = get(
            "$baseUrl/q/d/l/",
            "s" to stooqSymbol(symbol),
            "i" to "d",
            "d1" to compactDate(fromMillis),
            "d2" to compactDate(toMillis),
        )
        // Date,Open,High,Low,Close,Volume
        return rows(csv).mapNotNull { row ->
            val close = row.getOrNull(4)?.toDoubleOrNull() ?: return@mapNotNull null
            StooqDailyClose(row[0], close)
        }
    }

    private suspend fun get(url: String, vararg params: Pair<String, String>): String {
        val response = client.get(url) { params.forEach { (k, v) -> parameter(k, v) } }
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) throw StooqException("Stooq error ${response.status.value}")
        // Errors (limits, unknown symbol, access changes) come back as plain text, not CSV.
        if (!body.trimStart().startsWith("Symbol") && !body.trimStart().startsWith("Date")) {
            throw StooqException("Unexpected response: ${body.take(80).trim()}")
        }
        return body
    }

    private fun rows(csv: String): List<List<String>> =
        csv.lineSequence().drop(1).map { it.trim() }.filter { it.isNotEmpty() }.map { it.split(',') }.toList()

    companion object {
        /** `BRK.B` → `brk-b.us` */
        fun stooqSymbol(symbol: String): String = symbol.lowercase().replace('.', '-') + ".us"

        fun compactDate(epochMillis: Long): String =
            Instant.fromEpochMilliseconds(epochMillis).toString().take(10).replace("-", "")
    }
}
