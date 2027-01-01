package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.Threats
import io.github.excusemi.evo.chesscore.pieceColor

/**
 * Why a move is good, in one line (dungeon/LEARN-WHY.md): only what the rules can prove, else null. Never on the screen's thread.
 * As text "why:fork:n", which [MsgText] turns into the sentence, so it can be saved as it is.
 */
object Why {
    val KINDS = listOf("mate", "mate_two", "back", "take", "fork", "pin", "skewer", "save", "check", "threat", "place")
    /** What is reason enough for a move that was much better: nobody loses a game over two more squares for a knight. */
    val STRONG = setOf("mate", "mate_two", "back", "take", "fork", "pin", "skewer", "save")
    fun strong(why: String?): String? = why?.takeIf { it.split(':').getOrNull(1) in STRONG }
    private const val LIMIT_NS = 300_000_000L

    /** [taken]: the square on which the other side took something with the last move. */
    fun of(pos: ChessPosition, m: ChessMove, taken: String? = null): String? = runCatching { find(pos, m, taken) }.getOrNull()

    private fun find(pos: ChessPosition, m: ChessMove, taken: String?): String? {
        val me = pos.sideToMove; val foe = me.opposite; val after = pos.play(m)
        fun why(kind: String, p: Char? = null) = "why:$kind" + (p?.let { ":" + it.lowercaseChar() } ?: "")
        if (after.isCheckmate) return why("mate")
        if (after.inCheck && Tactics.matesNext(pos, m, System.nanoTime() + LIMIT_NS)) return why("mate_two")
        val sound = CardSense.safe(pos, m)
        m.captured?.let { p ->
            if (m.captureSquare == taken) return if (sound) why("back") else null
            if (sound && Tactics.outcome(pos, m) >= 1) return why("take", p)
        }
        if (!sound) return null
        if (CardSense.forkVictims(pos, m).size >= 2) return why("fork")
        Hunt.pinned(after.board, BoardFen.index(m.to), me)?.let { return why("pin", after.board[it]) }
        // The one behind is really won, whatever the answer.
        if (Hunt.skewered(after.board, BoardFen.index(m.to), me) != null && Tactics.sureGain(pos, m, Tactics.material(pos.board, me), Hunt.NEED, System.nanoTime() + LIMIT_NS) != null) return why("skewer")
        // A piece that would be lost, and is not any more.
        val mine = Tactics.dangers(pos, me).filter { Tactics.value(it.piece) >= 3 }
        if (mine.isNotEmpty()) { val left = Tactics.dangers(after, me).map { it.square }
            mine.firstOrNull { (if (it.square == m.from) m.to else it.square) !in left }?.let { return why("save", it.piece) } }
        if (after.inCheck) return why("check")
        val was = Tactics.dangers(pos, foe).map { it.square }
        Tactics.dangers(after, foe).firstOrNull { Tactics.value(it.piece) >= 3 && m.to in it.attackers && it.square !in was }?.let { return why("threat", it.piece) }
        if (m.piece.lowercaseChar() in "nb" && sees(after.board, m.to, me) >= sees(pos.board, m.from, me) + 2) return why("place", m.piece)
        return null
    }
    /** How many squares the piece on [at] reaches that are not taken by its own side. */
    private fun sees(b: CharArray, at: String, me: PieceColor): Int { val i = BoardFen.index(at)
        return (0 until 64).count { t -> t != i && (b[t] == ' ' || pieceColor(b[t]) != me) && i in Threats.attackers(b, t, me) } }

    /** One of the three words, for [m] of the other side: a check, a capture, a threat, or null. */
    fun word(pos: ChessPosition, m: ChessMove): String? = when {
        runCatching { pos.play(m).inCheck }.getOrDefault(false) -> "word_check"
        m.captured != null -> "word_take"
        else -> of(pos, m)?.split(':')?.get(1)?.takeIf { it in listOf("fork", "pin", "threat") }?.let { "word_threat" }
    }
}
