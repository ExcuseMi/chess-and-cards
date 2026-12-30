package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.PipedReader
import java.io.PipedWriter
import kotlin.random.Random

/** True Colors: every piece in the hand shows its squares from good to bad (0.15.18). */
class TrueColorsTest {
    private val W = PieceColor.WHITE; private val TC = CardType.TRUE_COLORS
    private val two = NewGame(two = true, help = HelpChoice.EQUAL, clock = true).build(Rules(), Random(1))
    private val fen = "4k3/p6p/8/8/8/5N2/P6P/4K3 w - - 0 1"
    /** The knight: g5 best, e5 good, d4 fair, h4 a mistake, d2 a blunder. */
    private val worth = mapOf("f3g5" to .60f, "f3e5" to .57f, "f3d4" to .53f, "f3h4" to .48f, "f3d2" to .30f)
    private fun table(gems: Int = 3, fen: String = this.fen, w: ((ChessPosition) -> Map<String, Float>)? = { p -> p.legalMoves.associate { it.uci to (worth[it.uci] ?: .59f) } }) = Sim(two, FallbackEngine(Random(1)), 3, latency = 100).also {
        it.calc = w; it.dg.game.newGame(fen); it.board = it.dg.game.position.placement; it.step(2500); it.dg.hands.getValue(W).restore(listOf(TC), gems) }
    private fun Sim.play() { assertTrue(dg.playCard(W, 0)); step(4000) }
    private fun Sim.lift(sq: String) { board = without(board, sq); step(800) }
    private fun Sim.home() { board = dg.game.position.placement; step(1500) }
    private fun Sim.lit() = dg.frame(time).colors.withIndex().filter { it.value != 0 }.associate { BoardFen.square(it.index) to it.value }

    /** Second Opinion says of a move what True Colors shows of it. */
    @Test fun secondOpinionAgrees() {
        for ((sq, said) in listOf("g5" to "good", "e5" to "good", "d4" to "fine", "h4" to "again", "d2" to "again")) {
            val s = table(); s.dg.hands.getValue(W).restore(listOf(CardType.SECOND_OPINION), 3); s.play()
            val m = s.dg.game.position.move("f3$sq")!!; s.lift("f3"); s.board = m.placementAfter; s.step(3000)
            assertEquals(sq, said, s.events.single { it.e.id == "weighed" }.e.data["verdict"]); assertEquals(sq, said == "again", s.dg.guardPrompt)
            if (said != "again") assertEquals("weigh_$said", s.dg.task()!!.msg.key)
            assertEquals(sq, if (said == "good") listOf(sq) else emptyList<String>(), s.dg.marks.map { it.to })
        }
    }

