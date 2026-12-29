package io.github.excusemi.dungeonchess.fx.hand

/** What changes on the table when the game says a hand is now [diff]'s target. Pure logic, see [HandView]. */
object HandSync {
    /** A card on the screen: [leaving] while it is handed over, in flight or burning; [held] under the finger. */
    class Shown(val kind: Int, val leaving: Boolean = false, val held: Boolean = false)
    /** [extra]: indices to throw out; [missing]: kinds to deal; [unsure]: a leaving card is still in the list, look again later. */
    class Diff(val extra: List<Int>, val missing: List<Int>, val unsure: Boolean)

    fun diff(shown: List<Shown>, target: List<Int>): Diff {
        val left = target.toMutableList()
        val extra = mutableListOf<Int>()
        // Cards at rest claim their place first, then the one under the finger; a leaving card never costs another its place.
        for (i in shown.indices.filter { !shown[it].leaving }.sortedBy { shown[it].held }) if (!left.remove(shown[i].kind)) extra += i
        var unsure = false
        for (s in shown) if (s.leaving && left.remove(s.kind)) unsure = true
        return Diff(extra, left, unsure)
    }
}
