// Written for this project (ChessnutNext has no threat analysis): coach-mode hints.
package io.github.excusemi.evo.chesscore

data class ThreatenedPiece(
    val square: String,
    val piece: Char,
    /** Squares of the enemy pieces attacking it. */
    val attackers: List<String>,
    val defenders: List<String>,
)

data class SideThreats(
    val color: PieceColor,
    /** Own pieces (not the king) attacked and not defended. */
    val hanging: List<ThreatenedPiece>,
    /** Own pieces (not the king) attacked by an enemy piece of lower value, defended or not. */
    val attackedByLower: List<ThreatenedPiece>,
) {
    val squares: Set<String> get() = (hanging + attackedByLower).map { it.square }.toSet()
}

data class FreeCapture(val move: ChessMove, val gain: Int)

data class ThreatReport(val white: SideThreats, val black: SideThreats, val freeCaptures: List<FreeCapture>) {
    operator fun get(color: PieceColor) = if (color == PieceColor.WHITE) white else black
}

object Threats {
    /** Squares of [color] pieces that attack [target] (pseudo-legal: pins ignored, blockers respected). */
    fun attackers(board: CharArray, target: Int, color: PieceColor): List<Int> {
        val out = mutableListOf<Int>()
        val tf = target % 8
        val tr = target / 8
        fun own(i: Int, kind: Char) = board[i] != ' ' && pieceColor(board[i]) == color && board[i].lowercaseChar() == kind
        fun at(f: Int, r: Int) = if (f in 0..7 && r in 0..7) r * 8 + f else -1
        // Pawns: a white pawn attacks up the board (towards index 0).
        val pr = if (color == PieceColor.WHITE) tr + 1 else tr - 1
        for (df in intArrayOf(-1, 1)) at(tf + df, pr).let { if (it >= 0 && own(it, 'p')) out.add(it) }
        for ((df, dr) in KNIGHT) at(tf + df, tr + dr).let { if (it >= 0 && own(it, 'n')) out.add(it) }
        for ((df, dr) in KING) at(tf + df, tr + dr).let { if (it >= 0 && own(it, 'k')) out.add(it) }
        for ((dirs, kinds) in listOf(ROOK_DIRS to "rq", BISHOP_DIRS to "bq")) for ((df, dr) in dirs) {
            var f = tf + df
            var r = tr + dr
            while (f in 0..7 && r in 0..7) {
                val i = r * 8 + f
                if (board[i] != ' ') {
                    if (pieceColor(board[i]) == color && board[i].lowercaseChar() in kinds) out.add(i)
                    break
                }
                f += df; r += dr
            }
        }
        return out
    }

    fun analyze(position: ChessPosition): ThreatReport {
        val b = position.board
        fun side(color: PieceColor): SideThreats {
            val hanging = mutableListOf<ThreatenedPiece>()
            val lower = mutableListOf<ThreatenedPiece>()
            for (i in 0 until 64) {
                val p = b[i]
                if (p == ' ' || pieceColor(p) != color || p.lowercaseChar() == 'k') continue
                val att = attackers(b, i, color.opposite)
                if (att.isEmpty()) continue
                val def = attackers(b, i, color)
                val t = ThreatenedPiece(BoardFen.square(i), p, att.map(BoardFen::square), def.map(BoardFen::square))
                if (def.isEmpty()) hanging.add(t)
                val v = PieceKind.of(p).value
                if (att.any { PieceKind.of(b[it]).value < v }) lower.add(t)
            }
            return SideThreats(color, hanging, lower)
        }
        val free = position.legalMoves.filter { it.captured != null }.mapNotNull { m ->
            val victim = PieceKind.of(m.captured!!).value
            val attacker = PieceKind.of(m.piece).value
            // Defenders of the captured piece once our piece stands there (after the move is played).
            val after = BoardFen.expand(m.placementAfter)!!
            val defended = attackers(after, BoardFen.index(m.to), position.sideToMove.opposite).isNotEmpty()
            val gain = if (!defended) victim else victim - attacker
            if (gain > 0) FreeCapture(m, gain) else null
        }.sortedByDescending { it.gain }
        return ThreatReport(side(PieceColor.WHITE), side(PieceColor.BLACK), free)
    }

    private val KNIGHT = listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)
    private val KING = listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
    private val ROOK_DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    private val BISHOP_DIRS = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
}
