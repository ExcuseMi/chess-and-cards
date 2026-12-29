package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.Threats
import kotlin.math.abs
import kotlin.random.Random

/**
 * How the two brothers play: the same network at the same level, but each likes other moves among those the network finds reasonable.
 * Bold (Poe): takes, gives check, pushes pawns, goes for the king. Calm (Sky): castles, develops, stands where he is protected, trades evenly.
 */
enum class Style {
    BOLD, CALM;

    /** How strongly he leans, and how much he leaves to chance: measured so that both are as strong as the plain level (each pairing 400 pairs of games, 1600 and 1700: within about 12 Elo, margin 22). */
    val lean get() = 1.7f
    val care get() = if (this == BOLD) 1.1f else 1f

    /** How much this style likes [m], about -1..2; nothing for a move that simply loses something. */
    fun likes(p: ChessPosition, m: ChessMove): Float {
        val me = p.sideToMove; val own = m.piece.lowercaseChar(); val q = ChessPosition.fromFen(m.fenAfter); val b = q.board
        val to = at(m.to); val from = at(m.from); val won = m.captured?.let { Tactics.value(it) } ?: 0
        val back = if (m.promotion == null) Tactics.exchange(b, to, me.opposite) else 0
        if (back > won || q.isCheckmate) return 0f
        val rank = if (me == PieceColor.WHITE) 8 - to / 8 else to / 8 + 1
        val home = if (me == PieceColor.WHITE) from / 8 == 7 else from / 8 == 0
        val king = (0 until 64).firstOrNull { b[it].lowercaseChar() == 'k' && b[it].isUpperCase() != (me == PieceColor.WHITE) } ?: return 0f
        fun far(i: Int) = maxOf(abs(i % 8 - king % 8), abs(i / 8 - king / 8))
        var s = 0f
        when (this) {
            BOLD -> {
                if (m.captured != null) s += 1f
                if (q.inCheck) s += 1f
                if (own == 'p') { if (rank >= 5) s += 0.9f else if (rank == 4) s += 0.4f }
                else if (own != 'k') { val d = far(from) - far(to); if (d > 0 && far(to) <= 4) s += 0.35f * minOf(d, 2) }
            }
            CALM -> {
                if (m.castle) s += 1.6f
                if (own in "nb" && home && p.fullmoveNumber <= 15) s += 0.7f
                if (m.captured != null) s += if (back == won) 0.6f else 0f
                else if (own != 'p' && Threats.attackers(b, to, me).isNotEmpty() && Threats.attackers(b, to, me.opposite).isEmpty()) s += 0.4f
                if (q.inCheck) s -= 0.6f
                if (own == 'p' && rank >= 5 && b.any { it.lowercaseChar() == 'q' }) s -= 0.7f
            }
        }
        return s
    }

    /** One of [a]'s moves by its own chances, leaning [by] towards what this style likes. Only what is reasonable is weighed again. */
    fun choose(p: ChessPosition, a: Analysis, rnd: Random, by: Float = lean, care: Float = this.care): ChessMove? {
        val top = a.moves.firstOrNull()?.second ?: return null; val least = maxOf(LEAST, top * SHARE)
        return Analysis(a.moves.map { (m, x) -> m to if (x < least) x else x * kotlin.math.exp(by * likes(p, m)) }, a.wdl).sample(rnd, care)
    }

    private fun at(s: String) = io.github.excusemi.evo.chesscore.BoardFen.index(s)

    companion object {
        /** What the network finds reasonable: this chance at least, and this share of its first choice. */
        const val LEAST = 0.04f; const val SHARE = 0.12f
        /** Whose turn it is to play among the brothers ([Turns]): Poe is bold, Sky calm; everybody else plays plainly. */
        fun of(turn: Int?): Style? = turn?.let { entries[it] }
    }
}
