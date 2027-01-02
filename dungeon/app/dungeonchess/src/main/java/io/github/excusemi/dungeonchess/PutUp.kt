package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor

/** A position that is being put up by hand ("Your position"): pieces go anywhere, and [wrong] says what chess does not allow. */
class PutUp(placement: String = START, var turn: PieceColor = PieceColor.WHITE) {
    enum class Wrong { WHITE_KING, BLACK_KING, PAWN, CHECK, OVER }
    var board: CharArray = BoardFen.expand(placement)!!; private set
    val placement get() = BoardFen.compress(board)

    /** Puts [piece] on [sq]; ' ' empties it. There is one king of each colour: a second one takes the place of the first. */
    fun put(sq: String, piece: Char) { if (piece.lowercaseChar() == 'k') for (i in board.indices) if (board[i] == piece) board[i] = ' '; board[BoardFen.index(sq)] = piece }
    /** [to] null: off the board. */
    fun move(from: String, to: String?) { val p = board[BoardFen.index(from)]; if (p == ' ' || from == to) return; board[BoardFen.index(from)] = ' '; if (to != null) put(to, p) }
    fun empty() { board = CharArray(64) { ' ' } }
    fun start() { board = BoardFen.expand(START)!!; turn = PieceColor.WHITE }
    /** What stands on the real board; false: it cannot be read. */
    fun take(placement: String): Boolean { board = BoardFen.expand(BoardFen.boardOnly(placement)) ?: return false; return true }

    /** Ready to be played, or null while something is [wrong]. Castling is possible where king and rook stand at home. */
    val position: ChessPosition? get() = if (wrong == null) read(turn) else null
    private fun read(c: PieceColor) = runCatching { ChessPosition.fromPlacement(placement, c) }.getOrNull()
    /** The first thing to put right, or null. */
    val wrong: Wrong? get() = when {
        board.count { it == 'K' } != 1 -> Wrong.WHITE_KING
        board.count { it == 'k' } != 1 -> Wrong.BLACK_KING
        (0 until 8).any { board[it].lowercaseChar() == 'p' || board[56 + it].lowercaseChar() == 'p' } -> Wrong.PAWN
        else -> read(turn).let { if (it == null) Wrong.CHECK else if (it.legalMoves.isEmpty() || it.isInsufficientMaterial) Wrong.OVER else null }
    }

    companion object { const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR" }
}
