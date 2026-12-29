package io.github.excusemi.dungeonchess

import android.content.Context

/** Which openings a player met in his games. */
object OpeningsMet {
    private fun sp(c: Context) = c.getSharedPreferences("openings", Context.MODE_PRIVATE)
    fun of(c: Context, who: String): Set<String> = sp(c).getStringSet("met_$who", emptySet()) ?: emptySet()
    /** True: for the first time. */
    fun add(c: Context, who: String, family: String): Boolean { val was = of(c, who); if (family in was) return false; sp(c).edit().putStringSet("met_$who", was + family).apply(); return true }
}
