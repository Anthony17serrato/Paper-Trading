package com.papertrading.data

import com.papertrading.data.feed.AiLeague
import com.papertrading.data.remote.HandleClaim
import com.papertrading.data.remote.OnlineLeague
import com.papertrading.domain.Handles

/** Checks and reserves handles so no two players (real or AI) share one. */
interface HandleRegistry {
    /** Handles already in use that start with [prefix], or null when it couldn't be checked. */
    suspend fun takenStartingWith(prefix: String): Set<String>?

    /** Reserves [handle] for this player. Atomic on the server: of two players racing, one gets [HandleClaim.Taken]. */
    suspend fun claim(handle: String): HandleClaim
}

/** Free handles only clash with [taken] (previews and tests). */
class LocalHandles(private val taken: Set<String> = emptySet()) : HandleRegistry {
    override suspend fun takenStartingWith(prefix: String) = taken.filterTo(HashSet()) { it.startsWith(prefix) }
    override suspend fun claim(handle: String) = if (handle in taken) HandleClaim.Taken else HandleClaim.Claimed
}

/**
 * The app's registry: real players' handles are reserved in the online league (`handles/{handle}`,
 * first come first served, enforced by the database rules), and AI handles are never available.
 */
class AppHandles(private val online: OnlineLeague, private val ai: AiLeague) : HandleRegistry {
    private fun aiHandles(): Set<String> = ai.rivals.value.values.flatten().mapTo(HashSet()) { it.account.profile.handle }

    override suspend fun takenStartingWith(prefix: String): Set<String>? {
        val remote = online.handlesStartingWith(prefix) ?: return null
        return remote + aiHandles().filter { it.startsWith(prefix) }
    }

    override suspend fun claim(handle: String): HandleClaim {
        if (!Handles.isValid(handle) || handle in aiHandles()) return HandleClaim.Taken
        return online.claimHandle(handle)
    }
}
