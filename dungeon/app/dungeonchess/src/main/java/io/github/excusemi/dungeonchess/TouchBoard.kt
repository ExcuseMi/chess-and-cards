package io.github.excusemi.dungeonchess

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.OtbPhase
import io.github.excusemi.evo.chesscore.pieceColor

/** The drawn board as a board like any other (dungeon/BOARD-LAYER.md): always there, and it says how the pieces stand. The lights are on the screen already. */
private class TouchWire : BoardLink.Wire, BoardLink.Timer {
    private val main = Handler(Looper.getMainLooper())
    val link = BoardLink(this, this) { s -> LedLog.note(System.currentTimeMillis(), s) }
    override val now get() = SystemClock.uptimeMillis()
    override fun after(ms: Long, what: Runnable) { main.postDelayed(what, ms) }
    override fun cancel(what: Runnable) = main.removeCallbacks(what)
    override fun bind(): Boolean { main.post { link.connected() }; return true }
    override fun unbind() {}
    override fun register(): String? = null
    override fun unregister() {}
    override fun lights(f: LedFrame, kind: String, who: String) {}
    override fun give() {}
    companion object { fun make() = TouchWire().link }
}

class TouchBoard(context: Context, onConnected: (Boolean) -> Unit) : AidlBoard(context, TOUCH, onConnected) {
    /** The pieces stand like this now. */
    fun pieces(placement: String) = stand(placement)
    override fun show(frame: LedFrame, quick: Boolean) {}
    companion object { fun link() = TouchWire.make() }
}

/**
 * The hand on the drawn board: tap a piece and then its square, or drag it. It only makes positions ([say]), as hands on a real board do; the game finds the move in them.
 * What a person has to do by hand on a real board (setting up, the opponent's move, taking back) it does by itself ([follow]). No Android in here.
 */
class TouchHand(private val say: (String) -> Unit) {
    var board = CharArray(64) { ' ' }; private set
    /** The square of the piece in the hand, and the piece. */
    var up: Int? = null; private set
    var piece = ' '; private set
    private var fresh = false
    private var goal: String? = null; private var goalAt = 0L

    private fun tell() = say(BoardFen.compress(board))
    private fun lift(i: Int) { up = i; piece = board[i]; board = board.copyOf().also { it[i] = ' ' }; fresh = true; tell() }
    private fun putBack() { val i = up ?: return; board = board.copyOf().also { it[i] = piece }; up = null; tell() }
    private fun set(placement: String) { up = null; board = BoardFen.expand(BoardFen.boardOnly(placement)) ?: return; tell() }
    private fun stood(): CharArray = up?.let { i -> board.copyOf().also { it[i] = piece } } ?: board

    /** A pawn that became something else stands there as a pawn until it is chosen. */
    private fun same(dg: DungeonGame) = dg.game.position.board.let { p -> val b = stood(); (0 until 64).all { b[it] == p[it] } }
    /** Somebody may touch the pieces now: it is a person's turn and the board stands right. */
    fun may(dg: DungeonGame) = dg.ended == null && !dg.paused && dg.game.phase == OtbPhase.PLAYING && !dg.isBot(dg.sideToMove) && dg.carry == null && same(dg)

    private fun move(dg: DungeonGame, to: String): List<ChessMove> = up?.let { u -> val from = BoardFen.square(u); dg.game.options.filter { it.from == from && (it.to == to || it.rook == to) }.sortedBy { it.rook != null } }.orEmpty()

    /** A finger comes down on [sq]. True: it has a piece now, or had one. */
    fun down(sq: String, dg: DungeonGame): Boolean {
        if (!may(dg)) return false
        val i = BoardFen.index(sq); val mine = board[i] != ' ' && pieceColor(board[i]) == dg.sideToMove
        if (up == null) { if (!mine) return false; lift(i); return true }
        if (i != up && mine && move(dg, sq).isEmpty()) { putBack(); lift(i) }
        return true
    }

    /** And goes up again on [sq] (null: beside the board); [dragged]: it took the piece along. */
    fun up(sq: String?, dragged: Boolean, dg: DungeonGame) {
        val from = up ?: return; val i = sq?.let(BoardFen::index); val was = fresh; fresh = false
        if (i == from) { if (dragged || !was) putBack(); return }
        val m = (if (sq == null || !may(dg)) emptyList() else move(dg, sq)).firstOrNull() ?: run { putBack(); return }
        // The rook, and the pawn taken in passing, go along by themselves; what a pawn becomes is asked on the screen.
        val b = BoardFen.expand(BoardFen.boardOnly(m.fenAfter)) ?: return; if (m.promotion != null) b[i!!] = piece
        board = b; up = null; tell()
    }

    /** Lets go of everything, for instance when a real board takes over. */
    fun start(dg: DungeonGame) { goal = null; set(if (dg.game.phase == OtbPhase.SETUP) dg.game.wanted else dg.game.position.placement) }

    /** What the game waits for, after a moment to see it. The ways the pieces go, to be drawn; null: nothing changed. */
    fun follow(dg: DungeonGame, now: Long): List<Pair<String, String>>? {
        if (up != null && !may(dg)) putBack()
        if (up != null || dg.paused) return null
        val g = dg.game; val m = dg.carry?.first
        val want = when {
            dg.ended != null -> null
            g.phase == OtbPhase.SETUP -> g.wanted
            m != null -> BoardFen.boardOnly(m.fenAfter)
            g.setupDifferences.isNotEmpty() || g.illegal != null -> g.position.placement
            // The piece that was chosen takes the place of the pawn.
            g.lastMove?.move?.promotion != null && dg.promotionChosen && !same(dg) -> g.position.placement
            else -> null
        }?.takeIf { it != BoardFen.compress(board) }
        if (want != goal) { goal = want; goalAt = now }
        if (want == null || now - goalAt < (if (m != null) SEE_MS else SOON_MS)) return null
        set(want); goal = null
        if (m == null) return emptyList()
        return listOfNotNull(m.from to m.to, m.rookFrom?.let { it to m.rookTo!! }).filter { it.first != it.second }
    }

    companion object { const val SEE_MS = 700L; const val SOON_MS = 250L }
}
