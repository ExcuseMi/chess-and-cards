package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/**
 * Not a test: what the Advisor, the Three Doors, the Fox and the review say, before (0.7.2) and now, on positions from games of the
 * real Maia against itself. Another engine judges the lines afterwards (dungeon/tools/advice.py). Arguments: first seed, last seed, file.
 */
object AdviceStats {
    private const val START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    /** The doors of 0.7.2. */
    private fun oldDoors(pos: ChessPosition, best: ChessMove, ranked: List<ChessMove>, value: (ChessMove) -> Float): Pair<List<ChessMove>, Int>? {
        val rest = ranked.filter { it.uci != best.uci && it.to != best.to && it.promotion.let { p -> p == null || p.lowercaseChar() == 'q' } }
        val safe = rest.take(24).filter { CardSense.safe(pos, it) }.ifEmpty { rest }
        val near = (safe.distinctBy { it.from }.filter { it.from != best.from } + safe + rest).distinctBy { it.uci }.take(5); if (near.size < 2) return null
        val all = (listOf(best) + near).map { it to value(it) }; val top = all.maxByOrNull { it.second }!!
        val others = all.filter { it !== top }.sortedBy { if (top.second - it.second >= 0.02f) 0f else 1 + it.second }.map { it.first }
        val b = others.firstOrNull { it.from != top.first.from && it.to != top.first.to } ?: others[0]; val left = others.filter { it !== b }
        val c = left.firstOrNull { it.from != top.first.from && it.from != b.from && it.to != b.to && it.to != top.first.to } ?: left.firstOrNull { it.from != top.first.from && it.from != b.from } ?: left[0]
        val three = listOf(top.first, b, c).sortedBy { it.to }; return three to three.indexOf(top.first)
    }
    @JvmStatic fun main(args: Array<String>) {
        val r = Rules.parse(File(System.getProperty("rules.json")).readText()); val maia = Maia(MaiaTest.JvmNet(File(System.getProperty("maia")), 1)); val out = File(args[2])
        val seen = HashMap<String, Analysis>(); var asked = 0
        fun an(p: ChessPosition, e: Int) = seen.getOrPut("$e ${p.fen}") { asked++; maia.analyze(p, e) }
        fun likely(p: ChessPosition, a: Analysis) = a.moves.map { it.first }.take(20).firstOrNull { Tactics.blunderLoss(p, it, 2) == 0 } ?: a.best!!
        for (seed in args[0].toInt()..args[1].toInt()) {
            val rnd = Random(seed); val elo = listOf(600, 800, 1200)[seed % 3]; val strongElo = maxOf(elo + r.hintEloBonus, r.hintEloMin)
            var p = ChessPosition.fromFen(START); var had = 0; var last = ""; var ply = 0
            while (ply++ < 90 && p.legalMoves.isNotEmpty()) {
                val own = an(p, elo)
                if (ply > 5 && ply % 3 == 0 && p.legalMoves.size > 3) {
                    seen.clear(); val strong = an(p, strongElo); val ranked = own.moves.map { it.first }
                    fun v(m: ChessMove) = p.play(m).let { if (it.legalMoves.isEmpty()) (if (it.isCheckmate) 1f else 0.5f) else 1 - an(it, r.evalElo).expected }
                    fun run(f: () -> Unit): Pair<Int, Double> { val keep = seen.keys.toSet(); val n = asked; val t = System.nanoTime(); f(); val ms = (System.nanoTime() - t) / 1e6; val k = asked - n; seen.keys.retainAll(keep); return k to ms }
                    var od: Pair<List<ChessMove>, Int>? = null; var nd = od; var na: ChessMove? = null; var c: Hunt.Catch? = null; val old = likely(p, strong)
                    val advice = Advice(r) { if (it.legalMoves.isEmpty()) Analysis(emptyList(), if (it.isCheckmate) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)) else an(it, r.evalElo) }
                    val tc = run { c = Hunt.find(p, had) }
                    val tb = run { Advice(r) { an(it, r.evalElo) }.best(p, had, strong) }
                    val to = run { od = oldDoors(p, old, ranked, ::v) }; val tn = run { nd = advice.doors(p, had, strong, ranked) }; na = advice.best(p, had, strong)
                    val now1900 = an(p, r.evalElo)
                    val k = advice.catch(p, had)
                    out.appendText(JSONObject().put("fen", p.fen).put("elo", elo).put("last", last).put("had", had).put("catch", k?.move?.uci ?: "").put("kind", k?.kind?.name ?: "").put("raw", c?.move?.uci ?: "")
                        .put("old", JSONObject().put("advisor", old.uci).put("doors", od?.let { JSONArray(it.first.map { m -> m.uci }) } ?: JSONObject.NULL).put("best", od?.let { it.first[it.second].uci } ?: "").put("review", likely(p, now1900).uci))
                        .put("new", JSONObject().put("advisor", na!!.uci).put("doors", nd?.let { JSONArray(it.first.map { m -> m.uci }) } ?: JSONObject.NULL).put("best", nd?.let { it.first[it.second].uci } ?: "").put("review", advice.best(p, had, now1900).uci))
                        .put("lunch", CardSense.lunch(p)?.uci ?: "").put("fork", CardSense.fork(p)?.move?.uci ?: "").put("guard", k?.let { Tactics.blunderLoss(p, it.move, r.guardLossPawns) } ?: 0)
                        .put("ms", JSONObject().put("find", tc.second).put("best", tb.second).put("bestNet", tb.first).put("oldDoors", to.second).put("oldNet", to.first).put("newDoors", tn.second).put("newNet", tn.first)).toString() + "\n")
                }
                val m = own.sample(rnd)!!; had = Tactics.material(p.board, p.sideToMove.opposite); last = m.to; p = p.play(m)
            }
        }
    }
}
