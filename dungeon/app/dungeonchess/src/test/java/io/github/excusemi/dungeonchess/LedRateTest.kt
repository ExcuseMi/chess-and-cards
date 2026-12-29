package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.LedFrame
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** How many pictures a minute the board gets while nobody moves: on the Evo every picture is a chance of a flash (owner, 0.9). */
class LedRateTest {
    @Before fun open() { Book.book = Book.parse(File("src/main/assets/book.txt").readText()); Openings.book = Openings.parse(File("src/main/assets/openings.txt").readText()) }
    @After fun close() { Book.book = null; Openings.book = null }
    private val w = PieceColor.WHITE
    private val table = ArrayList<String>()

    /** Pictures in the first and in the third minute from now, sent as the app does; [new]: those that are not the same one again. */
    private class Rate(val first: Int, val later: Int, val new: Int)
    private fun Sim.rate(name: String): Rate {
        val g = LedGate(); val from = time; val at = ArrayList<Pair<Long, Boolean>>(); var last: LedFrame? = null
        fun sent(f: LedFrame, x: Long) { at += x - from to (f != last); last = f }
        onStep = { t -> for (k in 0..7) { val x = t + k * 25; (g.offer(dg.frame(x), x, dg.trailing(x)) ?: g.flush(x))?.let { sent(it, x) } } }
        step(180_000); onStep = {}
        val r = Rate(at.count { it.first < 60_000 }, at.count { it.first >= 120_000 }, at.count { it.first >= 120_000 && it.second })
        table += "%-34s %4d %4d %4d".format(name, r.first, r.later, r.new); return r
    }
    private fun book(vararg uci: String): Sim {
        val s = Sim(NewGame(two = true).with(Mode.ALLIES).build(Rules()).copy(clock = false), FallbackEngine(Random(3)), 3, latency = 100); s.step(3000)
        for (u in uci) { val m = s.dg.game.option(u)!!; s.board = s.without(s.board, m.from); s.step(600); s.board = m.placementAfter; s.step(3000) }
        return s
    }
    private fun card(fen: String, c: CardType): Sim {
        val s = Sim(NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1)), FallbackEngine(Random(1)), 3, latency = 100)
        s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(3000); s.dg.hands.getValue(w).restore(listOf(c), 5); s.step(300); assertTrue("$c", s.dg.playCard(w, 0)); s.step(4000); return s
    }
    private fun his(fen: String, uci: String): Sim {
        val dull = FallbackEngine(Random(3)); val none = NewGame.NONE
        val s = Sim(GameSetup(PlayerSetup(PlayerKind.MAIA, 800, help = none), PlayerSetup(help = none)), object : Engine {
            override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int) = position.move(uci)?.let { Analysis(listOf(it to 1f), floatArrayOf(.3f, .4f, .3f)) } ?: dull.analyze(position, elo, oppoElo) }, 2)
        s.board = fen.substringBefore(' '); s.dg.game.newGame(fen); for (i in 0 until 60) { s.step(200); if (s.count(Ev.BOT_MOVE_SHOWN) > 0) break }; return s
    }

    @Test fun nobodyMoves() {
        val doors = "rnbqkbnr/pp3ppp/2p5/3pp3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 0 4"
        // The owner's game: d4 d5 c4 e6, and the book says Nc3.
        val one = book("d2d4", "d7d5", "c2c4", "e7e6"); assertEquals(listOf("b1c3"), one.dg.pageNow()!!.moves.map { it.uci }); val a = one.rate("opening, one move")
        val two = book(); assertEquals(2, two.dg.pageNow()!!.moves.size); val b = two.rate("opening, two moves")
        val three = book("e2e4"); assertEquals(3, three.dg.pageNow()!!.moves.size); val c = three.rate("opening, three moves")
        val d = card(doors, CardType.THREE_DOORS).also { assertTrue(it.dg.doors != null) }.rate("Three Choices")
        val e = his("4k3/8/8/8/8/8/7P/R3K3 w - - 0 1", "a1a8").rate("his move to do, eight squares")
        his("4k3/8/8/8/8/8/4P3/4K3 w - - 0 1", "e2e4").rate("his move to do, three squares")
        for ((k, f) in listOf(CardType.ADVISOR to doors, CardType.SEER to doors, CardType.STABLE_BOY to doors, CardType.MARCHING_ORDERS to doors, CardType.SHIELD to doors)) runCatching { card(f, k) }.getOrNull()?.rate("card ${k.id}")
        Sim(NewGame(two = true).with(Mode.CLASSIC).build(Rules()).copy(clock = false), FallbackEngine(Random(3)), 3, latency = 100).also { it.step(3000) }.rate("nothing lit")
        for (p in Pattern.entries) { val st = Status.entries.first { it.pattern == p && it.onLeds }; val g = LedGate(); var n = 0
            for (t in 0L until 60_000 step 25) { val f = LedFrame(Status.animate(IntArray(64).also { it[20] = st.color }, t)); (g.offer(f, t) ?: g.flush(t))?.let { n++ } }; table += "%-34s %4d".format("pattern $p", n) }
        File("build/led-rate.txt").writeText("state, first minute, third minute, of which new\n" + table.joinToString("\n") + "\n"); println(table.joinToString("\n"))
        check(a, b, c, d, e)
    }
    private fun check(a: Rate, b: Rate, c: Rate, d: Rate, e: Rate) {
        // One choice: after the light has run once nothing new; more: one new picture for each turn.
        assertEquals("one move", 0, a.new); assertTrue("${a.later}", a.later <= 60_000 / LedTiming.AGAIN_MS + 1); assertTrue("${a.first}", a.first <= 60_000 / LedTiming.AGAIN_MS + 8)
        for (r in listOf(b, c, d)) { assertTrue("${r.new}", r.new <= 60_000 / DoorLights.TURN_MS + 1); assertTrue("${r.later}", r.later <= 60_000 / LedTiming.AGAIN_MS + 1) }
    }
}
