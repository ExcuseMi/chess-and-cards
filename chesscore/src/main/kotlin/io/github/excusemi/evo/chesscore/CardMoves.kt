package io.github.excusemi.evo.chesscore

import kotlin.math.abs

/**
 * Haste and Resurrect, the two Battle cards that were there first ([BattleCards] has the others). Every position after one is a
 * legal chess position; none of them stalemates, takes a piece or gives check.
 */
object CardMoves {
    const val HASTE = "haste"
    const val RAISE = "resurrect"

    /** Haste: a pawn two squares ahead or a knight two jumps. Moves that chess has already are left out. */
    fun haste(pos: ChessPosition): List<ChessMove> {
        if (pos.inCheck) return emptyList()
        val b = pos.board; val me = pos.sideToMove; val white = me == PieceColor.WHITE
        val out = mutableListOf<ChessMove>()
        fun add(from: Int, to: Int, via: Int, promotion: Char? = null) {
            val after = b.copyOf(); after[from] = ' '; after[to] = promotion ?: b[from]
            val quiet = b[from].lowercaseChar() != 'p'
            val fen = result(pos, after, quiet)?.takeUnless { ChessPosition.fromFen(it).inCheck } ?: return
            out += ChessMove(BoardFen.square(from) + BoardFen.square(to) + (promotion?.lowercaseChar() ?: ""), BoardFen.square(from), BoardFen.square(to),
                b[from], null, promotion, castle = false, enPassant = false, fenAfter = fen, card = HASTE, via = BoardFen.square(via))
        }
        for (i in 0 until 64) if (b[i] != ' ' && pieceColor(b[i]) == me) {
            val f = i % 8; val r = i / 8
            when (b[i].lowercaseChar()) {
                'p' -> {
                    val d = if (white) -1 else 1
                    val to = r + 2 * d
                    if (to !in 0..7 || r == (if (white) 6 else 1) || b[i + 8 * d] != ' ' || b[i + 16 * d] != ' ') continue
                    if (to == 0 || to == 7) for (p in "qrbn") add(i, i + 16 * d, i + 8 * d, if (white) p.uppercaseChar() else p) else add(i, i + 16 * d, i + 8 * d)
                }
                'n' -> {
                    val seen = mutableSetOf(i)
                    for (one in jumps(i)) if (b[one] == ' ') for (two in jumps(one))
                        if (b[two] == ' ' && seen.add(two)) add(i, two, one)
                }
            }
        }
        return out
    }

    /** Resurrect: one of [lost] (small letters) back at home: a pawn on the second rank, the others on a first square of their kind. */
    fun raise(pos: ChessPosition, lost: String): List<ChessMove> {
        if (pos.inCheck) return emptyList()
        val b = pos.board; val white = pos.sideToMove == PieceColor.WHITE; val home = if (white) 56 else 0
        val out = mutableListOf<ChessMove>()
        for ((k, at) in listOf('n' to listOf(1, 6).map { home + it }, 'b' to listOf(2, 5).map { home + it }, 'r' to listOf(0, 7).map { home + it }, 'q' to listOf(home + 3), 'p' to (0..7).map { (if (white) 48 else 8) + it }))
            if (k in lost.lowercase()) for (i in at) if (b[i] == ' ') {
                val piece = if (white) k.uppercaseChar() else k
                val after = b.copyOf(); after[i] = piece
                val fen = result(pos, after, quiet = false) ?: continue
                if (ChessPosition.fromFen(fen).inCheck) continue
                val sq = BoardFen.square(i)
                out += ChessMove("${k.uppercaseChar()}@$sq", sq, sq, piece, null, null, castle = false, enPassant = false, fenAfter = fen, card = RAISE)
            }
        return out
    }

    /** The position after it, or null when the own king would stand in check or the other side could not move. */
    private fun result(pos: ChessPosition, board: CharArray, quiet: Boolean): String? {
        val black = pos.sideToMove == PieceColor.BLACK
        val fen = "${BoardFen.compress(board)} ${if (black) "w" else "b"} ${pos.castling} - ${if (quiet) pos.halfmoveClock + 1 else 0} ${pos.fullmoveNumber + if (black) 1 else 0}"
        val after = runCatching { ChessPosition.fromFen(fen) }.getOrNull() ?: return null
        return after.fen.takeUnless { after.isStalemate }
    }

    private fun jumps(i: Int): List<Int> = (0 until 64).filter { val df = abs(it % 8 - i % 8); val dr = abs(it / 8 - i / 8); df * dr == 2 }
}
