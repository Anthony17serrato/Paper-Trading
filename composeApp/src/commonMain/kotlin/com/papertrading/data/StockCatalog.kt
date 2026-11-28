package com.papertrading.data

import com.papertrading.domain.Sector
import com.papertrading.domain.Stock

/**
 * Fictional listed companies. Prices are simulated, so the catalogue intentionally avoids real tickers.
 * Implement [MarketDataSource] against a real market-data provider to trade real symbols.
 */
object StockCatalog {
    val stocks: List<Stock> = listOf(
        Stock("NOVA", "Nova Robotics", Sector.TECH, 182.40, 0.42, 0.14),
        Stock("QNTM", "Quantum Forge", Sector.TECH, 96.15, 0.65, 0.18),
        Stock("ZNTH", "Zenith Cloud", Sector.TECH, 241.80, 0.34, 0.12),
        Stock("CRUX", "Crux Semiconductors", Sector.TECH, 128.55, 0.48, 0.16),
        Stock("BYTE", "Bytestream Media", Sector.TECH, 54.20, 0.38, 0.06),
        Stock("HLX", "Helix Biotech", Sector.HEALTH, 73.90, 0.58, 0.10),
        Stock("SAGE", "Sage Health", Sector.HEALTH, 142.10, 0.22, 0.07),
        Stock("CURA", "Cura Diagnostics", Sector.HEALTH, 38.75, 0.46, 0.09),
        Stock("SOLR", "Solaris Energy", Sector.ENERGY, 61.30, 0.52, 0.11),
        Stock("VOLT", "Voltline Motors", Sector.ENERGY, 215.60, 0.61, 0.15),
        Stock("TIDE", "Tidewater Power", Sector.ENERGY, 44.85, 0.27, 0.05),
        Stock("MINT", "Mintleaf Bank", Sector.FINANCE, 88.40, 0.24, 0.07),
        Stock("LDGR", "Ledger Capital", Sector.FINANCE, 156.25, 0.30, 0.08),
        Stock("PAYD", "Payday Networks", Sector.FINANCE, 67.10, 0.41, 0.10),
        Stock("FERN", "Fernwood Foods", Sector.CONSUMER, 49.95, 0.18, 0.05),
        Stock("LUME", "Lume Retail", Sector.CONSUMER, 112.30, 0.29, 0.07),
        Stock("BLOM", "Bloom Cosmetics", Sector.CONSUMER, 33.60, 0.35, 0.06),
        Stock("ORBT", "Orbital Freight", Sector.INDUSTRIAL, 198.70, 0.44, 0.12),
        Stock("IRON", "Ironclad Systems", Sector.INDUSTRIAL, 104.45, 0.26, 0.06),
        Stock("KITE", "Kite Airways", Sector.INDUSTRIAL, 27.80, 0.49, 0.04),
    )

    val bySymbol: Map<String, Stock> = stocks.associateBy { it.symbol }
}
