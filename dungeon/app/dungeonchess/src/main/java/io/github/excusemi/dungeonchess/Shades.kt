package io.github.excusemi.dungeonchess

import kotlin.math.ln

/** True Colors: every legal move in one of five shades, 0 the best to 4 the worst, by the chance to win it costs against the best move. No Android in here. */
object Shades {
    val STATUS = listOf(Status.SHADE_1, Status.SHADE_2, Status.SHADE_3, Status.SHADE_4, Status.SHADE_5)
    /** From here on it is an inaccuracy, a mistake, a blunder: the borders Lichess uses. Under the first one it is as good as the best. */
    private val LOST = floatArrayOf(0.02f, 0.05f, 0.10f, 0.15f)
    /** Where the game is nearly won or lost the chance says too little: so many pawns less is no longer the best, no longer good. */
    private val PAWNS = floatArrayOf(0.35f, 0.9f)
    private fun pawns(s: Float) = s.coerceIn(0.001f, 0.999f).let { ln(it / (1 - it)) / 0.368f }

    /** [worth]: what the player may expect after each move, 0 to 1. */
    fun of(worth: Map<String, Float>): Map<String, Int> { val top = worth.values.maxOrNull() ?: return emptyMap()
        return worth.mapValues { (_, w) -> maxOf(LOST.count { top - w >= it }, PAWNS.count { pawns(top) - pawns(w) >= it }) } }

    /** Second Opinion: the same in three words. */
    fun verdict(shade: Int) = if (shade <= 1) Advice.Verdict.GOOD else if (shade == 2) Advice.Verdict.FINE else Advice.Verdict.AGAIN
}
