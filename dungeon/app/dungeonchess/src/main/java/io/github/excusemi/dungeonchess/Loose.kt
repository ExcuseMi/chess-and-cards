package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.pieceColor

/**
 * Loose Pieces: what can really be won and lost, by Stockfish (owner, 12-30). Counting the exchanges alone showed what a player sees himself, and also
 * pieces that are better left alone. A piece shows when taking it is about the best move, or when the best line wins it a few moves on (a fork, a pin).
 * No Android in here; not for the screen's thread.
 */
object Loose {
    class Seen(val yours: List<Danger>, val his: List<Danger>)
    /** Taking may be this much worse than the best move, as chance to win. */
    private const val NEAR = 0.05f
    private const val EACH = 20_000; private const val LINE = 60_000; private const val PLIES = 7

    fun of(j: Judge, pos: ChessPosition, side: PieceColor): Seen {
        val his = if (pos.sideToMove == side) can(j, pos) else Tactics.dangers(pos, side.opposite)
        // What the other would win if you did nothing. In check that question has no answer.
        val yours = if (pos.inCheck) Tactics.dangers(pos, side) else runCatching { can(j, asIf(pos, side.opposite)) }.getOrElse { Tactics.dangers(pos, side) }
        return Seen(yours, his)
    }

    /** The same board with [c] to move; without castling, which nobody needs to win a piece. */
    private fun asIf(pos: ChessPosition, c: PieceColor) = if (pos.sideToMove == c) pos else ChessPosition.fromFen(pos.fen.split(' ').toMutableList().also { it[1] = if (c == PieceColor.WHITE) "w" else "b"; it[2] = "-"; it[3] = "-" }.joinToString(" "))

    /** What the side to move can win. */
    fun can(j: Judge, pos: ChessPosition): List<Danger> {
        if (pos.legalMoves.isEmpty()) return emptyList()
        val prey = pos.sideToMove.opposite; val w = j.each(pos, EACH); val top = w.values.max()
        val now = Tactics.dangers(pos, prey).filter { d -> pos.legalMoves.any { it.captureSquare == d.square && top - w.getValue(it.uci) < NEAR } }
        val later = later(pos, j.look(pos, LINE).line)?.takeIf { sq -> now.none { it.square == sq } }
        return (now + listOfNotNull(later?.let { Danger(it, pos.board[BoardFen.index(it)], emptyList(), "tactic") })).sortedByDescending { Tactics.value(it.piece) }
    }

    /** Where the piece stands now that [line] wins; null when it wins nothing, compared with [base] in material. */
    fun later(pos: ChessPosition, line: List<io.github.excusemi.evo.chesscore.ChessMove>, base: Int = Tactics.material(pos.board, pos.sideToMove)): String? {
        val me = pos.sideToMove; val from = HashMap<String, String>(); var p = pos; var best: String? = null; var most = 0
        for ((i, m) in line.withIndex()) {
            // Not in the middle of an exchange.
            if (i >= PLIES && m.captureSquare == null) break
            val took = m.captured; val at = m.captureSquare
            if (took != null && at != null && p.sideToMove == me) {
                val back = line.getOrNull(i + 1)?.takeIf { it.captureSquare == m.to }
                // Taking back what took something just now is a trade too: only the difference is won.
                val traded = line.getOrNull(i - 1)?.takeIf { it.captured != null && it.to == at }?.captured
                val gain = Tactics.value(took) - (if (back != null) Tactics.value(m.promotion ?: m.piece) else 0) - (traded?.let(Tactics::value) ?: 0)
                if (gain > most) { most = gain; best = from[at] ?: at }
            }
            at?.let { from -= it }
            if (p.sideToMove != me) from[m.to] = from.remove(m.from) ?: m.from
            p = p.play(m)
        }
        return best?.takeIf { sq -> Tactics.material(p.board, me) > base && pos.board[BoardFen.index(sq)].let { it != ' ' && pieceColor(it) != me } }
    }
}
