package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition

/**
 * The one place that says what is best in a position: for the Advisor, the Three Choices, the Fox and the review, so that two
 * cards never contradict each other. What can be won for sure is worked out ([Hunt.find]) and goes first: the network alone
 * sometimes thinks more of a quiet move than of a free piece. Never on the screen's thread.
 * [evaluate]: the position at the level of the guard and the bar.
 */
class Advice(private val rules: Rules, private val evaluate: (ChessPosition) -> Analysis) {
    private val seen = object : LinkedHashMap<String, Hunt.Catch?>() { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Hunt.Catch?>?) = size > 8 }

    /** The mover's expected score stays about the same or gets better. */
    fun worthIt(before: ChessPosition, after: ChessPosition) = 1 - evaluate(after).expected >= evaluate(before).expected - rules.sacrificeSlack

    /** What there is to win; the same answer for everybody who asks. [had]: the material before the other's last move. */
    @Synchronized fun catch(pos: ChessPosition, had: Int): Hunt.Catch? {
        val key = pos.fen + had; if (key in seen) return seen[key]
        val t = System.nanoTime(); return runCatching { Hunt.find(pos, had) { worthIt(pos, pos.play(it)) } }.getOrNull().also { seen[key] = it; ms = (System.nanoTime() - t) / 1_000_000 }
    }
    /** How long the last calculation took, for the log. */
    @Volatile var ms = 0L; private set
    /** The fox of a continued game pointed at this before. */
    @Synchronized fun known(pos: ChessPosition, had: Int, c: Hunt.Catch) { seen[pos.fen + had] = c }

    /** The best move: the catch, else the most likely move of [strong] that loses no more than [Rules.hintMaxLossPawns]. */
    fun best(pos: ChessPosition, had: Int, strong: Analysis): ChessMove = catch(pos, had)?.move ?: likely(pos, strong)

    private fun likely(pos: ChessPosition, a: Analysis): ChessMove {
        val lim = kotlin.math.ceil(rules.hintMaxLossPawns).toInt() + 1
        val two = a.moves.asSequence().map { it.first }.take(20).filter { runCatching { Tactics.blunderLoss(pos, it, lim) == 0 }.getOrDefault(true) }.take(2).toList()
        if (two.size < 2) return two.firstOrNull() ?: a.best!!
        // What people play is not always good: after 1.f3 e5 the joke 2.Kf2 is the most likely move of strong players, and the network itself thinks little of it.
        fun value(m: ChessMove) = runCatching { pos.play(m).let { if (it.isCheckmate) 1f else 1 - evaluate(it).expected } }.getOrDefault(0f)
        return if (value(two[1]) - value(two[0]) >= JOKE) two[1] else two[0]
    }

    companion object { /** So much worse than the next likely move, as expected score. */ const val JOKE = 0.08f; const val GOOD_GAP = 0.05f; const val AGAIN_GAP = 0.15f }

    /** Second Opinion. */
    enum class Verdict { GOOD, FINE, AGAIN }
    /** [m] beside the three most likely moves of strong players; "again" only for a clear loss, or for a smaller one when the exchanges lose material too. */
    fun weigh(pos: ChessPosition, m: ChessMove): Verdict {
        fun value(x: ChessMove) = pos.play(x).let { if (it.isCheckmate) 1f else 1 - evaluate(it).expected }
        val mine = value(m); val gap = (evaluate(pos).moves.take(3).maxOfOrNull { value(it.first) } ?: mine) - mine
        val loses = gap > GOOD_GAP && runCatching { Tactics.blunderLoss(pos, m, 2) > 0 }.getOrDefault(false)
        return if (gap > AGAIN_GAP || loses) Verdict.AGAIN else if (gap <= GOOD_GAP) Verdict.GOOD else Verdict.FINE
    }

    /**
     * Three Choices: [best] and two others, and which of them it is. [ranked]: likely moves for this player first. [worth]: what Stockfish says of every move, null without it.
     * Only a move that is about the best there is may be called the best (owner, 2027-01-01: the frogs missed it, and his Shield refused both moves they showed).
     */
    fun doors(pos: ChessPosition, had: Int, strong: Analysis, ranked: List<ChessMove>, worth: Map<String, Float>? = null): Pair<List<ChessMove>, Int>? {
        val own = best(pos, had, strong); val w = worth?.takeIf { it.size == pos.legalMoves.size }; val top = w?.maxByOrNull { it.value }
        val right = if (top == null || top.value - w.getValue(own.uci) < GOOD_GAP) own else pos.legalMoves.first { it.uci == top.key }
        return Hunt.doors(pos, right, ranked) { w?.get(it.uci) ?: value(pos, it) }
    }
    private fun value(pos: ChessPosition, m: ChessMove) = pos.play(m).let { if (it.isCheckmate) 1f else 1 - evaluate(it).expected }
    /** The worst of [moves], never number [best]. */
    fun worst(pos: ChessPosition, moves: List<ChessMove>, best: Int, worth: Map<String, Float>? = null): Int? = moves.indices.filter { it != best }.minByOrNull { worth?.get(moves[it].uci) ?: value(pos, moves[it]) }
}
