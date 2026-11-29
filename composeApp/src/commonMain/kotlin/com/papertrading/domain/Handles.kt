package com.papertrading.domain

/**
 * Handle rules. A handle is unique across every player (real and AI): 3–20 lowercase letters,
 * numbers or underscores. When one is taken, the next closest free one adds the lowest number:
 * `alex` → `alex2` → `alex3`…
 */
object Handles {
    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 20
    private val Pattern = Regex("^[a-z0-9_]{$MIN_LENGTH,$MAX_LENGTH}$")

    fun isValid(handle: String): Boolean = Pattern.matches(handle)

    /** What a typed handle becomes: lowercase, allowed characters only, at most [MAX_LENGTH]. */
    fun clean(input: String): String =
        input.trim().removePrefix("@").lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }.take(MAX_LENGTH)

    /** The handle suggested for a display name: "Alex Kim" → "alexkim". */
    fun fromName(name: String): String = name.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(MAX_LENGTH)

    /** [base] if it's valid and free, else the closest free variant (lowest number added). Empty for an empty base. */
    fun nextAvailable(base: String, taken: Set<String>): String {
        val stem = clean(base)
        if (stem.isEmpty()) return ""
        if (isValid(stem) && stem !in taken) return stem
        var n = 2
        while (true) {
            val suffix = n.toString()
            val candidate = stem.take(MAX_LENGTH - suffix.length) + suffix
            if (isValid(candidate) && candidate !in taken) return candidate
            n++
        }
    }

    /** The part of [handle] other variants share, for looking up which are taken: "alex12" → "alex". */
    fun stem(handle: String): String = clean(handle).trimEnd { it in '0'..'9' }.ifEmpty { clean(handle) }
}
