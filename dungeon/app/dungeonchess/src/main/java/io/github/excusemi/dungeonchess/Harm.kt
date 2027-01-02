package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition

/**
 * What a big mistake did, in one line, without giving the better move away (owner, 2027-01-02: "There was a better move here" teaches nothing).
 * [answer]: what the other side does then. Only what the rules or the judge can prove; else that answer is all there is to say.
 */
data class Harm(val said: Msg, val answer: ChessMove?) {
    companion object {
        /** Still worth this much for the one who moved: nothing was lost, a chance was missed. */
        private const val FINE = 0.5f
        /** [line]: the best moves after [m], the other side's first; [worth]: what that side may expect then, 0 to 1. */
        fun of(before: ChessPosition, m: ChessMove, line: List<ChessMove>, worth: Float): Harm? {
            val p = before.play(m); val r = line.firstOrNull() ?: return if (p.legalMoves.isEmpty() && !p.inCheck) Harm(Msg("harm_stalemate"), null) else null
            val n = (line.size + 1) / 2; val mate = line.size % 2 == 1 && line.fold(p) { q, x -> q.play(x) }.isCheckmate
            return Harm(when {
                mate && n == 1 -> Msg("bad_mate")
                // A whole line to mate with a mate for its score: nothing stops it.
                worth >= 1f -> if (mate) Msg("harm_mate_in", n) else Msg("harm_mate")
                else -> SecondTry.wrong(before, m, r)?.split(':')?.let { Msg("bad_" + it[1], it.drop(2).map { c -> "piece_the_$c" }) } ?: Msg(if (1 - worth >= FINE) "harm_missed" else "harm_answer")
            }, r)
        }
    }
}
