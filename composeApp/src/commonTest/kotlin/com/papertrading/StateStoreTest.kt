package com.papertrading

import com.papertrading.data.AppSettings
import com.papertrading.data.PersistedState
import com.papertrading.data.StateStore
import com.papertrading.data.ThemeMode
import com.papertrading.domain.Account
import com.papertrading.domain.Avatar
import com.papertrading.domain.EquityPoint
import com.papertrading.domain.Position
import com.papertrading.domain.RiskAppetite
import com.papertrading.domain.Trade
import com.papertrading.domain.TradeSide
import com.papertrading.domain.TraderProfile
import kotlinx.io.files.Path
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StateStoreTest {

    private fun tempDir() = Path(SystemTemporaryDirectory, "paper-trading-test-" + Random.nextLong().toULong()).toString()

    @Test
    fun loadReturnsNullWhenNothingSaved() {
        assertNull(StateStore(tempDir()).load())
    }

    @Test
    fun roundTripsFullState() {
        val store = StateStore(tempDir())
        val state = PersistedState(
            account = Account(
                profile = TraderProfile("u1", "Ada Trader", "ada", Avatar("🦊", 3, 120f), "Buy low", RiskAppetite.AGGRESSIVE, 42),
                startingBalance = 50_000.0,
                cash = 40_000.0,
                positions = listOf(Position("NOVA", 10, 100.0)),
                trades = listOf(Trade("t1", "NOVA", TradeSide.BUY, 10, 100.0, 43, portfolioValue = 50_000.0)),
                equityHistory = listOf(EquityPoint(42, 50_000.0), EquityPoint(44, 50_100.0)),
            ),
            settings = AppSettings(dynamicColor = true, themeMode = ThemeMode.DARK),
        )
        store.save(state)
        assertEquals(state, store.load())

        // Overwrites atomically.
        val updated = state.copy(account = null)
        store.save(updated)
        assertEquals(updated, store.load())
    }
}
