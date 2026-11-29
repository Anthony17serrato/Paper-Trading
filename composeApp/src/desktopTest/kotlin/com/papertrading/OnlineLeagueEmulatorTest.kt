package com.papertrading

import com.papertrading.data.remote.FirebaseConfig
import com.papertrading.data.remote.FirebaseSession
import com.papertrading.data.remote.OnlineLeague
import com.papertrading.data.remote.OnlineStatus
import com.papertrading.data.remote.RemotePlayer
import com.papertrading.data.remote.RemoteTrade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
 *     firebase emulators:exec --project demo-paper-league \
 *       "FIREBASE_EMULATOR_HOST=127.0.0.1 ./gradlew :composeApp:desktopTest --tests '*Emulator*'"
 */
class OnlineLeagueEmulatorTest {
    private val host: String? = System.getenv("FIREBASE_EMULATOR_HOST")

    private fun card(name: String, handle: String, rating: Int, trades: List<RemoteTrade> = emptyList()) = RemotePlayer(
        displayName = name, handle = handle, emoji = "🦊", rating = rating, tier = "SILVER",
        closedTrades = 12, totalReturn = 0.042, equity = 10_420.0, updatedAt = System.currentTimeMillis(), trades = trades,
    )

    @Test
    fun twoDevicesShareTheLeagueAndRulesHold() = runBlocking {
        val emulator = host ?: return@runBlocking // Skipped without emulators.
        println("Running against Firebase emulators at $emulator")
        val config = FirebaseConfig(apiKey = "demo-key", databaseUrl = "", emulatorHost = emulator)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var aliceSession: FirebaseSession? = null
            val alice = OnlineLeague(config, scope, { aliceSession }, { aliceSession = it })
            val bob = OnlineLeague(config, scope, { null }, {})

            val bobSees = CopyOnWriteArrayList<Pair<String, RemoteTrade>>()
            scope.launch { bob.newTrades.collect { bobSees += it } }
            bob.start()
            withTimeout(20_000) { bob.status.first { it is OnlineStatus.Online } }

            val trade = RemoteTrade("t1", "NVDA", "BUY", 3, 140.5, System.currentTimeMillis(), pv = 10_000.0)
            alice.publish(card("Alice Doe", "alice", 612, listOf(trade)))
            val aliceUid = assertNotNull(aliceSession).uid

            // Bob's single stream delivers Alice's card and her new trade in real time.
            val players = withTimeout(20_000) { bob.players.first { aliceUid in it } }
            assertEquals(612, players.getValue(aliceUid).rating)
            withTimeout(20_000) { while (bobSees.none { it.first == aliceUid && it.second.id == "t1" }) kotlinx.coroutines.delay(100) }

            // Updates propagate.
            alice.publish(card("Alice Doe", "alice", 655, listOf(trade)))
            withTimeout(20_000) { bob.players.first { it[aliceUid]?.rating == 655 } }

            // Security rules: out-of-range values are rejected.
            val rejected = runCatching { alice.publish(card("Alice Doe", "alice", 5_000)) }
            assertTrue(rejected.isFailure, "rating above 1000 must be rejected")
            val badHandle = runCatching { alice.publish(card("Alice Doe", "Not A Handle!", 600)) }
            assertTrue(badHandle.isFailure, "invalid handle must be rejected")

            // A restarted device keeps its identity via the stored session.
            val aliceAgain = OnlineLeague(config, scope, { aliceSession }, { aliceSession = it })
            aliceAgain.publish(card("Alice Doe", "alice", 700))
            assertEquals(aliceUid, assertNotNull(aliceSession).uid)
            withTimeout(20_000) { bob.players.first { it[aliceUid]?.rating == 700 } }

            // Deleting the profile removes the card.
            aliceAgain.remove()
            withTimeout(20_000) { bob.players.first { aliceUid !in it } }
        } finally {
            scope.cancel()
        }
    }
}
