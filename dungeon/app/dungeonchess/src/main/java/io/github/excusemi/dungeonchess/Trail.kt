package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BattleCards
import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.Led
import kotlin.math.abs
import kotlin.math.sign

/**
 * After a move one light runs once from the start square to the end square with a short tail, then the board looks as always. A long way goes two squares a step: fewer pictures, not faster ones.
 */
class Trail(val squares: List<Int>, private val blue: Boolean, val start: Long, private val stepMs: Long = LedTiming.TRAIL_STEP_MS) {
    /** Where the head is at each step, as indexes in [squares]. */
    private val heads = (if (squares.size > LONG) squares.indices step 2 else squares.indices step 1).toList().let { if (it.last() == squares.lastIndex) it else it + squares.lastIndex }
    val steps get() = heads.size
    val lastsMs get() = steps * stepMs
    fun step(now: Long) = ((now - start).coerceAtLeast(0) / stepMs).toInt()
    fun running(now: Long) = step(now) < steps

    /** Colours of step [k]: the head, and dimmer what it passed since the step before. */
    fun lit(k: Int): Map<Int, Int> {
        val h = heads.getOrNull(k) ?: return emptyMap()
        val from = if (k == 0) h else heads[k - 1]
        return (from until h).associate { squares[it] to shade(LedTiming.LOW) } + (squares[h] to shade(1f))
    }
    private fun shade(f: Float) = (if (blue) Meaning.HIS_MOVE else Meaning.YOURS).dim(f)

    companion object {
        /** More squares than this: two at a time. */
        private const val LONG = 5

        /** Two jumps of the card Haste: over the square between. */
        fun path(m: ChessMove): List<Int> = if (m.card == BattleCards.TELEPORT || m.card == BattleCards.BUNNY) listOf(BoardFen.index(m.from), BoardFen.index(m.to)) else m.via?.takeIf { m.piece.lowercaseChar() == 'n' }?.let { path(m.from, it) + path(it, m.to).drop(1) } ?: path(m.from, m.to)

        /** The squares a piece passes: a straight line, or for a knight two along (Pegasus: three) and one aside. Castling is the king's path. */
        fun path(from: String, to: String): List<Int> {
            val a = BoardFen.index(from); val b = BoardFen.index(to)
            val df = b % 8 - a % 8; val dr = b / 8 - a / 8
            val out = mutableListOf(a)
            if (df == 0 || dr == 0 || abs(df) == abs(dr)) for (k in 1..maxOf(abs(df), abs(dr))) out += a + k * (df.sign + 8 * dr.sign)
            else {
                val long = if (abs(df) > abs(dr)) df.sign else 8 * dr.sign
                for (k in 1..maxOf(abs(df), abs(dr))) out += a + k * long; out += b
            }
            return out
        }
    }
}

/**
 * A move that the hands still have to do, for the other side or the second half of the player's own castling (V062): it stays
 * on the board until every piece stands. The start blinks, the squares between are soft, the end is bright, and every
 * [LedTiming.WAY_EVERY_MS] a light runs along it. Castling is two ways at once, both blue. All of it follows from
 * what stands on the board, so the order of the hands does not matter and a piece that goes back brings its light back.
 */
class Way(val move: ChessMove, private val before: CharArray, val start: Long) {
    private val after = BoardFen.expand(move.placementAfter)!!
    private val taken = move.captured?.let { BoardFen.index(move.captureSquare ?: move.to) } ?: -1
    private class Leg(val squares: List<Int>, val color: Int) { val run = Trail(squares, true, 0); val from get() = squares.first(); val to get() = squares.last() }
    private val legs: List<Leg> = if (move.castle) listOf(Leg(Trail.path(move.from, move.to), BLUE), Leg(Trail.path(move.rookFrom!!, move.rookTo!!), ROOK)).filter { it.from != it.to } else listOf(Leg(Trail.path(move), BLUE))
    /** Where king and rook stand after castling. */
    val ends get() = if (move.castle) listOf(BoardFen.index(move.to), BoardFen.index(move.rookTo!!)) else legs.map { it.to }

    private fun isAfter(have: CharArray, i: Int) = have[i] == after[i] || move.promotion != null && i == BoardFen.index(move.to) && have[i] != ' ' && have[i].isUpperCase() == after[i].isUpperCase() && i != taken
    /** Whether [have] is somewhere between before and after: every square as it was, as it will be, or empty meanwhile. */
    fun inside(have: CharArray) = (0 until 64).all { have[it] == before[it] || before[it] != after[it] && (have[it] == ' ' || isAfter(have, it)) }
    fun begun(have: CharArray) = !have.contentEquals(before)
    private fun step(now: Long) = ((now - start).coerceAtLeast(0) % LedTiming.WAY_EVERY_MS / LedTiming.TRAIL_STEP_MS).toInt()
    fun running(now: Long) = step(now) < legs.maxOf { it.run.steps }

