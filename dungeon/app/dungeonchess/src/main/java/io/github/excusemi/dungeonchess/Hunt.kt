package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor

/** Ambush: what there is to win for the side to move. Never on the screen's thread. */
object Hunt {
    enum class Kind { MATE, MATE_TWO, FORK, PIN, PIECE }
    /** [move] wins [gain] pawns against every answer; [targets] are the pieces it is about. */
    class Catch(val move: ChessMove, val kind: Kind, val targets: List<String>, val gain: Int) {
        /** The prey only, never the move or who makes it (V062). */
        val prey get() = if (kind == Kind.FORK) targets.take(2) else targets.take(1)
        val msg get() = Msg("spring_" + kind.name.lowercase())
    }

    /** Worth springing for: a piece, or two pawns. */
    const val NEED = 2
    private const val LIMIT_NS = 2_000_000_000L

    /**
     * The best catch, or null. [had]: the material before the other's last move, so just taking back is no catch.
     * [good]: the engine's word that the side to move does not get worse by it.
     */
    fun find(pos: ChessPosition, had: Int = Int.MIN_VALUE, good: (ChessMove) -> Boolean = { true }): Catch? {
        val stop = System.nanoTime() + LIMIT_NS
        val me = pos.sideToMove
        val king = pos.kingSquare(me.opposite) ?: return null
        val moves = pos.legalMoves
        val checks = moves.map { it to pos.play(it) }.filter { it.second.inCheck }
        checks.firstOrNull { it.second.isCheckmate }?.let { return Catch(it.first, Kind.MATE, listOf(king), 99) }
        checks.firstOrNull { Tactics.matesNext(pos, it.first, stop) }?.let { return Catch(it.first, Kind.MATE_TWO, listOf(king), 98) }
        val base = maxOf(Tactics.material(pos.board, me), had)
        return moves.mapNotNull { m -> idea(pos, m)?.let { (k, t) -> Catch(m, k, t, 0) } }
            .sortedByDescending { c -> c.targets.sumOf { Tactics.value(pos.board[BoardFen.index(it)]) } + (if (c.kind == Kind.PIECE) 1 else 0) }.take(12)
            .mapNotNull { c -> (Tactics.sureGain(pos, c.move, base, NEED, stop))?.let { Catch(c.move, c.kind, c.targets, it) } }
            .sortedByDescending { it.gain }.firstOrNull { good(it.move) }
    }

    /** What kind of catch [m] could be, by its pattern alone. */
    private fun idea(pos: ChessPosition, m: ChessMove): Pair<Kind, List<String>>? {
        val me = pos.sideToMove
        m.captureSquare?.takeIf { !m.enPassant && Tactics.exchange(pos.board, BoardFen.index(it), me) >= NEED }?.let { return Kind.PIECE to listOf(it) }
        CardSense.forkVictims(pos, m).takeIf { it.size >= 2 }?.let { return Kind.FORK to it.sortedByDescending { s -> Tactics.value(pos.board[BoardFen.index(s)]) } }
        return pinned(pos.play(m).board, BoardFen.index(m.to), me)?.let { Kind.PIN to listOf(BoardFen.square(it)) }
    }

