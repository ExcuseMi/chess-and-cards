package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition

/**
 * A puzzle or one of your mistakes on the real board (owner, 2027-01-02: choose the screen or the board): its lights help to put the position up, then the move that is made
 * there is the answer. No Android in here; [TryHand] is the same for a finger.
 */
class RealHand {
    private val help = ReplayBoard(); private var pos: ChessPosition? = null
    private var stands: String? = null; private var since = 0L
    /** What to do while the pieces are being put up. */
    val step get() = help.step
    val asks get() = pos != null
    /** A piece that is pointed at once everything stands right. */
    var hint: String? = null

    /** The question at [p]; [by]: the move of the other side that leads there, the only thing to do when the rest stands right. */
    fun ask(p: ChessPosition, by: ChessMove?, t: Long) {
        hint = null; since = t; pos = p
        if (by != null && help.now == ReplayBoard.Is.RIGHT) help.shown(p.fen, by)
        if (help.now != ReplayBoard.Is.MOVE) help.help(p.fen, t)
    }
    /** Nothing is asked now; where the pieces stood is not forgotten. */
    fun rest() { pos = null; hint = null }
    fun stop() { rest(); help.stop() }

    fun read(placement: String, t: Long) { val p = BoardFen.boardOnly(placement); if (p != stands) { stands = p; since = t }; help.read(placement, t) }
    /** The move that was made, when it stands still for a moment: a piece that is pushed comes past other squares. */
    fun tick(t: Long): ChessMove? {
        val p = pos ?: return null; val s = stands ?: return null
        if (help.now != ReplayBoard.Is.RIGHT || t - since < HOLD || s == BoardFen.boardOnly(p.fen)) return null
        made(p, s)?.let { pos = null; return it }
        // Something stands where no move brings it: help again. Pieces that are only lifted are still in a hand.
        if (t - since >= LOST) { val b = BoardFen.expand(s); val was = BoardFen.expand(BoardFen.boardOnly(p.fen)); if (b != null && was != null && (0 until 64).any { b[it] != ' ' && b[it] != was[it] }) { val h = hint; ask(p, null, t); hint = h } }
        return null
    }
    fun lights(t: Long): IntArray = if (pos == null) IntArray(64) else help.lights(t).also { l -> if (help.now == ReplayBoard.Is.RIGHT) hint?.let { l[BoardFen.index(it)] = Meaning.GOOD.led } }

    companion object {
        const val HOLD = 600L; const val LOST = 3000L
        /** The move from [p] to the pieces [s]; a pawn that is left on the last row is a queen. */
        fun made(p: ChessPosition, s: String): ChessMove? {
            p.legalMoves.firstOrNull { BoardFen.boardOnly(it.fenAfter) == s }?.let { return it }
            return p.legalMoves.firstOrNull { m -> m.promotion?.lowercaseChar() == 'q' && BoardFen.expand(BoardFen.boardOnly(m.fenAfter))!!.let { b -> b[BoardFen.index(m.to)] = m.piece; BoardFen.compress(b) == s } }
        }
        /** Puzzles and mistakes start on the screen; this is their own choice, next to that of a game. */
        fun chosen(c: android.content.Context) = c.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).getBoolean("train_board", false)
        fun choose(c: android.content.Context, on: Boolean) = c.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit().putBoolean("train_board", on).apply()
    }
}
