package com.papertrading.data

import com.papertrading.domain.Sector
import com.papertrading.domain.Stock

/**
 * The default market: well-known US stocks and ETFs. With live market data connected these are
 * streamed from the feed (and any stock can be added via search). Without it, the simulator drives
 * them from these approximate reference prices and volatilities, and the UI labels prices as
 * simulated.
 *
 * Volatility (annualised) also decides when a stock unlocks in the game; live data replaces the
 * estimate with one measured from recent daily closes.
 */
object StockCatalog {
    val stocks: List<Stock> = listOf(
        // Tech
        Stock("AAPL", "Apple", Sector.TECH, 230.0, 0.28, 0.10),
        Stock("MSFT", "Microsoft", Sector.TECH, 420.0, 0.25, 0.10),
        Stock("NVDA", "NVIDIA", Sector.TECH, 140.0, 0.50, 0.15),
        Stock("GOOGL", "Alphabet", Sector.TECH, 175.0, 0.30, 0.10),
        Stock("AMZN", "Amazon", Sector.TECH, 200.0, 0.32, 0.10),
        Stock("META", "Meta Platforms", Sector.TECH, 580.0, 0.38, 0.12),
        Stock("TSLA", "Tesla", Sector.TECH, 330.0, 0.60, 0.10),
        Stock("AMD", "Advanced Micro Devices", Sector.TECH, 140.0, 0.52, 0.12),
        Stock("AVGO", "Broadcom", Sector.TECH, 220.0, 0.45, 0.14),
        Stock("ORCL", "Oracle", Sector.TECH, 180.0, 0.35, 0.10),
        Stock("CRM", "Salesforce", Sector.TECH, 300.0, 0.33, 0.08),
        Stock("ADBE", "Adobe", Sector.TECH, 450.0, 0.33, 0.06),
        Stock("NFLX", "Netflix", Sector.TECH, 900.0, 0.38, 0.12),
        Stock("INTC", "Intel", Sector.TECH, 22.0, 0.45, 0.02),
        Stock("PLTR", "Palantir Technologies", Sector.TECH, 120.0, 0.65, 0.18),
        Stock("UBER", "Uber Technologies", Sector.TECH, 80.0, 0.40, 0.10),
        Stock("SHOP", "Shopify", Sector.TECH, 110.0, 0.55, 0.12),
        Stock("COIN", "Coinbase", Sector.FINANCE, 260.0, 0.75, 0.12),
        // Health
        Stock("LLY", "Eli Lilly", Sector.HEALTH, 800.0, 0.32, 0.12),
        Stock("UNH", "UnitedHealth Group", Sector.HEALTH, 300.0, 0.30, 0.06),
        Stock("JNJ", "Johnson & Johnson", Sector.HEALTH, 155.0, 0.17, 0.05),
        Stock("PFE", "Pfizer", Sector.HEALTH, 25.0, 0.25, 0.03),
        Stock("ABBV", "AbbVie", Sector.HEALTH, 190.0, 0.22, 0.07),
        Stock("MRNA", "Moderna", Sector.HEALTH, 30.0, 0.65, 0.02),
        // Energy & utilities
        Stock("XOM", "Exxon Mobil", Sector.ENERGY, 110.0, 0.24, 0.05),
        Stock("CVX", "Chevron", Sector.ENERGY, 150.0, 0.24, 0.05),
        Stock("NEE", "NextEra Energy", Sector.ENERGY, 70.0, 0.25, 0.06),
        Stock("ENPH", "Enphase Energy", Sector.ENERGY, 40.0, 0.70, 0.04),
        // Finance
        Stock("JPM", "JPMorgan Chase", Sector.FINANCE, 240.0, 0.22, 0.08),
        Stock("BAC", "Bank of America", Sector.FINANCE, 45.0, 0.25, 0.07),
        Stock("GS", "Goldman Sachs", Sector.FINANCE, 600.0, 0.27, 0.09),
        Stock("V", "Visa", Sector.FINANCE, 330.0, 0.18, 0.08),
        Stock("MA", "Mastercard", Sector.FINANCE, 540.0, 0.18, 0.08),
        Stock("PYPL", "PayPal", Sector.FINANCE, 75.0, 0.35, 0.05),
        Stock("BRK.B", "Berkshire Hathaway", Sector.FINANCE, 480.0, 0.15, 0.07),
        // Consumer
        Stock("WMT", "Walmart", Sector.CONSUMER, 95.0, 0.18, 0.07),
        Stock("COST", "Costco", Sector.CONSUMER, 950.0, 0.20, 0.09),
        Stock("KO", "Coca-Cola", Sector.CONSUMER, 70.0, 0.14, 0.05),
        Stock("MCD", "McDonald's", Sector.CONSUMER, 300.0, 0.16, 0.06),
        Stock("NKE", "Nike", Sector.CONSUMER, 70.0, 0.35, 0.03),
        Stock("DIS", "Walt Disney", Sector.CONSUMER, 110.0, 0.28, 0.05),
        Stock("SBUX", "Starbucks", Sector.CONSUMER, 95.0, 0.28, 0.05),
        Stock("HD", "Home Depot", Sector.CONSUMER, 380.0, 0.22, 0.06),
        // Industrials
        Stock("BA", "Boeing", Sector.INDUSTRIAL, 200.0, 0.35, 0.05),
        Stock("CAT", "Caterpillar", Sector.INDUSTRIAL, 400.0, 0.28, 0.08),
        Stock("GE", "GE Aerospace", Sector.INDUSTRIAL, 250.0, 0.30, 0.10),
        Stock("LMT", "Lockheed Martin", Sector.INDUSTRIAL, 470.0, 0.20, 0.06),
        Stock("UPS", "United Parcel Service", Sector.INDUSTRIAL, 120.0, 0.28, 0.03),
        // ETFs
        Stock("SPY", "SPDR S&P 500 ETF", Sector.FUNDS, 600.0, 0.15, 0.08),
        Stock("QQQ", "Invesco QQQ (Nasdaq-100)", Sector.FUNDS, 520.0, 0.20, 0.10),
        Stock("IWM", "iShares Russell 2000 ETF", Sector.FUNDS, 230.0, 0.22, 0.06),
        Stock("ARKK", "ARK Innovation ETF", Sector.FUNDS, 70.0, 0.55, 0.05),
    )

    val bySymbol: Map<String, Stock> = stocks.associateBy { it.symbol }
}
