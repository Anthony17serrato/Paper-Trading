package com.papertrading.data

/**
 * Rules for the AI profiles that pre-seed the league.
 *
 * AI traders exist so the league feels alive before real users arrive. Once enough real users have
 * finished placement, the top of the table belongs to people: any AI ranked above a placed real user
 * is permanently retired. AI ranked below every placed real user stays as backfill.
 */
object LeaguePolicy {
    /** Retirement starts once at least this many real users have finished placement. */
    const val MIN_PLACED_HUMANS = 10

    /**
     * IDs of AI profiles to retire, given the current ranked league (best first).
     * Real users still in placement don't count, so an inactive sign-up can't purge the league.
     */
    fun aiToRetire(ranked: List<LeaderboardEntry>, minPlacedHumans: Int = MIN_PLACED_HUMANS): Set<String> {
        val placedHumans = ranked.filter { !it.profile.isAi && !it.score.isProvisional }
        if (placedHumans.size < minPlacedHumans) return emptySet()
        val lowestHumanRank = placedHumans.maxOf { it.rank }
        return ranked.filter { it.profile.isAi && it.rank < lowestHumanRank }.map { it.profile.id }.toSet()
    }
}
