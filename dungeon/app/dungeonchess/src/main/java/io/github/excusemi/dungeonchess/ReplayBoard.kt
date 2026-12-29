package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.BoardFenStabilityBuffer
import io.github.excusemi.evo.chesscore.ChessMove

/**
 * The real board beside Look back (REPLAY.md, The board stays calm): dark and deaf until somebody asks for it. Then it helps with the position in sight, the wrong
 * squares first, and is dark again when it stands right. One step on from there lights only that move; any other step stops it. No Android in here.
 */
class ReplayBoard {
    enum class Is { OFF, PUT, MOVE, RIGHT }
    var now = Is.OFF; private set
    val on get() = now != Is.OFF
    /** What to do while the pieces are being put up. */
    val step get() = guide?.step?.takeIf { now == Is.PUT && !it.done }
    private var guide: SetupGuide? = null; private var target = ""; private var move: ChessMove? = null; private var buffer = BoardFenStabilityBuffer(2); private var stands: String? = null

    fun help(placement: String, t: Long) { target = BoardFen.boardOnly(placement); move = null; now = Is.PUT; guide = SetupGuide(target).also { g -> stands?.let { s -> repeat(3) { g.read(s, t) } } }; look() }
    fun stop() { now = Is.OFF; guide = null; move = null }
    /** The page shows [placement]; [by]: the move that leads there, when it is one step on from what was shown. */
    fun shown(placement: String, by: ChessMove?) {
        val p = BoardFen.boardOnly(placement); if (!on || p == target) return
        if (now != Is.RIGHT || by == null) return stop()
        target = p; move = by; now = Is.MOVE; guide = null
    }
    /** A reading of the board. */
    fun read(placement: String, t: Long) { buffer.add(BoardFen.boardOnly(placement))?.let { stands = it }; if (now == Is.PUT) guide?.read(placement, t); look() }
    private fun look() { if (now == Is.PUT && guide?.step?.done == true) now = Is.RIGHT else if (now == Is.MOVE && stands == target) now = Is.RIGHT }
    /** [also]: a move that is being shown on the screen, once the pieces stand right. */
    fun lights(t: Long, also: ChessMove? = null): IntArray = when (now) {
        Is.OFF -> IntArray(64)
        Is.PUT -> { guide?.tick(t); look(); guide!!.lights() }
        Is.MOVE -> way(move!!)
        Is.RIGHT -> if (also != null) way(also) else IntArray(64)
    }
    /** In the colours of the set-up, and as calm: white = pick this one up, blue = put it here. */
    private fun way(m: ChessMove) = IntArray(64).also { it[BoardFen.index(m.from)] = SetupGuide.LIFT; it[BoardFen.index(m.to)] = SetupGuide.MISSING }
}
