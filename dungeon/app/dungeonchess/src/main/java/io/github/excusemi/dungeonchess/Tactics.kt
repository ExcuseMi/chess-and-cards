package io.github.excusemi.dungeonchess

import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.PieceType
import com.github.bhlangonijr.chesslib.move.Move
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.PieceKind
import io.github.excusemi.evo.chesscore.ThreatenedPiece
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor

/** A danger for one side: a piece that can be lost, with its attackers and the idea's name. */
data class Danger(val square: String, val piece: Char, val attackers: List<String>, val idea: String, /** Something protects it, but the trade loses. */ val trade: Boolean = false)

object Tactics {
    fun value(p: Char) = when (p.lowercaseChar()) { 'p' -> 1; 'n', 'b' -> 3; 'r' -> 5; 'q' -> 9; else -> 0 }

    /** Material of [color] minus the other side, in pawns. */
    fun material(board: CharArray, color: PieceColor): Int =
        board.sumOf { if (it == ' ') 0 else if (pieceColor(it) == color) value(it) else -value(it) }

    /**
     * What [by] wins on [square] when both sides take there as long as it pays (cheapest piece first, either may stop):
     * 0 for a piece that is protected well enough. A king only takes what nobody protects.
     */
    fun exchange(board: CharArray, square: Int, by: PieceColor): Int {
        val b = board.copyOf()
        fun take(c: PieceColor): Int {
            val from = Threats.attackers(b, square, c).minByOrNull { if (b[it].lowercaseChar() == 'k') 100 else value(b[it]) } ?: return 0
            val won = value(b[square])
            if (b[from].lowercaseChar() == 'k' && Threats.attackers(b, square, c.opposite).isNotEmpty()) return 0
            val last = b[square]; val mover = b[from]
            b[square] = mover; b[from] = ' '
            val r = maxOf(0, won - take(c.opposite))
            b[square] = last; b[from] = mover
            return r
        }
        return take(by)
    }

    /** Dangers for [color] in [pos]: pieces that would really be lost, exchanges counted out. Fork named when one attacker hits two. */
    fun dangers(pos: ChessPosition, color: PieceColor): List<Danger> {
        val board = pos.board
        val all = (0 until 64).filter { board[it] != ' ' && pieceColor(board[it]) == color && board[it].lowercaseChar() != 'k' && exchange(board, it, color.opposite) > 0 }
            .map { i -> ThreatenedPiece(BoardFen.square(i), board[i], Threats.attackers(board, i, color.opposite).map(BoardFen::square), Threats.attackers(board, i, color).map(BoardFen::square)) }
        val attackerCount = all.flatMap { it.attackers }.groupingBy { it }.eachCount()
        return all.map { t ->
            val fork = t.attackers.any { (attackerCount[it] ?: 0) >= 2 }
            val idea = when {
                fork -> Ev.FORK
                t.defenders.isEmpty() -> Ev.HANGING_PIECE
                t.attackers.any { value(board[BoardFen.index(it)]) in 1 until value(t.piece) } -> "attacked_by_lower"
                else -> "outnumbered"
            }
            Danger(t.square, t.piece, t.attackers, idea, trade = t.defenders.isNotEmpty())
        }.sortedByDescending { value(it.piece) }
    }

    /** The 2x2 block containing [square] (for the Danger Sense "point" level). */
    fun region(square: String): List<String> {
        val i = BoardFen.index(square)
        val f = (i % 8) / 2 * 2; val r = (i / 8) / 2 * 2
        return listOf(r * 8 + f, r * 8 + f + 1, (r + 1) * 8 + f, (r + 1) * 8 + f + 1).map(BoardFen::square)
    }

