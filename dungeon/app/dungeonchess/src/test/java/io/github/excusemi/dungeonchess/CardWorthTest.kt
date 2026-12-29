package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessMove
import io.github.excusemi.evo.chesscore.ChessPosition
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * What each card is worth for a player of 800 (CARDS-V3: per gem within a factor two of the Advisor): the expected score,
 * judged at 1900, of the move played with the card minus that of the move without it. Slow: only with CARD_WORTH=<positions>.
 */
class CardWorthTest {
    @Test fun perGem() {
        val n = System.getenv("CARD_WORTH")?.toInt() ?: return
        val maia = Maia(MaiaTest.JvmNet(File(System.getProperty("maia.dir") ?: "../../../maia", "maia3-5m.onnx")))
        val rnd = Random(7); val r = Rules(); val me = System.getenv("CARD_ELO")?.toInt() ?: 800
        fun an(p: ChessPosition, elo: Int = me) = maia.analyze(p, elo)
        fun value(p: ChessPosition, m: ChessMove) = p.play(m).let { a -> if (a.isCheckmate) 1f else if (a.legalMoves.isEmpty()) 0.5f else 1 - an(a, 1900).expected }
        val gain = LinkedHashMap<String, MutableList<Double>>(); fun add(k: String, v: Number) { gain.getOrPut(k) { ArrayList() } += v.toDouble() }
        var seen = 0; var turns = 0; var springs = 0; var right = 0; var doorN = 0; var changed = 0; var aimN = 0; var aimed = 0
        while (seen < n) {
            var p = ChessPosition.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"); var had = 0; var ply = 0
            while (ply++ < 90 && p.legalMoves.isNotEmpty() && seen < n) {
                val a = an(p); val own = a.sample(rnd)!!
                // Always one side's view; every third own turn is measured.
                if (ply > 4 && ply % 2 == 1) {
                    turns++
                    val lost0 = value(p, own)
                    Hunt.find(p, had).let { c -> if (c != null) { springs++; add("ambush", value(p, c.move) - lost0)
                        // The fox shows only the target, not the piece: she plays the first move that comes to mind and takes, attacks or checks it; none: her own move.
                        val her = p.sideToMove; val aims = a.moves.map { it.first }.firstOrNull { m -> m.to in c.targets || p.play(m).let { x -> if (x.inCheck) x.kingSquare(her.opposite) in c.targets else CardSense.forSide(x, her)?.legalMoves?.any { it.from == m.to && it.to in c.targets } == true } }
                        aimN++; if (aims?.uci == c.move.uci) aimed++
                        add("ambush (sees the target)", value(p, aims ?: own) - lost0) } }
                    if (ply % 6 == 5 && p.legalMoves.size >= 3) {
                        seen++
                        val strong = an(p, 1500); val best = strong.moves.map { it.first }.take(20).firstOrNull { Tactics.blunderLoss(p, it, 2) == 0 } ?: strong.best!!
                        val piece = a.moves.firstOrNull { it.first.from == best.from }!!.first
                        add("advisor", 0.45 * (value(p, piece) - lost0) + 0.55 * (value(p, best) - lost0))
                        Hunt.doors(p, best, a.moves.map { it.first }) { value(p, it) }?.let { (l, i) ->
                            val pick = a.moves.map { it.first }.first { m -> l.any { it.uci == m.uci } }; doorN++; if (pick.uci == l[i].uci) right++
                            add("three_doors", value(p, pick) - lost0)
                        }
                        // Spy: of three moves that come to mind she takes the one after which the shown move hurts least.
                        CardSense.forSide(p, p.sideToMove.opposite)?.takeIf { !p.inCheck && it.legalMoves.isNotEmpty() }?.let { q ->
                            val plan = an(q).sample(rnd)!!; val ideas = (listOf(own) + List(3) { a.sample(rnd)!! }).distinctBy { it.uci }
                            fun after(m: ChessMove): Float { val x = p.play(m); val y = x.move(plan.uci) ?: return 1 - an(x).expected; val z = x.play(y); return if (z.legalMoves.isEmpty()) 0f else an(z).expected }
                            add("spy", value(p, ideas.maxByOrNull(::after)!!) - lost0)
                        }
                        // Crystal Ball: she takes the move back when the answer makes it worse than she thought.
                        val x = p.play(own)
                        if (x.legalMoves.isNotEmpty()) {
                            val z = x.play(an(x).sample(rnd)!!); val then = if (z.legalMoves.isEmpty()) 0f else an(z).expected
                            for (gap in listOf(0.08f, 0.12f)) {
                                val m = if (then < a.expected - gap) { if (gap == 0.08f) changed++; a.moves.map { it.first }.first { it.uci != own.uci } } else own
                                add("crystal_ball ($gap)", value(p, m) - lost0)
                            }
                        }
                        // Shield, one turn of three: warned for a pawn (and with the normal guard for three).
                        fun guarded(lim: Int): Float { val bad = Tactics.blunderLoss(p, own, lim) > 0 && value(p, own) < an(p, 1900).expected - 0.03f; return if (!bad) lost0 else value(p, a.moves.map { it.first }.take(10).firstOrNull { Tactics.blunderLoss(p, it, lim) == 0 } ?: own) }
                        add("shield (no guard help)", 3 * (guarded(1) - lost0)); add("shield (beside the guard)", 3 * (guarded(1) - guarded(3)))
                    }
                }
                had = Tactics.material(p.board, p.sideToMove.opposite); p = p.play(own)
            }
        }
        val out = StringBuilder("player $me, the target alone leads to the fox's move ${"%.0f".format(100.0 * aimed / maxOf(1, aimN))}%\n$seen positions, $turns own turns; the fox springs in ${"%.0f".format(100.0 * springs / turns)}% of the turns; the right door ${"%.0f".format(100.0 * right / doorN)}%; ball: taken back ${"%.0f".format(100.0 * changed / seen)}%\n")
        for ((k, v) in gain) { val m = v.average(); val sd = Math.sqrt(v.map { (it - m) * (it - m) }.average() / v.size)
            val id = k.substringBefore(' '); val price = r.cost(CardType.entries.first { it.id == id }).toDouble() - (if (id == "advisor") 0.05 * 4 else 0.0)
            out.append("%-28s %+.3f (+-%.3f) for %.1f gems: %.3f a gem\n".format(k, m, sd, price, m / price)) }
        println(out); File("build/card-worth.txt").writeText(out.toString())
    }
}
