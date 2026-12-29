package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove

/**
 * A tried move [move] stands on the board and waits for a word: the piece lifted and put down on the same square says "play it". Back on the old square and on another
 * square are seen by the game itself. Only a lift that starts after the question ([read] starts then) with everything standing right counts; so does the king alone when castling.
 * [after]: the board with the move on it. Fed with every steady reading.
 */
class LiftAnswer(val move: ChessMove, private val after: CharArray) {
    private val to = BoardFen.index(move.to)
    private val rook = if (!move.castle) -1 else BoardFen.index((if (move.to[0] == 'g') "f" else "d") + move.to[1])
    private var stood = false; private var liftedAt = -1L; private var backAt = -1L; private var spoiled = false
    /** The piece is in the hand, and may say something. */
    var held = false; private set

    /** A pawn stands in for what it became. */
    private fun fits(i: Int, have: Char) = have == after[i] || after[i] != ' ' && after[i].lowercaseChar() in "qrbn" && have == (if (after[i].isUpperCase()) 'P' else 'p')

    /** [wrong]: the board was told to be wrong since. True: play it. */
    fun read(board: CharArray, wrong: Boolean, now: Long): Boolean {
        val off = (0 until 64).filter { !fits(it, board[it]) }
        held = false
        if (off.isEmpty()) {
            if (liftedAt < 0) { stood = true; spoiled = false; return false }
            if (backAt < 0) backAt = now
            if (now - backAt < REST_MS) return false
            val yes = !spoiled && backAt - liftedAt >= OFF_MS
            liftedAt = -1; backAt = -1; spoiled = false
            return yes
        }
        backAt = -1
        if (!stood) return false
        if (board[to] == ' ' && liftedAt < 0) liftedAt = now
        // The same piece may touch other empty squares on its way; anything else is not this answer.
        if (wrong || off.any { it != to && !(it == rook && board[it] == ' ') && !(after[it] == ' ' && board[it] == move.piece) } || to in off && board[to] != ' ') spoiled = true
        held = board[to] == ' ' && !spoiled
        return false
    }

    companion object {
        /** So long the piece must be off its square: a flicker of the sensor or a push to the middle is shorter. */
        const val OFF_MS = 700L
        /** And so long it must stand there again. */
        const val REST_MS = 400L
    }
}
