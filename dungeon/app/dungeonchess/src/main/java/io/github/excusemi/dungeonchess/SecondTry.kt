package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.pieceColor

/**
 * Your own big mistake as a question (REPLAY.md, Find a better move; owner 2026-12-30: nothing to set up on the board): [before] it, what you [played] and the [best] move.
 * Any move that is clearly better counts. No Android in here; [answer] is not for the screen's thread.
 */
class SecondTry(val before: ChessPosition, val played: ChessMove, val best: ChessMove, private val taken: String? = null, /** How [best] goes on, itself first. */ private val line: List<ChessMove> = listOf(best)) {
    /** [nearly]: better than what was played, but not enough. [why]: a reason as [Why] gives it, or "bad:..." for what goes wrong; null: nothing that is sure. [line]: [move] and how it goes on. */
    data class Answer(val move: ChessMove, val good: Boolean, val nearly: Boolean, val why: String?, val line: List<ChessMove>, /** [good], but the best is worth clearly more. */ val more: Boolean = false) {
        /** What the other side does then, when that is the reason. */
        val reply get() = line.getOrNull(1)?.takeIf { !good && why != null }
        /** The word behind [why], if it has one. */
        var idea: Idea? = null; internal set
    }
    private var ends: Pair<Float, Float>? = null
    private fun after(m: ChessMove, j: Judge) = j.look(before.play(m), Replay.LONG)
    /** What the best move and the one that was played are worth, by the same judge as the answer. */
    fun ready(j: Judge): Pair<Float, Float> = ends ?: (1 - after(best, j).score to 1 - after(played, j).score).also { ends = it }

    fun answer(m: ChessMove, j: Judge): Answer = judged(m, j).also { a -> a.idea = a.reply?.let { Idea.of(before.play(m), it, a.why) } ?: if (a.good) Idea.of(before, m, a.why) else null }
    private fun judged(m: ChessMove, j: Judge): Answer {
        if (m.uci == best.uci) return Answer(m, true, false, Why.strong(Why.of(before, m, taken)), line)
        val (top, low) = ready(j); val a = after(m, j); val worth = 1 - a.score; val all = listOf(m) + a.line.take(Replay.MORE)
        val good = m.uci != played.uci && worth >= top - LESS && worth - low >= PART * (top - low)
        return Answer(m, good, !good && m.uci != played.uci && worth - low >= maxOf(SOME, (top - low) / 3), if (good) Why.strong(Why.of(before, m, taken)) else a.line.firstOrNull()?.let { wrong(before, m, it) }, all, good && pawns(top) - pawns(worth) > CLOSE)
    }
    /** What to look for, without giving the move or the pattern away: "win" (to win the game), "gain", "king" (the move allowed mate), "danger" (a piece was attacked already), "gave" (the move itself lost it), or "look" when nothing is sure. Not for the screen's thread. */
    fun goal(j: Judge): String {
        val w = Why.strong(Why.of(before, best, taken))?.split(':')?.get(1); if (w == "mate" || w == "mate_two") return "win"
        val bad = after(played, j).line.firstOrNull()?.let { wrong(before, played, it) }
        return when { bad == "bad:mate" -> "king"; w != null && w != "save" -> "gain"; w == "save" -> "danger"; bad != null -> "gave"; else -> "look" }
    }

    companion object {
        /** What [reply] does to somebody who played [m]: only what the rules can prove. */
        fun wrong(before: ChessPosition, m: ChessMove, reply: ChessMove): String? = runCatching {
            val p = before.play(m); if (p.play(reply).isCheckmate) return@runCatching "bad:mate"
            // A trade is no loss: what the move itself took counts.
            reply.captured?.let { c -> if (Tactics.outcome(p, reply) - (m.captured?.let(Tactics::value) ?: 0) >= 1) return@runCatching "bad:take:${c.lowercaseChar()}" }
            when (Why.of(p, reply, m.captureSquare)) { "why:fork" -> "bad:fork"; "why:skewer" -> "bad:skewer"; else -> null }
        }.getOrNull()
        /** So much less than the best is still good, when it also keeps this [PART] of what was lost. [SOME]: worth calling better. */
        private const val LESS = 0.1f; private const val PART = 0.6f; private const val SOME = 0.05f
        /** So many pawns less than the best is as good as the best. Where the game is nearly lost a chance to win says too little: there a useless move costs almost nothing. */
        private const val CLOSE = 0.6f
        private fun pawns(s: Float) = s.coerceIn(0.001f, 0.999f).let { kotlin.math.ln(it / (1 - it)) / 0.368f }
        /** Where no program that calculates runs: the network's own idea of the position. */
        fun guess(e: Engine, rules: Rules) = object : Judge {
            override val name = ""
            override fun look(p: ChessPosition, nodes: Int): Judge.Look { if (p.isCheckmate) return Judge.Look(0f, emptyList()); if (p.legalMoves.isEmpty()) return Judge.Look(.5f, emptyList())
                if (p.legalMoves.any { p.play(it).isCheckmate }) return Judge.Look(1f, listOf(p.legalMoves.first { p.play(it).isCheckmate }))
                return e.analyze(p, rules.evalElo).let { Judge.Look(it.expected, listOfNotNull(it.best)) } }
            override fun close() {}
        }
    }
}

/** A finger on the drawn board for one move from [pos]: tap a piece and then its square, or drag it. */
class TryHand(private val pos: ChessPosition) {
    var board: CharArray = pos.board.copyOf(); private set
    var held: Int? = null; private set
    val piece get() = held?.let { pos.board[it] } ?: ' '
    private var fresh = false
    private fun lift(i: Int) { board = pos.board.copyOf().also { it[i] = ' ' }; held = i; fresh = true }
    private fun back() { board = pos.board.copyOf(); held = null }
    /** To the king's square or, castling, to the rook's. A pawn becomes a queen. */
    private fun move(to: String): ChessMove? = held?.let { h -> val from = BoardFen.square(h); pos.legalMoves.filter { it.from == from && (it.to == to || it.rook == to) }.sortedWith(compareBy({ it.rook != null }, { it.promotion?.lowercaseChar() != 'q' })).firstOrNull() }
    /** True: a piece is in the hand. */
    fun down(sq: String): Boolean {
        val i = BoardFen.index(sq); val mine = pos.board[i] != ' ' && pieceColor(pos.board[i]) == pos.sideToMove
        if (held == null) { if (!mine) return false; lift(i) } else if (i != held && mine && move(sq) == null) lift(i)
        return true
    }
    /** The move that was made, if it is one. */
    fun up(sq: String?, dragged: Boolean): ChessMove? {
        val was = fresh; fresh = false; val h = held ?: return null
        if (sq != null && BoardFen.index(sq) == h) { if (dragged || !was) back(); return null }
        val m = sq?.let(::move); back(); return m
    }
}
