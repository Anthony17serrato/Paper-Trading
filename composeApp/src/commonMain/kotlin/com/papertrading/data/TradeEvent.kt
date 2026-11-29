package com.papertrading.data

import com.papertrading.domain.Trade

/** A filled trade by any league member, as it happens (or, for AI, as it's revealed). */
data class TradeEvent(
    val traderId: String,
    val trade: Trade,
    /** When the trade reached the app. AI trades are revealed ~15 minutes after they happened, in step with the delayed prices. */
    val shownAt: Long = trade.timestamp,
)