    /**
     * What [move] costs the player, judged over the whole exchange: the material before the move against what is left when
     * the captures that follow have been played out to a quiet position. Winning and even trades cost nothing. 100 when it
     * allows mate in 1, 0 below [lossPawns].
     */
    fun blunderLoss(before: ChessPosition, move: ChessMove, lossPawns: Int): Int {
        onSearch?.invoke()
        val us = before.sideToMove
        val b = board(before.play(move))
        val stop = System.nanoTime() + SEARCH_NS
        val replies = b.legalMoves()
        if (replies.isEmpty() && b.isKingAttacked) return 0
        for (r in replies) {
            b.doMove(r)
            val mate = b.isKingAttacked && b.legalMoves().isEmpty()
            b.undoMove()
            if (mate) return 100
            if (System.nanoTime() > stop) break
        }
        val left = Quiet(b, stop).search(-99, 99, 0)
        return (material(before.board, us) + left).takeIf { it >= lossPawns } ?: 0
    }

    /** The reply that makes [blunderLoss]: [taker] on [from] takes [piece] on [to]. */
    data class Threat(val taker: Char, val from: String, val piece: Char, val to: String, /** The square of an even trade that comes first. */ val trade: String? = null)

    /** The first capture of the best answer to [move], or null when the best answer is no capture (then nothing so plain can be said). */
    fun threat(before: ChessPosition, move: ChessMove): Threat? {
        onSearch?.invoke()
        val after = before.play(move)
        val q = Quiet(board(after)); q.search(-99, 99, 0)
        val r = q.first?.let { f -> after.legalMoves.firstOrNull { it.uci == f.toString().lowercase() } } ?: return null
        // The pawn that is taken in passing does not stand on the square the taker goes to.
        val at = if (after.board[BoardFen.index(r.to)] == ' ') r.to.take(1) + r.from[1] else r.to
        return r.captured?.let { Threat(r.piece, r.from, it, at) }
    }

    /**
     * What a warning may name: [threat], but when that is only an even trade, what is lost after it (owner, 12-29: his covered knight was named, the
     * pawn behind it was the loss). Null: a loss that cannot be said so plainly.
     */
    fun realThreat(before: ChessPosition, move: ChessMove): Threat? {
        val first = threat(before, move) ?: return null
        var pos = before.play(move); val them = pos.sideToMove
        fun next(): ChessMove? { val q = Quiet(board(pos)); q.search(-99, 99, 0); return q.first?.let { f -> pos.legalMoves.firstOrNull { it.uci == f.toString().lowercase() } } }
        repeat(8) {
            val m = next() ?: return null; val taken = m.captured
            if (pos.sideToMove == them && taken != null) {
                val at = if (pos.board[BoardFen.index(m.to)] == ' ') m.to.take(1) + m.from[1] else m.to
                if (at != m.to || exchange(pos.board, BoardFen.index(at), them) > 0 || m.promotion != null) return if (it == 0) first else Threat(m.piece, m.from, taken, at, first.to)
            }
            pos = pos.play(m)
        }
        return null
    }

    /** What the player's side has won or lost in pawns after [move] and the exchange that follows (negative: lost). */
    fun outcome(before: ChessPosition, move: ChessMove): Int {
        onSearch?.invoke()
        return -Quiet(board(before.play(move))).search(-99, 99, 0) - material(before.board, before.sideToMove)
    }

    /** After [move] (a check) every answer allows mate at once. False when that is not known in time. */
    fun matesNext(pos: ChessPosition, move: ChessMove, stop: Long): Boolean {
        onSearch?.invoke()
        val b = board(pos.play(move))
        val replies = b.legalMoves()
        if (replies.isEmpty() || replies.size > 8) return false
        return replies.all { r ->
            b.doMove(r)
            val mate = b.legalMoves().any { m -> System.nanoTime() < stop && run { b.doMove(m); (b.isKingAttacked && b.legalMoves().isEmpty()).also { b.undoMove() } } }
            b.undoMove(); mate
        }
    }

    /** Pawns that [move] wins over [base] against every answer, exchanges played out; null when less than [need] or not known in time. */
    fun sureGain(pos: ChessPosition, move: ChessMove, base: Int, need: Int, stop: Long): Int? {
        onSearch?.invoke()
        val b = board(pos.play(move))
        val replies = b.legalMoves()
        if (replies.isEmpty()) return null
        var least = 99
        for (r in replies.sortedByDescending { b.getPiece(it.to) != Piece.NONE }) {
            if (System.nanoTime() > stop) return null
            b.doMove(r); val left = Quiet(b, stop).search(-99, 99, 0); b.undoMove()
            least = minOf(least, left - base)
            if (least < need) return null
        }
        return least
    }

