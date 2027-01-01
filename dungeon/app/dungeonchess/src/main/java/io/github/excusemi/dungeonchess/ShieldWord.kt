package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor

/**
 * What the Shield says about a move: only a danger it can show, which piece goes or that it is mate (owner, 2027-01-01: "it didn't explain why my pieces would
 * be in danger"). A move that is only less good, or that misses something, is no danger: silence. In the game and in Review. Not for the screen's thread.
 */
class ShieldWord(val msg: Msg, /** The square to light; null: that of the move. */ val at: String?, /** The other side's move that does it. */ val by: ChessMove?) {
    companion object {
        /** [w]: what Stockfish says; null: nobody here who can say it, then only the exchanges count. Null: nothing to warn about. */
        fun of(rules: Rules, before: ChessPosition, m: ChessMove, w: Judge.Weighed?): ShieldWord? {
            val loss = Tactics.blunderLoss(before, m, rules.shieldLossPawns); val side = before.sideToMove; val after = before.play(m)
            if (loss >= 100) return ShieldWord(Msg("guard_mate"), null, after.legalMoves.firstOrNull { after.play(it).isCheckmate })
            val grade = w?.let { shieldGrade(rules, before, m, it.top, it.mine) }
            if (grade != null && grade < 2 || grade == null && loss == 0) return null
            fun graded(x: Msg) = if (grade == null) x else Msg("guard_grade_$grade", x)
            fun taken(t: Tactics.Threat) = ShieldWord(graded(said(t, m, side, loss)), t.to, after.legalMoves.firstOrNull { it.from == t.from && it.captureSquare == t.to })
            if (loss > 0) runCatching { Tactics.realThreat(before, m) }.getOrNull()?.let { return taken(it) }
            val line = w?.answer.orEmpty(); val first = line.firstOrNull()
            if (first != null) {
                val by = if (side == PieceColor.WHITE) "black" else "white"; val the = "piece_the_" + first.piece.lowercaseChar()
                val end = line.fold(after) { p, x -> p.play(x) }
                if (end.isCheckmate && end.sideToMove == side) return ShieldWord(graded(Msg("guard_${by}_mated", name(first.piece), first.to, the)), null, first)
                // Taking back is no loss, and in the end she must really have less than before her move.
                if (m.captured == null || first.captureSquare != m.to) Loose.later(after, line, Tactics.material(before.board, side.opposite))?.let { sq -> val p = after.board[BoardFen.index(sq)]
                    return if (first.captureSquare == sq) taken(Tactics.Threat(first.piece, first.from, p, sq)) else ShieldWord(graded(Msg("guard_${by}_line", name(first.piece), first.to, name(p), sq, the)), sq, first) }
            }
            // The exchanges lose something, but no line shows what: a piece that can be taken is still worth a word.
            return if (loss == 0) null else Tactics.dangers(after, side).firstOrNull()?.let { d -> d.attackers.firstOrNull()?.let { a -> taken(Tactics.Threat(after.board[BoardFen.index(a)], a, d.piece, d.square)) } } ?: if (grade == null) ShieldWord(Msg("guard_loses"), null, null) else null
        }
        private fun name(p: Char) = "piece_" + p.lowercaseChar()

        /** What happens, not a sum: who takes which piece, and what [m] took first. */
        fun said(t: Tactics.Threat?, m: ChessMove, side: PieceColor, loss: Int): Msg {
            if (t == null) return Msg("guard_loses")
            val by = if (side == PieceColor.WHITE) "black" else "white"
            // The taker twice: "Black's pawn", and with its article for "De pion van Zwart".
            val the = "piece_the_" + t.taker.lowercaseChar()
            // Taken back, and in the end only a pawn short: not as if the whole piece was gone.
            if (loss == 1 && t.trade == null && t.piece.lowercaseChar() != 'p') return Msg("guard_pawn", t.to)
            t.trade?.let { return Msg("guard_${by}_after", name(t.taker), name(t.piece), the, it, t.to) }
            return m.captured?.let { Msg("guard_${by}_won", name(t.taker), name(t.piece), name(it), the) } ?: Msg("guard_$by", name(t.taker), name(t.piece), the)
        }
    }
}