    @Test fun everyPieceShowsItsShades() {
        val s = table(); s.play(); assertEquals(0, s.dg.hands.getValue(W).mana); assertEquals("task_true_colors", s.dg.task()!!.msg.key); assertEquals("none", s.dg.status.key); assertTrue("dark until a piece is lifted", s.dg.shades().isEmpty())
        val knight = mapOf("g5" to Status.SHADE_1, "e5" to Status.SHADE_2, "d4" to Status.SHADE_3, "h4" to Status.SHADE_4, "d2" to Status.SHADE_5)
        s.lift("f3"); for ((sq, st) in knight) { assertEquals(sq, st.color, s.dg.shades()[sq]); assertEquals("light $sq", st.color, s.lit()[sq]) }; assertEquals(Status.LIFTED.color, s.lit()["f3"])
        assertEquals("steady", 1, (0 until 40).map { s.dg.frame(s.time + it * 97).colors.toList() }.toSet().size)
        assertEquals("true_colors_up", s.dg.task()!!.msg.key)
        // Put back, another piece, and the first one again.
        s.home(); assertTrue(s.dg.shades().isEmpty()); s.lift("a2"); assertEquals(setOf("a3", "a4"), s.dg.shades().keys); s.home(); s.lift("f3"); assertEquals(Status.SHADE_5.color, s.dg.shades()["d2"]); s.home()
        assertEquals("once a turn", "no_new", s.dg.whyNot(W, TC)?.key)
        // Saved in the middle of the turn.
        val st = JSONObject().put("s", s.dg.saveState()).toString(); val n = Sim(two, FallbackEngine(Random(1)), 9, latency = 100); n.dg.game.newGame(s.dg.saveFen); n.dg.restore(JSONObject(st).getJSONObject("s")); n.board = s.board; n.step(4000)
        n.lift("f3"); assertEquals(s.dg.game.position.fen, n.dg.game.position.fen); assertEquals(Status.SHADE_1.color, n.dg.shades()["g5"])
    }
    @Test fun aMoveUsesItUpAndTakingBackGivesItBack() {
        val s = table(); s.play(); val m = s.dg.game.position.legalMoves.first { it.uci == "f3g5" }; s.lift("f3"); s.board = m.placementAfter; s.step(2500); if (s.dg.guardPrompt) { s.dg.keepMove(); s.step(600) }
        s.lift("a7"); assertTrue(s.dg.shades().isEmpty()); assertEquals(Status.LEGAL.color, s.lit()["a6"]); s.home()
        s.dg.takeBackButton(1); s.step(300); s.home(); assertEquals(listOf(TC), s.dg.hands.getValue(W).cards); assertEquals(3, s.dg.hands.getValue(W).mana); s.lift("f3"); assertTrue(s.dg.shades().isEmpty())
    }
    @Test fun withoutStockfishTheNetworkSaysIt() { val s = table(w = null); s.play(); s.lift("f3"); assertEquals(s.dg.game.liftedPiece!!.targetSquares.toSet(), s.dg.shades().keys)
        val bad = table(w = { mapOf("f3g5" to 1f) }); bad.play(); bad.lift("a2"); assertEquals("half an answer is none", 2, bad.dg.shades().size) }
    @Test fun aPromotionCountsAsItsBest() { val s = table(fen = "7k/P7/8/8/8/8/8/4K3 w - - 0 1", w = { p -> p.legalMoves.associate { it.uci to if (it.uci == "a7a8q") .99f else .4f } }); s.play(); s.lift("a7"); assertEquals(mapOf("a8" to Status.SHADE_1.color), s.dg.shades()) }

    @Test fun theShades() {
        assertTrue(Shades.of(emptyMap()).isEmpty()); assertEquals(mapOf("a" to 0, "b" to 0, "c" to 1, "d" to 2, "e" to 3, "f" to 4), Shades.of(mapOf("a" to .6f, "b" to .59f, "c" to .57f, "d" to .53f, "e" to .48f, "f" to .2f)))
        assertEquals("the best of a lost game is green, a worse one is not", mapOf("a" to 0, "b" to 2), Shades.of(mapOf("a" to .03f, "b" to .015f)).mapValues { minOf(it.value, 2) })
        assertEquals("only one move", mapOf("a" to 0), Shades.of(mapOf("a" to 0f)))
    }
    /** Stockfish: the last whole round counts, not one that was cut off. */
    @Test fun allMovesInOneSearch() {
        val toUs = PipedWriter(); val input = PipedReader(toUs, 8192).buffered(); val asked = StringBuilder(); val p = ChessPosition.fromFen("7k/8/8/8/8/8/8/K7 w - - 0 1")
        val out = object : java.io.Writer() { override fun write(c: CharArray, o: Int, n: Int) { val t = String(c, o, n); asked.append(t); for (l in t.trim().split('\n')) when { l == "uci" -> toUs.write("uciok\n"); l == "isready" -> toUs.write("readyok\n")
            l.startsWith("go") -> toUs.write("info depth 1 multipv 1 score cp 0 pv a1a2\ninfo depth 1 multipv 2 score cp 0 pv a1b1\ninfo depth 1 multipv 3 score cp 0 pv a1b2\ninfo depth 2 multipv 1 score cp 300 pv a1b2 h8g8\ninfo depth 2 multipv 2 score cp 0 pv a1a2\ninfo depth 2 multipv 3 score mate -2 pv a1b1\ninfo depth 3 multipv 1 score cp 900 pv a1b1\nbestmove a1b2\n") }; toUs.flush() }
            override fun flush() {} ; override fun close() {} }
        val m = Stockfish("s", out, input, emptyMap()) {}.each(p, 100); assertEquals(setOf("a1a2", "a1b1", "a1b2"), m.keys); assertEquals(.5f, m["a1a2"]!!, .001f); assertEquals(0f, m["a1b1"]!!, .001f); assertTrue(m["a1b2"]!! > .7f)
        assertTrue("MultiPV value 3" in asked && asked.trimEnd().endsWith("MultiPV value 1"))
    }
}