    /** Called at the start of every search: the tests and debug builds watch that none runs on the screen's thread. */
    @Volatile var onSearch: (() -> Unit)? = null

    /** The longest one search may take; then it says what it knows so far. */
    private const val SEARCH_NS = 200_000_000L

    private fun board(pos: ChessPosition) = Board().also { it.loadFromFen(pos.fen) }

    /** Captures, promotions and answers to check only, with the right to stop; the material for the side to move. */
    private class Quiet(private val b: Board, private val stop: Long = System.nanoTime() + SEARCH_NS) {
        private var nodes = 0; private var late = false
        /** The best move at the root; null: better to take nothing. */
        var first: Move? = null; private set
        private fun worth(p: Piece) = when (p.pieceType) { PieceType.PAWN -> 1; PieceType.KNIGHT, PieceType.BISHOP -> 3; PieceType.ROOK -> 5; PieceType.QUEEN -> 9; else -> 0 }
        private fun stand(): Int {
            var n = 0
            for (p in PIECES) n += (if (p.pieceSide == b.sideToMove) 1 else -1) * worth(p) * java.lang.Long.bitCount(b.getBitboard(p))
            return n
        }
        /** The value of what [m] takes, 0 for nothing. */
        private fun taken(m: Move): Int {
            val t = b.getPiece(m.to)
            return if (t != Piece.NONE) worth(t) else if (m.from.file != m.to.file && b.getPiece(m.from).pieceType == PieceType.PAWN) 1 else 0
        }
        fun search(alpha0: Int, beta: Int, depth: Int): Int {
            val stand = stand()
            val check = b.isKingAttacked
            if (nodes and 15 == 15 && System.nanoTime() > stop) late = true
            if (late || depth >= 10 || nodes++ > 1500) return stand
            var alpha = alpha0
            if (!check) { if (stand >= beta) return stand; alpha = maxOf(alpha, stand) }
            val all = b.legalMoves()
            if (all.isEmpty()) return if (check) -90 else 0
            // Answers to a check count as moves for a while, then only the ones that take.
            val moves = (if (check && depth < 4) all else all.filter { taken(it) > 0 || it.promotion.pieceType == PieceType.QUEEN })
                .sortedByDescending { m -> taken(m).let { if (it > 0) it * 10 - worth(b.getPiece(m.from)) else 0 } + (if (m.promotion != Piece.NONE) 80 else 0) }
            if (moves.isEmpty()) return stand
            var best = if (check) -99 else stand
            for (m in moves) {
                b.doMove(m)
                val v = -search(-beta, -alpha, depth + 1)
                b.undoMove()
                if (v > best) { best = v; if (depth == 0) first = m }
                if (best > alpha) alpha = best
                if (alpha >= beta || late) break
            }
            return best
        }
        private companion object { val PIECES = Piece.entries.filter { it != Piece.NONE && it.pieceType != PieceType.KING } }
    }

    /** One idea name for a suggested [move] in [pos], for the line under a hint. */
    fun ideaOf(pos: ChessPosition, move: ChessMove): String {
        val after = pos.play(move)
        val me = pos.sideToMove
        if (after.isCheckmate) return Ev.CHECKMATE
        val mine = dangers(pos, me).map { it.square }
        if (move.from in mine) return Ev.HANGING_PIECE
        if (move.captured != null) {
            val free = Threats.analyze(pos).freeCaptures.any { it.move.uci == move.uci }
            if (free) return Ev.CAPTURE_FREE
        }
        // Fork: the moved piece attacks two valuable enemy pieces (or the king and one).
        val b = after.board
        val to = BoardFen.index(move.to)
        val hit = (0 until 64).filter { b[it] != ' ' && pieceColor(b[it]) != me && Threats.attackers(b, it, me).contains(to) && (value(b[it]) >= 3 || b[it].lowercaseChar() == 'k') }
        if (hit.size >= 2) return Ev.FORK
        if (after.inCheck) return Ev.CHECK
        return "develop"
    }

    fun kindOf(p: Char) = PieceKind.of(p)
}
