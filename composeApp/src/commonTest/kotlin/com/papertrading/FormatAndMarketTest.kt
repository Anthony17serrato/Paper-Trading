package com.papertrading

import com.papertrading.data.StockCatalog
import com.papertrading.util.formatCompactMoney
import com.papertrading.util.formatDecimal
import com.papertrading.util.formatMoney
import com.papertrading.util.formatPercent
import com.papertrading.util.formatRelativeTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FormatAndMarketTest {

    @Test
    fun formatsMoney() {
        assertEquals("$1,234,567.89", 1_234_567.891.formatMoney())
        assertEquals("$0.00", 0.0.formatMoney(showSign = true))
        assertEquals("-$3.50", (-3.5).formatMoney())
        assertEquals("+$12.00", 12.0.formatMoney(showSign = true))
        assertEquals("$1,000", 999.6.formatMoney(decimals = 0))
        assertEquals("$0.00", (-0.001).formatMoney())
    }

    @Test
    fun formatsPercentAndDecimals() {
        assertEquals("+1.23%", 0.01234.formatPercent())
        assertEquals("-0.50%", (-0.005).formatPercent())
        assertEquals("0.00%", 0.0.formatPercent())
        assertEquals("12.3", 12.345.formatDecimal(1))
        assertEquals("1,000", 1000.0.formatDecimal(0))
        assertEquals("$12.3K", 12_345.0.formatCompactMoney())
        assertEquals("$1.50M", 1_500_000.0.formatCompactMoney())
    }

    @Test
    fun formatsRelativeTime() {
        assertEquals("just now", formatRelativeTime(0, 10_000))
        assertEquals("5m ago", formatRelativeTime(0, 5 * 60_000))
        assertEquals("2d ago", formatRelativeTime(0, 2 * 86_400_000L))
    }
}
