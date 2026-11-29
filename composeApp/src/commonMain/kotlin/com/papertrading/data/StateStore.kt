package com.papertrading.data

import com.papertrading.data.remote.FirebaseSession
import com.papertrading.domain.Account
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class AppSettings(
    /** Use wallpaper-based colours where the platform supports it (Android 12+). */
    val dynamicColor: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Alpaca market data keys. Stored only on this device. Empty = offline simulator. */
    val alpacaKeyId: String = "",
    val alpacaSecret: String = "",
    /** Extra symbols the user added through search, streamed alongside the default market. */
    val watchlist: List<WatchedSymbol> = emptyList(),
) {
    val hasMarketDataKeys: Boolean get() = alpacaKeyId.isNotBlank() && alpacaSecret.isNotBlank()
}

@Serializable
data class WatchedSymbol(val symbol: String, val name: String)

@Serializable
data class PersistedState(
    val version: Int = 1,
    val account: Account? = null,
    val settings: AppSettings = AppSettings(),
    /** AI profiles permanently removed from the league by [LeaguePolicy]. */
    val retiredAiIds: Set<String> = emptySet(),
    /** Anonymous Firebase identity for the online league. */
    val firebaseSession: FirebaseSession? = null,
)

/** Persists the whole app state as a single JSON document in the app's private storage directory. */
class StateStore(private val directory: String) {

    private val file = Path(directory, FILE_NAME)
    private val tempFile = Path(directory, "$FILE_NAME.tmp")

    fun load(): PersistedState? = runCatching {
        if (!SystemFileSystem.exists(file)) return null
        SystemFileSystem.source(file).buffered().use { source ->
            json.decodeFromString(PersistedState.serializer(), source.readString())
        }
    }.getOrNull()

    fun save(state: PersistedState) {
        runCatching {
            SystemFileSystem.createDirectories(Path(directory))
            SystemFileSystem.sink(tempFile).buffered().use { sink ->
                sink.writeString(json.encodeToString(PersistedState.serializer(), state))
            }
            SystemFileSystem.atomicMove(tempFile, file)
        }
    }

    private companion object {
        const val FILE_NAME = "paper_trading_state.json"
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
