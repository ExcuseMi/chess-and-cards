package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.BoardFenStabilityBuffer
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.pieceColor

/**
 * Helps putting the pieces on [target] one kind at a time, for both colours together. Pieces placed early or in any
 * other order count too. A square that was right stays right for [HOLD_MS], so a hand over the board does not make it jump.
 */
class SetupGuide(target: String = START) {
    enum class Alarm(val key: String) { SIDES("setup_sides"), ROYALS_WHITE("setup_royals_w"), ROYALS_BLACK("setup_royals_b"), ROYALS("setup_royals") }

    /** What to do now: [kind] (lower case) or null when only [extra] pieces are left; [put] squares still open, [lift] pieces of that kind standing elsewhere, [wrong] of [put] with another piece on it. */
    data class Step(val kind: Char?, val put: List<Int>, val lift: List<Int>, val wrong: List<Int>, val extra: List<Int>, val alarm: Alarm?, val done: Boolean, val key: String) {
        val left get() = if (kind != null) put.size else extra.size
        /** The sentence for it; [lit]: the board shows its lights, so their colours can be named. */
        fun line(lit: Boolean) = if (lit && kind != null && alarm == null && lift.isNotEmpty()) "setup_move" else if (!lit && key == "setup_extra") "setup_extra_dark" else key
    }

    private val goal = BoardFen.expand(target)!!
    private val isStart = target == START
    private val buffer = BoardFenStabilityBuffer(2)
    private var board = CharArray(64) { ' ' }
    /** The board was read at least once. */
    var seen = false; private set
    private val good = BooleanArray(64) { goal[it] == ' ' }
    private val badSince = LongArray(64) { -1 }
    var step: Step = compute(null); private set

    /** A reading of the board. */
    fun read(placement: String, now: Long) {
        val p = buffer.add(BoardFen.boardOnly(placement)) ?: return tick(now)
        board = BoardFen.expand(p) ?: return
        if (!seen) { seen = true; for (i in 0 until 64) good[i] = board[i] == goal[i] }
        tick(now)
    }

    fun tick(now: Long) {
        for (i in 0 until 64) when {
            board[i] == goal[i] -> { good[i] = true; badSince[i] = -1 }
            !good[i] -> {}
            badSince[i] < 0 -> badSince[i] = now
            now - badSince[i] >= HOLD_MS -> good[i] = false
        }
        step = compute(step)
    }

    private fun compute(before: Step?): Step {
        val done = seen && (0 until 64).all { board[it] == goal[it] }
        val open = (0 until 64).filter { !good[it] }
        // Something just changed and is not held long enough yet: say what was said.
        if (!done && open.isEmpty() && before != null) return before.copy(done = false)
        val kind = ORDER.firstOrNull { k -> open.any { goal[it].lowercaseChar() == k } }
        val put = open.filter { goal[it] != ' ' && goal[it].lowercaseChar() == kind }
        // Only as many as are asked for, in the colours asked for.
        val lift = open.filter { board[it].lowercaseChar() == kind && put.any { p -> goal[p] == board[it] } }
        val wrong = put.filter { board[it] != ' ' }
        val extra = if (kind == null) open.filter { board[it] != ' ' } else emptyList()
        val alarm = if (done) null else alarm(kind)
        return Step(kind, put, lift, wrong, extra, alarm, done, alarm?.key ?: when { done -> "setup_ready"; kind == null -> "setup_extra"; isStart -> "setup_$kind"; else -> "setup_any_$kind" })
    }

    private fun alarm(kind: Char?): Alarm? {
        if (!isStart) return null
        // The two armies stand on each other's side.
        val home = (0 until 16) + (48 until 64)
        val other = home.count { board[it] != ' ' && pieceColor(board[it]) != pieceColor(goal[it]) }
        val own = home.count { board[it] != ' ' && pieceColor(board[it]) == pieceColor(goal[it]) }
        if (other >= 6 && other > 2 * own) return Alarm.SIDES
        if (kind != 'q' && kind != 'k') return null
        fun swapped(c: PieceColor): Boolean {
            val q = if (c == PieceColor.WHITE) 'Q' else 'q'; val k = if (c == PieceColor.WHITE) 'K' else 'k'
            val qi = goal.indexOf(q); val ki = goal.indexOf(k)
            return board[qi] == k && board[ki] == q && !good[qi] && !good[ki]
        }
        val w = swapped(PieceColor.WHITE); val b = swapped(PieceColor.BLACK)
        return if (w && b) Alarm.ROYALS else if (w) Alarm.ROYALS_WHITE else if (b) Alarm.ROYALS_BLACK else null
    }

    /** Nothing blinks: a new picture only when the pieces change (the owner saw the board flicker, 0.11.0). Blue = put it here, white = pick this one up,
     * red = another piece stands here, or off the board; a soft green under every piece that stands right, in whatever order it came. */
    fun lights(): IntArray {
        val c = IntArray(64); val s = step
        if (s.done) return c
        if (seen) for (i in 0 until 64) if (good[i] && goal[i] != ' ') c[i] = RIGHT
        for (i in s.lift) c[i] = LIFT
        for (i in s.put) c[i] = if (i in s.wrong) WRONG else MISSING
        for (i in s.extra) c[i] = EXTRA
        return c
    }

    companion object {
        const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
        const val ORDER = "rnbqkp"
        const val HOLD_MS = 700L
        const val HAPPY_MS = 1250L
        /** Stands right: a fifth of the lights that ask for a piece. */
        val RIGHT = Meaning.GOOD.dim(60 / 220f)
        /** A piece is missing here: the screen shows which. [LIFT]: one of those stands here and has to go there. */
        val MISSING = Status.SETUP_MISSING.color
        val LIFT = Status.LIFTED.color
        /** Something else has to stand here; [EXTRA]: nothing. */
        val WRONG = Status.ILLEGAL.color
        val EXTRA = Status.SETUP_WRONG.color

        /** The game begins, once: a green wave from both sides to the middle, [age] ms old. */
        fun happy(age: Long): IntArray {
            val row = (age * 5 / HAPPY_MS).toInt()
            return IntArray(64) { i -> val r = minOf(i / 8, 7 - i / 8); if (r == row) Colors.BETTER else if (r == row - 1) RIGHT else 0 }
        }
    }
}

/** The lights of the page for a new game. It is often only passed on the way home: they begin when a piece moves while it is in front, never by arriving there. */
class SetupLights {
    private var guide = SetupGuide(); private var buffer = BoardFenStabilityBuffer(2); private var stands: String? = null; private var base: String? = null
    /** Somebody is setting up. */
    var on = false; private set
    val step get() = guide.step.takeIf { guide.seen }

    /** The page comes in front. */
    fun arrive() { on = false; base = stands }
    /** The board was let go: what stands there has to be read again. */
    fun forget() { guide = SetupGuide(); buffer = BoardFenStabilityBuffer(2); stands = null; arrive() }
    /** A reading of the board; [here]: the page is in front. True when the last piece came to its place. */
    fun read(placement: String, now: Long, here: Boolean): Boolean {
        val was = guide.seen && !guide.step.done
        buffer.add(BoardFen.boardOnly(placement))?.let { stands = it; if (!here || base == null) base = it else if (it != base) on = true }
        guide.read(placement, now); return was && guide.step.done && here
    }
    fun lights(now: Long): IntArray { guide.tick(now); return if (on) guide.lights() else IntArray(64) }
}