    fun lights(now: Long, have: CharArray, c: IntArray) {
        val left = legs.filter { !(have[it.from] == after[it.from] && isAfter(have, it.to)) }; val run = running(now)
        for (l in left) for (i in l.squares.drop(1).dropLast(1)) if (legs.none { it !== l && (it.to == i || it.from == i) }) c[i] = soft(l.color)
        for (l in left) { c[l.to] = l.color; if (have[l.from] == before[l.from]) c[l.from] = if (run || LedTiming.on(now)) l.color else 0 else if (legs.none { it !== l && it.to == l.from }) c[l.from] = 0 }
        // Freestyle: king and rook that change places are both to be picked up.
        for (l in left) if (have[l.from] == before[l.from] && legs.any { it !== l && it.to == l.from }) c[l.from] = if (run || LedTiming.on(now)) l.color else 0
        // The running light is as bright as the end square. It goes over the other piece's squares and leaves them as they were.
        if (run) for (l in left) for ((i, v) in l.run.lit(step(now))) if (i != l.from || have[i] == before[i]) { val first = v and 0xFF >= 250; if (first || legs.none { it !== l && it.to == i }) c[i] = if (first) head(l.color) else l.color }
        // What has to be taken off is no part of the way.
        if (taken >= 0 && have[taken] == before[taken]) c[taken] = Status.TAKE.color
    }

    /** The answer stands there already: blue is only what still has to be taken off. */
    fun leftovers(have: CharArray, c: IntArray) { for (i in legs.map { it.from } + taken) if (i >= 0 && have[i] == before[i] && after[i] == ' ') c[i] = if (i == taken) Status.TAKE.color else Status.BOT_MOVE.color }

    companion object {
        val BLUE = Status.BOT_TO.color
        /** The rook's way and the running lights: the same blue to the eye, so that a light can be traced back. */
        val ROOK = Meaning.HIS_MOVE.nuance(4)
        fun head(c: Int) = Meaning.HIS_MOVE.nuance(if (c == ROOK) 6 else 5)
        fun soft(c: Int, k: Float = LedTiming.WAY_SOFT) = Led.rgb(((c shr 16 and 255) * k).toInt(), ((c shr 8 and 255) * k).toInt(), ((c and 255) * k).toInt())
    }
}

/**
 * Moves of the opening book on the board: they take turns, each with its start, its way and the square it goes to,
 * all in white: one move at a time, so no colour has to say which is which. The light runs along each of them once; after that
 * a turn is one new picture, and a single move just stays: the board can flash when it gets many pictures (owner, 0.9).
 * Three Choices (`all`): the three stay together, start and end, each in its own colour ([Colors.door]), as on the signs of the frogs.
 * In white h2-h3 and Nf3-h4 looked like one long move, soft light is as bright as full light on the real board (owner, 2026-12-29).
 * A square that belongs to two of them changes slowly between their colours ([SHARE_MS]); it is never dark, so it is not the blinking of "pick this up".
 */
object DoorLights {
    const val TURN_MS = 4000L
    /** Which of the [open] doors has its turn, [age] after they opened. */
    fun turn(open: List<Int>, age: Long) = open[(age.coerceAtLeast(0) / TURN_MS % open.size).toInt()]
    private fun run(m: ChessMove) = Trail(Trail.path(m), true, 0)
    /** The best one, after the move: start and end green, the way between softer. */
    fun best(m: ChessMove): Map<Int, Int> = Trail.path(m).let { p -> p.associateWith { if (it == p.first() || it == p.last()) Status.HINT_MOVE.color else Way.soft(Status.HINT_MOVE.color) } }
    /** How long a shared square has one of its colours. */
    const val SHARE_MS = 1500L
    fun running(moves: List<ChessMove>, open: List<Int>, age: Long, all: Boolean = false) = !(all && open.size > 1) && age.coerceAtLeast(0).let { it / TURN_MS < open.size && it % TURN_MS < run(moves[turn(open, it)]).lastsMs }
    fun lights(moves: List<ChessMove>, open: List<Int>, age: Long, all: Boolean = false): Map<Int, Int> {
        val out = HashMap<Int, Int>()
        if (all && open.size > 1) {
            val whose = LinkedHashMap<Int, MutableList<Int>>(); for (i in open) for (s in Trail.path(moves[i]).let { listOf(it.first(), it.last()) }) whose.getOrPut(s) { ArrayList() } += i
            for ((s, l) in whose) out[s] = Colors.door(l[(age.coerceAtLeast(0) / SHARE_MS % l.size).toInt()]); return out
        }
        val now = turn(open, age); val m = moves[now]; val color = if (all) Colors.door(now) else Status.LIFTED.color; val r = run(m)
        for (i in r.squares.drop(1).dropLast(1)) out[i] = Way.soft(color)
        out[r.squares.first()] = color; out[r.squares.last()] = color
        val at = age.coerceAtLeast(0) % TURN_MS
        if (running(moves, open, age)) for ((i, v) in r.lit(r.step(at))) if (i != r.squares.first() && v and 0xFF >= 250) out[i] = color
        return out
    }
}
