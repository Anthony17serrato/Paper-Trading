package com.papertrading.data.market

/** A search hit: a tradable symbol, and whether it's already in the app's market. */
data class SymbolMatch(val symbol: String, val name: String, val tracked: Boolean)

/**
 * Ranks symbols for a free-text query, so "nvidia", "NVDA" and "nvd" all find NVIDIA, and
 * "Take-two", "take two" and "taketwo" all find Take-Two Interactive (punctuation and spaces are
 * ignored).
 */
object SymbolSearch {

    fun rank(query: String, candidates: List<SymbolMatch>, limit: Int = 25): List<SymbolMatch> {
        val q = query.trim().lowercase()
        val compactQ = compact(q)
        if (compactQ.isEmpty()) return emptyList()
        // Stable sort keeps the candidates' own order (e.g. market cap) within a score.
        return candidates
            .mapNotNull { c -> score(q, compactQ, c)?.let { it to c } }
            .sortedWith(compareBy<Pair<Int, SymbolMatch>> { it.first }.thenBy { !it.second.tracked })
            .distinctBy { it.second.symbol }
            .take(limit)
            .map { it.second }
    }

    private fun compact(text: String) = text.filter { it.isLetterOrDigit() }

    /** Lower is better; `null` means no match. */
    private fun score(q: String, compactQ: String, c: SymbolMatch): Int? {
        val symbol = c.symbol.lowercase()
        val compactSymbol = compact(symbol)
        val name = c.name.lowercase()
        val compactName = compact(name)
        val words = name.split(' ', '-', '.', ',', '&', '/', '(', ')').filter { it.isNotEmpty() }
        return when {
            symbol == q || compactSymbol == compactQ -> 0
            compactSymbol.startsWith(compactQ) -> 1
            compactName.startsWith(compactQ) -> 2
            words.any { it.startsWith(q) } || compactName.contains(compactQ) && compactQ.length >= 3 -> 3
            name.contains(q) -> 4
            compactQ.length >= 3 && compactSymbol.contains(compactQ) -> 5
            else -> null
        }
    }
}
