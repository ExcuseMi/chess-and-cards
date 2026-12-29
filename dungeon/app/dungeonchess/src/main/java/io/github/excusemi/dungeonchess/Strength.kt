package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import kotlin.math.ln
import kotlin.random.Random

/**
 * How an opponent of a level plays, so that the number is close to a real one (owner 2026-12-29). Measured with dungeon/tools/measure/strong.py against the
 * Maia bots of 2020, whose blitz ratings on Lichess come from hundreds of thousands of games with people: LEVELS.md.
 * [net]: the level asked of the network. [care]: chance, 1 as the network expects of people, more: more slips, 0: always its first choice.
 * [ahead]: in this share of the moves it also looks at the likely answers.
 */
data class Strength(val net: Int, val care: Float = 1f, val ahead: Float = 0f) {
    /** The move for [pos], of which the network says [a]. [plies]: how many were played before it. [look]: the network again. [again]: this position would be there for the third time. */
    fun choose(pos: ChessPosition, a: Analysis, plies: Int, rnd: Random, style: Style? = null, look: (ChessPosition) -> Analysis, again: (ChessPosition) -> Boolean = { false }, late: () -> Boolean = { false }): ChessMove? {
        // The beginning is drawn as people play it, or every game would be the same one.
        val c = if (plies < OPENING) 1f else care
        if (plies >= OPENING && ahead > 0f && rnd.nextFloat() < ahead) return ahead(a, look, again, late)
        // Less left to chance must not make a style lean more.
        return style?.choose(pos, a, rnd, by = style.lean * c, care = style.care * c) ?: a.sample(rnd, c)
    }

    /** Each likely move by the worst that a likely answer does to it; of moves that are about as good, the one people play. */
    private fun ahead(a: Analysis, look: (ChessPosition) -> Analysis, again: (ChessPosition) -> Boolean, late: () -> Boolean): ChessMove? {
        var best = a.best; var top = Float.NEGATIVE_INFINITY
        for ((m, p) in a.moves.filter { it.second >= LIKELY }.take(MOVES)) {
            if (late()) break
            val x = 1 - after(ChessPosition.fromFen(m.fenAfter), look, again, true) + TASTE * ln(p)
            if (x > top) { top = x; best = m }
        }
        return best
    }
    /** What who is to move in [p] can expect, 0..1. */
    private fun after(p: ChessPosition, look: (ChessPosition) -> Analysis, again: (ChessPosition) -> Boolean, deep: Boolean): Float {
        if (p.legalMoves.isEmpty()) return if (p.inCheck) 0f else 0.5f
        if (again(p)) return 0.5f
        val a = look(p); if (!deep) return a.expected
        return a.moves.filter { it.second >= ANSWER }.take(ANSWERS).ifEmpty { a.moves.take(1) }.maxOf { 1 - after(ChessPosition.fromFen(it.first.fenAfter), look, again, false) }
    }

    companion object {
        const val OPENING = 8
        private const val LIKELY = 0.02f; private const val MOVES = 8; private const val ANSWER = 0.03f; private const val ANSWERS = 4; private const val TASTE = 0.02f
        private val AT = sortedMapOf(
            600 to Strength(600, 1.45f), 700 to Strength(600, 1.17f), 800 to Strength(600), 900 to Strength(665), 1000 to Strength(790), 1100 to Strength(960),
            1200 to Strength(1220), 1300 to Strength(1420), 1400 to Strength(1800), 1500 to Strength(2030), 1600 to Strength(2200, 0.83f), 1700 to Strength(2200, 0.67f),
            1800 to Strength(2200, 0f), 1900 to Strength(2200, 0f, 0.5f), 2000 to Strength(2200, 0f, 0.78f), 2100 to Strength(2200, 0f, 0.92f), 2200 to Strength(2200, 0f, 1f))
        /** [level] as chosen; between two of them (an old game) the lower one. */
        fun of(level: Int): Strength = AT.headMap(level + 1).let { if (it.isEmpty()) AT.getValue(AT.firstKey()) else it.getValue(it.lastKey()) }
    }
}
