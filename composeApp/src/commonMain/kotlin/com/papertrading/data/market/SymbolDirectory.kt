package com.papertrading.data.market

import com.papertrading.domain.Sector
import com.papertrading.domain.Stock

/** A listed US stock from the bundled directory. */
data class DirectoryEntry(
    val symbol: String,
    val name: String,
    val sector: Sector,
    /** Last price when the directory was generated; seeds simulated prices before live data loads. */
    val referencePrice: Double,
    val marketCapMillions: Long,
) {
    /** Volatility estimate by size, until real daily closes are available. Drives tier unlocks. */
    val estimatedVolatility: Double
        get() = when {
            marketCapMillions >= 200_000 -> 0.30
            marketCapMillions >= 10_000 -> 0.35
            marketCapMillions >= 2_000 -> 0.45
            else -> 0.60
        }

    fun toStock(): Stock = Stock(symbol, name, sector, referencePrice, estimatedVolatility, 0.06)
}

/**
 * Every NYSE/Nasdaq/AMEX common stock (≈4,400), bundled so search finds any company instantly and
 * offline, whatever the market data source. Regenerate with `tools/generate_symbol_directory.py`.
 */
object SymbolDirectory {
    val entries: List<DirectoryEntry> by lazy {
        SYMBOL_DIRECTORY_CHUNKS.asSequence()
            .flatMap { it.lineSequence() }
            .mapNotNull { line ->
                val parts = line.split('|')
                if (parts.size < 5) return@mapNotNull null
                DirectoryEntry(
                    symbol = parts[0],
                    name = parts[1],
                    sector = when (parts[2]) {
                        "T" -> Sector.TECH
                        "H" -> Sector.HEALTH
                        "E" -> Sector.ENERGY
                        "F" -> Sector.FINANCE
                        "C" -> Sector.CONSUMER
                        "I" -> Sector.INDUSTRIAL
                        else -> Sector.OTHER
                    },
                    referencePrice = parts[3].toDoubleOrNull() ?: return@mapNotNull null,
                    marketCapMillions = parts[4].toLongOrNull() ?: 0,
                )
            }
            .toList()
    }

    val bySymbol: Map<String, DirectoryEntry> by lazy { entries.associateBy { it.symbol } }

    /** Candidates for [SymbolSearch], larger companies first so ties favour well-known names. */
    val matches: List<SymbolMatch> by lazy {
        entries.sortedByDescending { it.marketCapMillions }.map { SymbolMatch(it.symbol, it.name, tracked = false) }
    }
}
