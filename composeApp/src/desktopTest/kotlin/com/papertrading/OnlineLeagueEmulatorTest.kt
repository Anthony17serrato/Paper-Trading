package com.papertrading

import com.papertrading.data.remote.FirebaseConfig
import com.papertrading.data.remote.HandleClaim
import com.papertrading.data.remote.FirebaseSession
import com.papertrading.data.remote.OnlineLeague
import com.papertrading.data.remote.OnlineStatus
import com.papertrading.data.remote.RemotePlayer
import com.papertrading.data.remote.RemoteTrade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * End-to-end test against the Firebase Auth + Realtime Database emulators with the real security
 * rules. Runs only when FIREBASE_EMULATOR_HOST is set, e.g.:
 *
 *     firebase emulators:exec --project demo-paper-league --only auth,database \
 *       "FIREBASE_EMULATOR_HOST=127.0.0.1 ./gradlew --no-daemon :composeApp:desktopTest --tests '*Emulator*'"
 */
class OnlineLeagueEmulatorTest {
    private val host: String? = System.getenv("FIREBASE_EMULATOR_HOST")
    private val week = 2_900L

    private fun card(name: String, handle: String, rating: Int, league: String = "SILVER", weeklyScore: Int = 500, trades: List<RemoteTrade> = emptyList()) =
        RemotePlayer(
            displayName = name, handle = handle, emoji = "🦊", rating = rating, tier = league, week = week,
            weeklyScore = weeklyScore, weeklyClosed = 4, closedTrades = 12, totalReturn = 0.042, equity = 10_420.0,
            updatedAt = System.currentTimeMillis(), joinedAt = 1, trades = trades,
        )

    @Test
    fun twoDevicesShareTheLeagueAndRulesHold() = runBlocking {
        val emulator = host ?: return@runBlocking // Skipped without emulators.
        println("Running against Firebase emulators at $emulator")
        val config = FirebaseConfig(apiKey = "demo-key", databaseUrl = "", emulatorHost = emulator)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var aliceSession: FirebaseSession? = null
            val alice = OnlineLeague(config, scope, { aliceSession }, { aliceSession = it }, pollMillis = 300)
            val bob = OnlineLeague(config, scope, { null }, {}, pollMillis = 300)

            val bobSees = CopyOnWriteArrayList<Pair<String, RemoteTrade>>()
            scope.launch { bob.newTrades.collect { bobSees += it } }
            bob.start()
            bob.watchLeague(week, "SILVER")
            withTimeout(20_000) { bob.status.first { it is OnlineStatus.Online } }

            val trade = RemoteTrade("t1", "NVDA", "BUY", 3, 140.5, System.currentTimeMillis(), pv = 10_000.0)
            // Handles are unique: Alice reserves "alice" first; Bob can't take it or publish with it.
            assertTrue(runCatching { alice.publish(card("Alice Doe", "alice", 612)) }.isFailure, "a card needs a handle you hold")
            assertEquals(HandleClaim.Claimed, alice.claimHandle("alice"))
            assertEquals(HandleClaim.Claimed, alice.claimHandle("alice"), "claiming your own handle again is fine")
            assertEquals(HandleClaim.Taken, bob.claimHandle("alice"))
            assertEquals(setOf("alice"), bob.handlesStartingWith("ali"))
            assertTrue(runCatching { bob.publish(card("Bob", "alice", 400)) }.isFailure, "can't publish with someone else's handle")
            alice.publish(card("Alice Doe", "alice", 612, trades = listOf(trade)))
            val aliceUid = assertNotNull(aliceSession).uid

            // Bob's single league-week stream delivers Alice's card and her new trade in real time.
            val players = withTimeout(20_000) { bob.leaguePlayers.first { aliceUid in it } }
            assertEquals(500, players.getValue(aliceUid).weeklyScore)
            withTimeout(20_000) { while (bobSees.none { it.first == aliceUid && it.second.id == "t1" }) delay(100) }

            // Weekly score updates propagate; the all-time board sees her career rating.
            alice.publish(card("Alice Doe", "alice", 655, weeklyScore = 580, trades = listOf(trade)))
            withTimeout(20_000) { bob.leaguePlayers.first { it[aliceUid]?.weeklyScore == 580 } }
            bob.refreshAllTime()
            assertEquals(655, bob.allTimePlayers.value[aliceUid]?.rating)

            // Browsing: Alice moved up to Gold is readable with a one-off fetch.
            alice.publish(card("Alice Doe", "alice", 700, league = "GOLD"))
            assertEquals(700, bob.fetchLeague(week, "GOLD")[aliceUid]?.rating)

            // Security rules: out-of-range values and malformed handles are rejected.
            assertTrue(runCatching { alice.publish(card("Alice Doe", "alice", 5_000)) }.isFailure, "rating above 1000 must be rejected")
            assertTrue(runCatching { alice.publish(card("Alice Doe", "Not A Handle!", 600)) }.isFailure, "invalid handle must be rejected")

            // A restarted device keeps its identity via the stored session.
            val aliceAgain = OnlineLeague(config, scope, { aliceSession }, { aliceSession = it }, pollMillis = 300)
            aliceAgain.publish(card("Alice Doe", "alice", 710, weeklyScore = 600))
            assertEquals(aliceUid, assertNotNull(aliceSession).uid)
            withTimeout(20_000) { bob.leaguePlayers.first { it[aliceUid]?.weeklyScore == 600 } }

            // Deleting the profile removes the cards and frees the handle.
            aliceAgain.remove(week, "SILVER", handle = "alice")
            withTimeout(20_000) { bob.leaguePlayers.first { aliceUid !in it } }
            assertEquals(HandleClaim.Claimed, bob.claimHandle("alice"))
        } finally {
            scope.cancel()
        }
    }
}
