package io.github.excusemi.dungeonchess.fx.table

/**
 * Your cards on the table of a phone, in the column beside the board (mockup pixels). The first lies in full; each of the others is tucked under
 * the one above it, so far that its name and its turns stay in sight. Five at once is the most there is ([io.github.excusemi.dungeonchess.DungeonGame.lying]).
 */
object LyingStack {
    /** The middle of a card, its width and its height on the wood. */
    data class Lies(val x: Float, val y: Float, val w: Float, val h: Float) { val bottom get() = y + h / 2 }
    /** The part of a card's width its name may take, and its middle: right of it lies the number. */
    const val ROOM = 0.68f; const val MID = 0.42f
    /** How far the middle of the number lies within the edge of a card [w] wide: less, or outside it, where it would touch the name. */
    fun inset(w: Float, n: Int) = minOf(4f, w * (1 - MID - ROOM / 2 - 0.01f) - badge(n))
    /** The height of a lying card by its width ([LyingRow]). */
    const val TALL = 1.35f
    fun badge(n: Int) = if (n > 3) 18f else TurnBadge.R
    /** What must stay in sight of a card with its name in [lines]: the name from its upper edge, and the whole number. */
    fun strip(h: Float, lines: Int, n: Int) = maxOf(2 * badge(n) + 3, h * (if (lines > 1) 0.27f else 0.19f))

    /** The places in a column [wide] x [high]; the cards are [most] wide at most, [lines] says in how many lines each name stands. */
    fun of(wide: Float, high: Float, most: Float, lines: List<Int>): List<Lies> {
        if (lines.isEmpty()) return emptyList()
        val n = lines.size; var w = minOf(most, wide - badge(n) + 2)
        fun all(w: Float) = w * TALL + lines.drop(1).sumOf { strip(w * TALL, it, n).toDouble() }.toFloat()
        while (w > 40f && all(w) > high - 8) w -= 1f
        val out = badge(n) - inset(w, n); val h = w * TALL; var bottom = 6f
        return lines.mapIndexed { i, l -> bottom += if (i == 0) h else strip(h, l, n); Lies((wide - out) / 2, bottom - h / 2, w, h) }
    }
}
