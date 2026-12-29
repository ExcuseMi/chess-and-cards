package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor

/**
 * A move the piece could make by itself, but that leaves its own king attacked: why, and by whom. Worked out from the
 * position (rules, not a hint): shown after the try, whatever the help level.
 */
data class Blocked(val kind: Kind, val from: String, val to: String, val piece: Char, val king: String, val attackers: List<String>, val names: Pieces) {
    /** The king steps onto an attacked square; the king stays in check; en passant opens a line; the piece is pinned. */
    enum class Kind { KING, CHECK, PASSANT, PIN }

    /** What the screen says. */
    val msg: Msg get() {
        val one = attackers.size == 1
        val own = "piece_" + piece.lowercaseChar()
        return when (kind) {
            Kind.KING -> if (one) Msg("blocked_king", names) else Msg("blocked_king_more", names)
            Kind.CHECK -> if (one) Msg("blocked_check", names, own) else Msg("blocked_check_more", names, own)
            Kind.PASSANT -> if (one) Msg("blocked_passant", names) else Msg("blocked_passant_more", names)
            Kind.PIN -> if (one) Msg("blocked_pin", names, own) else Msg("blocked_pin_more", names, own)
        }
    }

    companion object {
        /** The try on the board ([placement]) from [pos], or null when it is not one or the king has nothing to do with it. */
        fun of(pos: ChessPosition, placement: String?): Blocked? {
            val have = placement?.let { BoardFen.expand(it) } ?: return null
            val was = pos.board; val side = pos.sideToMove
            val from = (0 until 64).singleOrNull { was[it] != ' ' && pieceColor(was[it]) == side && have[it] == ' ' } ?: return null
            val to = (0 until 64).singleOrNull { have[it] != ' ' && have[it] != was[it] } ?: return null
            val piece = was[from]
            if (pieceColor(have[to]) != side || was[to] != ' ' && pieceColor(was[to]) == side) return null
            val pawn = piece.lowercaseChar() == 'p'
            if (have[to] != piece && !(pawn && (to < 8 || to >= 56))) return null
            val passant = if (pawn && was[to] == ' ' && from % 8 != to % 8 && pos.fen.split(' ')[3] == BoardFen.square(to)) from / 8 * 8 + to % 8 else -1
            val reaches = if (pawn && from % 8 == to % 8) {
                val up = if (side == io.github.excusemi.evo.chesscore.PieceColor.WHITE) -8 else 8
                was[to] == ' ' && (to == from + up || to == from + 2 * up && was[from + up] == ' ' && from / 8 == (if (up < 0) 6 else 1))
            } else from in Threats.attackers(was, to, side) && (!pawn || was[to] != ' ' || passant >= 0)
            if (!reaches) return null
            val after = was.copyOf().also { it[from] = ' '; it[to] = have[to]; if (passant >= 0) it[passant] = ' ' }
            // Nothing else may be off its place (the pawn taken in passing may still stand there).
            if ((0 until 64).any { have[it] != after[it] && it != passant }) return null
            val king = after.indexOfFirst { it.lowercaseChar() == 'k' && pieceColor(it) == side }.takeIf { it >= 0 } ?: return null
            val hit = Threats.attackers(after, king, side.opposite)
            if (hit.isEmpty()) return null
            val before = pos.kingSquare(side)?.let { Threats.attackers(was, BoardFen.index(it), side.opposite) }.orEmpty()
            val kind = when {
                piece.lowercaseChar() == 'k' -> Kind.KING
                hit.any { it in before } -> Kind.CHECK
                passant >= 0 -> Kind.PASSANT
                else -> Kind.PIN
            }
            return Blocked(kind, BoardFen.square(from), BoardFen.square(to), piece, BoardFen.square(king), hit.map(BoardFen::square), Pieces(hit.map { was[it].lowercaseChar() to BoardFen.square(it) }, dots = true))
        }
    }
}

/** Pieces with their squares as one part of a sentence: "the bishop on b4 and the rook on e8"; with [dots] each after the dot of its light. */
data class Pieces(val list: List<Pair<Char, String>>, val dots: Boolean = false, /** "knight on F6", without its article, after "your". */ val bare: Boolean = false, /** So many more that are not named. */ val more: Int = 0)
