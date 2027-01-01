package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor

/**
 * The word behind a reason ([Why]), shown in the player's own position: "?" beside the sentence. [fen]: the position to show it in;
 * [from]: the piece that does it; [on]: whom it is about, in the order of the colours purple and light blue.
 */
class Idea(val name: String, val fen: String, val from: String, val on: List<String>, /** The king stands in it: another sentence. */ val king: Boolean = false) {
    val text get() = "learn_$name" + if (king) "_king" else ""
    companion object {
        /** The words that have a page; "king" ones also have a sentence of their own. */
        val TEXTS = listOf("learn_fork", "learn_fork_king", "learn_pin", "learn_pin_king", "learn_skewer", "learn_skewer_king", "learn_hanging_piece")

        /** What [why] ("why:fork", "bad:take:q") of [m] in [pos] is called; null: a reason without a name of its own. */
        fun of(pos: ChessPosition, m: ChessMove, why: String?): Idea? = runCatching { find(pos, m, why?.split(':')?.getOrNull(1)) }.getOrNull()
        private fun find(pos: ChessPosition, m: ChessMove, kind: String?): Idea? {
            val me = pos.sideToMove; val after = pos.play(m); val b = after.board; fun king(sq: String) = b[BoardFen.index(sq)].lowercaseChar() == 'k'
            return when (kind) {
                "fork" -> CardSense.forkVictims(pos, m).takeIf { it.size >= 2 }?.let { v -> val two = v.sortedByDescending { s -> if (king(s)) 99 else Tactics.value(b[BoardFen.index(s)]) }.take(2); Idea("fork", after.fen, m.to, two, king(two[0])) }
                "pin" -> Hunt.pinned(b, BoardFen.index(m.to), me)?.let(BoardFen::square)?.let { f -> Hunt.behind(b, m.to, f)?.let { Idea("pin", after.fen, m.to, listOf(f, it), king(it)) } }
                "skewer" -> Hunt.skewered(b, BoardFen.index(m.to), me)?.let { (f, s) -> Idea("skewer", after.fen, m.to, listOf(f, s), king(f)) }
                // Only what nobody protects has this name: a trade that loses is something else.
                "take" -> m.captureSquare?.let { sq -> val i = BoardFen.index(sq); if (pos.board[i] == ' ' || Threats.attackers(pos.board, i, pieceColor(pos.board[i])).isNotEmpty() || Threats.attackers(b, BoardFen.index(m.to), me.opposite).isNotEmpty()) null else Idea("hanging_piece", pos.fen, m.from, listOf(sq)) }
                else -> null
            }
        }
    }
}
