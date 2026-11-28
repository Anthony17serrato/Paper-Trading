package com.papertrading.data.market

/** A search hit: a tradable symbol, and whether it's already in the app's market. */
data class SymbolMatch(val symbol: String, val name: String, val tracked: Boolean)

/** Ranks symbols for a free-text query, so "nvidia", "NVDA" and "nvd" all find NVIDIA. */
object SymbolSearch {

    fun rank(query: String, candidates: List<SymbolMatch>, limit: Int = 25): List<SymbolMatch> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return candidates
            .mapNotNull { c -> score(q, c)?.let { it to c } }
            .sortedWith(compareBy<Pair<Int, SymbolMatch>> { it.first }.thenBy { !it.second.tracked }.thenBy { it.second.symbol.length })
            .distinctBy { it.second.symbol }
            .take(limit)
            .map { it.second }
    }

    /** Lower is better; `null` means no match. */
    private fun score(q: String, c: SymbolMatch): Int? {
        val symbol = c.symbol.lowercase()
        val name = c.name.lowercase()
        return when {
            symbol == q -> 0
            symbol.startsWith(q) -> 1
            name.startsWith(q) -> 2
            name.split(' ', '-', '.', ',', '&').any { it.startsWith(q) } -> 3
            name.contains(q) -> 4
            q.length >= 3 && symbol.contains(q) -> 5
            else -> null
        }
    }
}
