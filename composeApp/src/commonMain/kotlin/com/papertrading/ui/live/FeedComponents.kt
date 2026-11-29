package com.papertrading.ui.live

import com.papertrading.ui.components.AiBadge
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.papertrading.data.FeedItem
import com.papertrading.domain.Progression
import com.papertrading.domain.Account
import com.papertrading.data.StockCatalog
import com.papertrading.data.market.SymbolDirectory
import com.papertrading.domain.TradeSide
import com.papertrading.ui.components.TraderAvatar
import com.papertrading.ui.theme.AppTheme
import com.papertrading.ui.theme.color
import com.papertrading.ui.theme.containerColor
import com.papertrading.util.formatAge
import com.papertrading.util.formatMoney
import com.papertrading.util.formatPercent
import com.papertrading.util.nowMillis
import kotlinx.coroutines.delay

/** Wall-clock time that ticks every second, for live "3s ago" labels. */
@Composable
fun rememberNow(): State<Long> = produceState(nowMillis()) {
    while (true) {
        delay(1_000)
        value = nowMillis()
    }
}

/** How long a fresh trade stays highlighted in the feed. */
private const val FRESH_MILLIS = 3_000L

/**
 * One ranked trade: the trader's avatar with their league rank, what they did, the realised result
 * for exits, and a Copy action that opens the order ticket pre-filled with the same trade.
 */
@Composable
fun FeedRow(
    item: FeedItem,
    now: Long,
    onClick: () -> Unit,
    copy: CopyState,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val market = AppTheme.marketColors
    val dark = AppTheme.isDark
    val trade = item.trade
    val buy = trade.side == TradeSide.BUY
    val fresh = now - trade.timestamp < FRESH_MILLIS
    val background by animateColorAsState(
        when {
            fresh -> MaterialTheme.colorScheme.tertiaryContainer
            item.isCurrentUser -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            else -> Color.Transparent
        },
        MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "fresh",
    )

    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(MaterialTheme.shapes.large)
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            TraderAvatar(item.profile.avatar, size = 46.dp)
            Surface(
                shape = CircleShape,
                color = item.tier.containerColor(dark),
                contentColor = item.tier.color(dark),
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 4.dp),
            ) {
                Text(
                    "#${item.rank}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (item.isCurrentUser) "You" else item.profile.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.profile.isAi) {
                    Spacer(Modifier.width(6.dp))
                    AiBadge()
                }
            }
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (buy) market.gain else market.loss, fontWeight = FontWeight.Bold)) {
                        append(if (buy) "Bought " else "Sold ")
                    }
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append("${trade.quantity} ${trade.symbol}")
                    }
                    append(" @ ${trade.price.formatMoney()}")
                },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = if (buy) {
                if (trade.portfolioValue > 0) "${(trade.notional / trade.portfolioValue).formatPercent(0, showSign = false)} of portfolio" else null
            } else {
                trade.tradeReturn?.let { "${trade.realizedPnl.formatMoney(showSign = true)} (${it.formatPercent()})" }
            }
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (buy) MaterialTheme.colorScheme.onSurfaceVariant else market.forChange(trade.realizedPnl),
                    fontWeight = if (buy) FontWeight.Normal else FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                formatAge(trade.timestamp, now),
                style = MaterialTheme.typography.labelMedium,
                color = if (fresh) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (fresh) FontWeight.Bold else FontWeight.Normal,
            )
            if (copy != CopyState.Hidden) {
                Spacer(Modifier.height(4.dp))
                val blocked = copy as? CopyState.Blocked
                FilledTonalButton(
                    onClick = onCopy,
                    enabled = blocked == null,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(
                        if (blocked?.locked == true) Icons.Rounded.Lock else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(blocked?.reason ?: "Copy", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

/** Whether the user can mirror a trade, and if not, why (shown on a disabled Copy button). */
sealed interface CopyState {
    data object Hidden : CopyState
    data object Allowed : CopyState
    /** [reason] is short: a league name for locked stocks, or "Not held" / "Run over". */
    data class Blocked(val reason: String, val locked: Boolean) : CopyState
}

/**
 * Buys need the stock unlocked in the player's league and an active run; sells need a position in
 * the symbol. Your own trades show no Copy button.
 */
fun copyState(item: FeedItem, account: Account): CopyState {
    if (item.isCurrentUser) return CopyState.Hidden
    return when (item.trade.side) {
        TradeSide.BUY -> {
            val stock = StockCatalog.bySymbol[item.trade.symbol] ?: SymbolDirectory.bySymbol[item.trade.symbol]?.toStock()
            when {
                account.busted -> CopyState.Blocked("Run over", locked = false)
                stock == null -> CopyState.Allowed
                !Progression.isUnlocked(stock, Progression.power(account)) ->
                    CopyState.Blocked(Progression.unlockTier(stock).label, locked = true)
                else -> CopyState.Allowed
            }
        }
        TradeSide.SELL -> if (account.position(item.trade.symbol) != null) CopyState.Allowed else CopyState.Blocked("Not held", locked = false)
    }
}
