// Rules wrapper over chesslib (Apache-2.0). Written for this project; game-end order follows
// ChessnutNext game_room_screen.dart _updateGameOver / _isThreefoldRepetitionDraw, and
// insufficient material is ported from dartchess Position.hasInsufficientMaterial.
package io.github.excusemi.evo.chesscore

import com.github.bhlangonijr.chesslib.Board as ChesslibBoard
import com.github.bhlangonijr.chesslib.Piece

const val STANDARD_START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

enum class PieceColor { WHITE, BLACK; val opposite get() = if (this == WHITE) BLACK else WHITE }

/** Piece kind, as in sounds and LED guidance. */
enum class PieceKind(val letter: Char, val value: Int) {
    PAWN('p', 1), KNIGHT('n', 3), BISHOP('b', 3), ROOK('r', 5), QUEEN('q', 9), KING('k', 100);
    companion object { fun of(c: Char): PieceKind = entries.first { it.letter == c.lowercaseChar() } }
}

fun pieceColor(c: Char): PieceColor = if (c.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK

/** A legal move with everything the board logic needs. Pieces are FEN letters (uppercase = white). */
data class ChessMove(
    val uci: String,
    val from: String,
    val to: String,
    val piece: Char,
    val captured: Char?,
    val promotion: Char?,
    val castle: Boolean,
    val enPassant: Boolean,
    val fenAfter: String,
    /** A Battle card that is this move ([CardMoves]), and the square it passes. */
    val card: String? = null,
    val via: String? = null,
    /** With a throw ([BattleCards]): the position when it misses, and when a duel is lost. */
    val miss: String? = null,
    val lose: String? = null,
    /** A card that changes the board before the own move: the same side is to move after it. */
    val before: Boolean = false,
    /** Porcupine: the piece that took is gone too. Nine Lives: where the taken piece stands again. */
    val gone: Boolean = false,
    val back: String? = null,
) {
    val placementAfter: String get() = BoardFen.boardOnly(fenAfter)
    /** Square of the captured piece (differs from [to] for en passant). */
    val captureSquare: String? get() = when {
        captured == null -> null
        enPassant -> "${to[0]}${from[1]}"
        else -> to
    }
}

enum class GameEndReason { CHECKMATE, STALEMATE, INSUFFICIENT_MATERIAL, THREEFOLD_REPETITION, FIFTY_MOVE_RULE }

data class GameResult(val reason: GameEndReason, val winner: PieceColor?) {
    val pgn: String get() = when (winner) { PieceColor.WHITE -> "1-0"; PieceColor.BLACK -> "0-1"; null -> "1/2-1/2" }
}

/** Immutable position. Build with [ChessPosition.fromFen] or [ChessPosition.fromPlacement]. */
class ChessPosition private constructor(val fen: String) {
    val placement: String = BoardFen.boardOnly(fen)
    val board: CharArray = BoardFen.expand(placement)!!
    val sideToMove: PieceColor = if (fen.split(' ')[1] == "b") PieceColor.BLACK else PieceColor.WHITE
    val castling: String = fen.split(' ')[2]
    val halfmoveClock: Int = fen.split(' ').getOrNull(4)?.toIntOrNull() ?: 0
    val fullmoveNumber: Int = fen.split(' ').getOrNull(5)?.toIntOrNull() ?: 1

    private fun cb(): ChesslibBoard = ChesslibBoard().also { it.loadFromFen(fen) }

    val legalMoves: List<ChessMove> by lazy {
        val b = cb()
        b.legalMoves().map { m ->
            val from = m.from.value().lowercase()
            val to = m.to.value().lowercase()
            val piece = board[BoardFen.index(from)]
            val target = board[BoardFen.index(to)]
            val isPawn = piece.lowercaseChar() == 'p'
            val ep = isPawn && from[0] != to[0] && target == ' '
            val castle = piece.lowercaseChar() == 'k' && kotlin.math.abs(from[0] - to[0]) == 2
            val promo = if (m.promotion == Piece.NONE) null else m.promotion.fenSymbol[0]
            b.doMove(m)
            val after = b.fen
            b.undoMove()
            ChessMove(
                uci = from + to + (promo?.lowercaseChar() ?: ""), from = from, to = to, piece = piece,
                captured = if (ep) (if (piece.isUpperCase()) 'p' else 'P') else target.takeIf { it != ' ' },
                promotion = promo, castle = castle, enPassant = ep, fenAfter = after,
            )
        }
    }

    /** The same position with the other side to move (a failed capture): no en passant any more, the 50-move count stands still. */
    fun passed(): ChessPosition = ChessPosition(
        "$placement ${if (sideToMove == PieceColor.WHITE) "b" else "w"} $castling - $halfmoveClock ${fullmoveNumber + if (sideToMove == PieceColor.BLACK) 1 else 0}")

    val inCheck: Boolean by lazy { cb().isKingAttacked }
    val isCheckmate: Boolean get() = inCheck && legalMoves.isEmpty()
    val isStalemate: Boolean get() = !inCheck && legalMoves.isEmpty()

    fun kingSquare(color: PieceColor): String? {
        val k = if (color == PieceColor.WHITE) 'K' else 'k'
        val i = board.indexOf(k)
        return if (i < 0) null else BoardFen.square(i)
    }

    /** dartchess Position.hasInsufficientMaterial(side). */
    fun hasInsufficientMaterial(color: PieceColor): Boolean {
        val own = (0 until 64).filter { board[it] != ' ' && pieceColor(board[it]) == color }.map { board[it].lowercaseChar() }
        val other = (0 until 64).filter { board[it] != ' ' && pieceColor(board[it]) != color }.map { board[it].lowercaseChar() }
        if (own.any { it == 'p' || it == 'r' || it == 'q' }) return false
        if ('n' in own) return own.size <= 2 && other.all { it == 'k' || it == 'q' }
        if ('b' in own) {
            val bishops = (0 until 64).filter { board[it].lowercaseChar() == 'b' }
            val dark = bishops.any { isDark(it) }
            val light = bishops.any { !isDark(it) }
            val any = board.any { it.lowercaseChar() == 'p' || it.lowercaseChar() == 'n' }
            return (!dark || !light) && !any
        }
        return true
    }

    val isInsufficientMaterial: Boolean get() = PieceColor.entries.all { hasInsufficientMaterial(it) }

    /** Placement, side, castling and en passant (only when an en passant capture is legal). */
    val repetitionKey: String by lazy {
        val ep = legalMoves.firstOrNull { it.enPassant }?.to ?: "-"
        "$placement ${fen.split(' ')[1]} $castling $ep"
    }

    fun move(uci: String): ChessMove? = legalMoves.firstOrNull { it.uci == uci.lowercase() }
    fun play(move: ChessMove): ChessPosition = ChessPosition(move.fenAfter)
    fun play(uci: String): ChessPosition = play(requireNotNull(move(uci)) { "illegal move $uci in $fen" })

    /** Standard algebraic notation with +/# suffix. */
    fun san(move: ChessMove): String {
        val after = play(move)
        val suffix = if (after.isCheckmate) "#" else if (after.inCheck) "+" else ""
        if (move.castle) return (if (move.to[0] == 'g') "O-O" else "O-O-O") + suffix
        val kind = move.piece.lowercaseChar()
        if (move.card == CardMoves.RAISE) return move.uci + suffix
        val sb = StringBuilder()
        if (move.card != null) return (if (kind == 'p') "" else kind.uppercase()) + move.from + (if (move.captured != null) "x" else "-") + move.to + (move.promotion?.let { "=" + it.uppercaseChar() } ?: "") + suffix
        if (kind == 'p') {
            if (move.captured != null) sb.append(move.from[0]).append('x')
            sb.append(move.to)
            move.promotion?.let { sb.append('=').append(it.uppercaseChar()) }
        } else {
            sb.append(kind.uppercaseChar())
            val rivals = legalMoves.filter { it.to == move.to && it.piece == move.piece && it.from != move.from }
            if (rivals.isNotEmpty()) {
                when {
                    rivals.none { it.from[0] == move.from[0] } -> sb.append(move.from[0])
                    rivals.none { it.from[1] == move.from[1] } -> sb.append(move.from[1])
                    else -> sb.append(move.from)
                }
            }
            if (move.captured != null) sb.append('x')
            sb.append(move.to)
        }
        return sb.append(suffix).toString()
    }

    fun moveFromSan(san: String): ChessMove? {
        val clean = san.trim().trimEnd('+', '#', '!', '?')
        return legalMoves.firstOrNull { san(it).trimEnd('+', '#') == clean }
    }

    override fun equals(other: Any?) = other is ChessPosition && other.fen == fen
    override fun hashCode() = fen.hashCode()
    override fun toString() = fen

    companion object {
        private fun isDark(i: Int) = ((i % 8) + (7 - i / 8)) % 2 == 0

        val START: ChessPosition by lazy { fromFen(STANDARD_START_FEN) }

        /** Full FEN; missing fields default to "w - - 0 1". Castling rights not backed by pieces are dropped. */
        fun fromFen(fen: String): ChessPosition {
            val parts = fen.trim().split(Regex("\\s+"))
            val placement = parts[0]
            val side = parts.getOrElse(1) { "w" }
            require(side == "w" || side == "b") { "bad side to move in $fen" }
            val castlingIn = parts.getOrElse(2) { "-" }
            val ep = parts.getOrElse(3) { "-" }
            val half = parts.getOrElse(4) { "0" }.toIntOrNull() ?: 0
            val full = parts.getOrElse(5) { "1" }.toIntOrNull() ?: 1
            return validated(placement, side, castlingIn, ep, half, full)
        }

        /** A placement plus side to move; castling rights are inferred from kings and rooks on their home squares. */
        fun fromPlacement(placement: String, sideToMove: PieceColor = PieceColor.WHITE): ChessPosition =
            validated(BoardFen.boardOnly(placement), if (sideToMove == PieceColor.WHITE) "w" else "b", "KQkq", "-", 0, 1)

        private fun validated(placement: String, side: String, castlingIn: String, ep: String, half: Int, full: Int): ChessPosition {
            val b = requireNotNull(BoardFen.expand(placement)) { "bad placement $placement" }
            require(b.count { it == 'K' } == 1 && b.count { it == 'k' } == 1) { "need one king per side" }
            require((0 until 8).none { b[it].lowercaseChar() == 'p' || b[56 + it].lowercaseChar() == 'p' }) { "pawn on back rank" }
            fun at(s: String) = b[BoardFen.index(s)]
            val castling = buildString {
                if ('K' in castlingIn && at("e1") == 'K' && at("h1") == 'R') append('K')
                if ('Q' in castlingIn && at("e1") == 'K' && at("a1") == 'R') append('Q')
                if ('k' in castlingIn && at("e8") == 'k' && at("h8") == 'r') append('k')
                if ('q' in castlingIn && at("e8") == 'k' && at("a8") == 'r') append('q')
            }.ifEmpty { "-" }
            val pos = ChessPosition("${BoardFen.compress(b)} $side $castling $ep $half ${full.coerceAtLeast(1)}")
            // The side not to move must not be in check.
            val flipped = ChesslibBoard().also { it.loadFromFen("${BoardFen.compress(b)} ${if (side == "w") "b" else "w"} - - 0 1") }
            require(!flipped.isKingAttacked) { "side not to move is in check" }
            return pos
        }
    }
}

/** Game end for the last position of a game (ChessnutNext _updateGameOver order, plus the 50-move rule). */
fun gameEnd(history: List<ChessPosition>): GameResult? {
    val p = history.last()
    if (p.isCheckmate) return GameResult(GameEndReason.CHECKMATE, p.sideToMove.opposite)
    if (p.isStalemate) return GameResult(GameEndReason.STALEMATE, null)
    if (p.isInsufficientMaterial) return GameResult(GameEndReason.INSUFFICIENT_MATERIAL, null)
    if (history.count { it.repetitionKey == p.repetitionKey } >= 3) return GameResult(GameEndReason.THREEFOLD_REPETITION, null)
    if (p.halfmoveClock >= 100) return GameResult(GameEndReason.FIFTY_MOVE_RULE, null)
    return null
}

