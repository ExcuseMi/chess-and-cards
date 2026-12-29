package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor

/** Tracker: what a move does, the most forcing first (dungeon/LEARN-WHY.md). Never says whether it is good. Never on the screen's thread. */
object Tracks {
    enum class Kind { CHECK, TAKE, ATTACK }

    /** Every legal check and capture; an attack only when the move is safe and then wins something. Null: none of these. */
    fun kind(pos: ChessPosition, m: ChessMove): Kind? {
        val after = pos.play(m)
        if (after.inCheck) return Kind.CHECK
        if (m.captured != null) return Kind.TAKE
        val me = pos.sideToMove; val to = BoardFen.index(m.to)
        val hits = (0 until 64).any { i -> val p = after.board[i]
            p != ' ' && pieceColor(p) != me && p.lowercaseChar() != 'k' && to in Threats.attackers(after.board, i, me) && Tactics.exchange(after.board, i, me) > 0 && Tactics.exchange(pos.board, i, me) <= 0 }
        return if (hits && Tactics.exchange(after.board, to, me.opposite) <= 0 && CardSense.safe(pos, m)) Kind.ATTACK else null
    }

    /** From each piece the squares where it does something. */
    fun of(pos: ChessPosition): Map<String, Map<String, Kind>> {
        val all = HashMap<String, HashMap<String, Kind>>()
        for (m in pos.legalMoves) { val k = kind(pos, m) ?: continue; all.getOrPut(m.from) { HashMap() }.let { t -> t[m.to] = minOf(k, t[m.to] ?: k) } }
        return all
    }
    fun any(pos: ChessPosition) = pos.legalMoves.let { l -> l.any { it.captured != null } || l.any { kind(pos, it) != null } }
}