    /** The enemy piece that the bishop, rook or queen on [at] nails to a king or a dearer piece behind it. */
    fun pinned(b: CharArray, at: Int, me: PieceColor): Int? {
        val dirs = when (b[at].lowercaseChar()) { 'b' -> DIAGONAL; 'r' -> STRAIGHT; 'q' -> DIAGONAL + STRAIGHT; else -> return null }
        for ((df, dr) in dirs) {
            var f = at % 8 + df; var r = at / 8 + dr; var first = -1
            while (f in 0..7 && r in 0..7) {
                val i = r * 8 + f; val p = b[i]
                if (p != ' ') {
                    if (pieceColor(p) == me) break
                    if (first < 0) { if (p.lowercaseChar() == 'k' || p.lowercaseChar() == 'p') break; first = i }
                    else { if (p.lowercaseChar() == 'k' || Tactics.value(p) > Tactics.value(b[first])) return first; break }
                }
                f += df; r += dr
            }
        }
        return null
    }
    /** The next piece on the line from [at] through [front]. */
    fun behind(b: CharArray, at: String, front: String): String? {
        val a = BoardFen.index(at); val f = BoardFen.index(front); val df = Integer.signum(f % 8 - a % 8); val dr = Integer.signum(f / 8 - a / 8)
        var x = f % 8 + df; var y = f / 8 + dr
        while (x in 0..7 && y in 0..7) { if (b[y * 8 + x] != ' ') return BoardFen.square(y * 8 + x); x += df; y += dr }
        return null
    }
    /** A skewer by the piece on [at]: the king or a dearer piece has to go, and the one behind it can be taken. By its pattern alone. */
    fun skewered(b: CharArray, at: Int, me: PieceColor): Pair<String, String>? {
        if (b[at].lowercaseChar() !in "brq") return null
        val from = BoardFen.square(at)
        return (0 until 64).filter { b[it] != ' ' && pieceColor(b[it]) != me && at in Threats.attackers(b, it, me) && (b[it].lowercaseChar() == 'k' || Tactics.value(b[it]) > Tactics.value(b[at])) }
            .mapNotNull { f -> behind(b, from, BoardFen.square(f))?.let { s -> val p = b[BoardFen.index(s)]; (BoardFen.square(f) to s).takeIf { pieceColor(p) != me && Tactics.value(p) >= 3 && (b[f].lowercaseChar() == 'k' || Tactics.value(b[f]) > Tactics.value(p)) } } }.firstOrNull()
    }
    private val DIAGONAL = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1); private val STRAIGHT = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)

    /**
     * Three Choices: [best] and two others that are less good, by calculation (no other wins as much) and by the engine's [value]
     * (the mover's expected score after a move). [ranked]: likely moves first. Different pieces and squares where that can be,
     * so the lights stay apart. None of them loses a piece.
     */
    fun doors(pos: ChessPosition, best: ChessMove, ranked: List<ChessMove>, value: (ChessMove) -> Float): Pair<List<ChessMove>, Int>? {
        val wins = gains(pos, best)
        // Another one that wins as much would be right too; one that wins nothing is fine beside a quiet best move.
        fun less(m: ChessMove) = gains(pos, m).let { it < wins || wins <= 0 && it <= 0 }
        val rest = (ranked + pos.legalMoves).distinctBy { it.uci }.filter { it.uci != best.uci && it.to != best.to && it.promotion.let { p -> p == null || p.lowercaseChar() == 'q' } }.take(24).filter(::less)
        val safe = rest.filter { CardSense.safe(pos, it) }.ifEmpty { rest }
        // Three pieces to three squares when there are: a square cannot have two colours ([DoorLights]).
        val apart = ArrayList<ChessMove>(); for (m in safe) if (m.from != best.from && apart.none { it.from == m.from || it.to == m.to }) apart += m
        val near = (apart.take(4) + safe + rest).distinctBy { it.uci }.take(5)
        if (near.size < 2) return null
        val top = value(best)
        // The clearly worse ones first, never one the engine likes better while there is another; then other pieces and squares.
        val others = near.map { it to value(it) }.sortedBy { (_, v) -> if (top - v >= DOOR_GAP) 0f else if (v <= top) 1 + v else 3 + v }.map { it.first }
        val b = others.firstOrNull { it in apart } ?: others.firstOrNull { it.from != best.from } ?: others[0]
        val left = others.filter { it !== b }
        val c = left.firstOrNull { it.from != best.from && it.from != b.from && it.to != b.to } ?: left.firstOrNull { it.from != best.from && it.from != b.from } ?: left[0]
        val three = listOf(best, b, c).sortedBy { it.to }
        return three to three.indexOf(best)
    }
    /** What [m] wins in pawns when the exchanges are played out; mate is worth the most. */
    private fun gains(pos: ChessPosition, m: ChessMove) = if (pos.play(m).isCheckmate) 99 else runCatching { Tactics.outcome(pos, m) }.getOrDefault(0)
    private const val DOOR_GAP = 0.02f
}
