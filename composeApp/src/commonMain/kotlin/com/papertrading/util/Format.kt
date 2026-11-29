package com.papertrading.util

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.time.Clock

fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

/** Formats a number with thousands separators and a fixed number of decimals. Locale-independent. */
fun Double.formatDecimal(decimals: Int = 2, grouping: Boolean = true): String {
    if (isNaN()) return "—"
    val factorLong = 10.0.pow(decimals).roundToLong()
    val scaled = (abs(this) * factorLong).roundToLong()
    val whole = scaled / factorLong
    val fraction = scaled % factorLong
    val wholeText = if (grouping) whole.toString().reversed().chunked(3).joinToString(",").reversed() else whole.toString()
    val sign = if (this < 0 && scaled != 0L) "-" else ""
    return if (decimals == 0) sign + wholeText else sign + wholeText + "." + fraction.toString().padStart(decimals, '0')
}

private fun signFor(value: Double, body: String, showSign: Boolean): String {
    val isZero = body.all { it == '0' || it == '.' || it == ',' }
    return when {
        value < 0 && !isZero -> "-"
        showSign && !isZero -> "+"
        else -> ""
    }
}

/** `$12,345.67`, or `+$12.00` / `-$3.50` when [showSign] is set. */
fun Double.formatMoney(decimals: Int = 2, showSign: Boolean = false): String {
    val body = abs(this).formatDecimal(decimals)
    return signFor(this, body, showSign) + "$" + body
}

/** `$1.2K`, `$3.45M` for compact displays. */
fun Double.formatCompactMoney(): String {
    val a = abs(this)
    val sign = if (this < 0) "-" else ""
    val body = when {
        a >= 1_000_000_000 -> (a / 1_000_000_000).formatDecimal(2) + "B"
        a >= 1_000_000 -> (a / 1_000_000).formatDecimal(2) + "M"
        a >= 10_000 -> (a / 1_000).formatDecimal(1) + "K"
        else -> a.formatDecimal(2)
    }
    return sign + "$" + body
}

/** Formats a fraction as a percentage: `0.0123` -> `+1.23%`. */
fun Double.formatPercent(decimals: Int = 2, showSign: Boolean = true): String {
    val body = (abs(this) * 100).formatDecimal(decimals)
    return signFor(this, body, showSign) + body + "%"
}

fun formatRelativeTime(timestamp: Long, now: Long = nowMillis()): String {
    val seconds = (now - timestamp).coerceAtLeast(0) / 1000
    return when {
        seconds < 45 -> "just now"
        seconds < 3600 -> "${(seconds / 60).coerceAtLeast(1)}m ago"
        seconds < 86_400 -> "${seconds / 3600}h ago"
        seconds < 86_400 * 30 -> "${seconds / 86_400}d ago"
        seconds < 86_400 * 365 -> "${seconds / (86_400 * 30)}mo ago"
        else -> "${seconds / (86_400 * 365)}y ago"
    }
}

/** Compact age for live feeds: `now`, `12s`, `3m`, `2h`, `4d`. */
fun formatAge(timestamp: Long, now: Long = nowMillis()): String {
    val seconds = (now - timestamp).coerceAtLeast(0) / 1000
    return when {
        seconds < 3 -> "now"
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m"
        seconds < 86_400 -> "${seconds / 3600}h"
        else -> "${seconds / 86_400}d"
    }
}

/** Time left until a deadline: `2d 5h`, `5h 12m`, `12m`, `now`. */
fun formatCountdown(millis: Long): String {
    if (millis <= 0) return "now"
    val minutes = millis / 60_000
    val days = minutes / (60 * 24)
    val hours = (minutes / 60) % 24
    val mins = minutes % 60
    return when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${mins}m"
        else -> "${mins.coerceAtLeast(1)}m"
    }
}
