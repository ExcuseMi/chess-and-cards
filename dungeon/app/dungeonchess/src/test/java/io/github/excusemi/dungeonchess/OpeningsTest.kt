package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** The name of the opening on the board (dungeon/CARDS-V3.md, "Opening detection first"). */
class OpeningsTest {
    private val w = PieceColor.WHITE; private val b = PieceColor.BLACK
    @Before fun open() { Openings.book = Openings.parse(File("src/main/assets/openings.txt").readText()) }
    @After fun close() { Openings.book = null }

    private fun sim(mode: Mode = Mode.ALLIES) = Sim(NewGame(two = true).with(mode).build(Rules()).let { s -> if (mode == Mode.ALLIES) s.copy(clock = false) else s }, FallbackEngine(Random(1)), 3, latency = 100).also { it.step(3000) }
    private fun Sim.go(vararg uci: String) { for (u in uci) { val m = dg.game.option(u)!!; board = without(board, m.from); step(600); board = m.placementAfter; step(9000) } }
    private fun Sim.told() = tale.filter { it.key == "opening" }.map { "${it.args.single()}".removePrefix("opening:") }

    @Test fun theListIsWhole() { assertTrue("${Openings.book!!.size}", Openings.book!!.size > 3800) }

    @Test fun anotherOrderIsTheSameOpening() {
        val x = sim(); x.go("e2e4", "e7e5", "g1f3", "b8c6", "f1c4"); assertEquals("Italian Game", x.dg.opening!!.name)
        val y = sim(); y.go("e2e4", "b8c6", "f1c4", "e7e5", "g1f3"); assertEquals("Italian Game", y.dg.opening!!.name)
        // Out of the list: the last name stays.
        x.go("a7a6", "h2h3", "h7h6", "a2a3"); assertEquals("Italian Game", x.dg.opening!!.family)
    }

    @Test fun onceForEachPlayerAndNotForTheFirstMove() {
        val x = sim(); x.listen(); x.go("e2e4", "e7e5", "g1f3", "b8c6"); assertEquals(emptyList<String>(), x.told())
        x.go("f1c4", "f8c5", "c2c3", "g8f6", "d2d3", "d7d6"); assertEquals(listOf("Italian Game", "Italian Game"), x.told())
    }

    @Test fun quietInClassicAndBattle() { for (m in listOf(Mode.CLASSIC, Mode.BATTLE)) { val x = sim(m); x.dg.bookOn = false; x.listen(); x.go("e2e4", "c7c5", "g1f3", "d7d6"); assertEquals(emptyList<String>(), x.told()); assertEquals("Sicilian Defence", x.dg.opening!!.family) } }

    @Test fun quietInDangerThenStill() {
        // 1 e4 d5: the pawn is in danger, so the name waits.
        val x = sim(); x.listen(); x.go("e2e4", "d7d5"); assertEquals("Scandinavian Defence", x.dg.opening!!.family); assertEquals(emptyList<String>(), x.told())
        x.go("e4d5"); x.go("g8f6"); x.go("b1c3"); assertTrue("${x.told()}", "Scandinavian Defence" in x.told())
    }

    @Test fun takenBackAndContinued() {
        val x = sim(); x.go("e2e4", "c7c5"); assertEquals("Sicilian Defence", x.dg.opening!!.name)
        val y = Sim(x.dg.setup, FallbackEngine(Random(1)), 3, latency = 100); y.dg.game.newGame(x.dg.saveFen); y.board = x.board; y.dg.restore(JSONObject(x.dg.saveState().toString())); y.listen(); y.step(3000)
        assertEquals("Sicilian Defence", y.dg.opening!!.name); y.go("a2a4", "a7a5"); assertEquals("Sicilian Defence", y.dg.opening!!.family)
        assertTrue("told again ${y.told()}", y.told().size <= 1)
        x.dg.resign(w); x.step(500); assertTrue(x.pgn, "[ECO \"B20\"]" in x.pgn && "[Opening \"Sicilian Defence\"]" in x.pgn)
    }

    @Test fun dutchNamesAreInTheList() {
        val f = File("src/main/assets/openings.txt").readText().substringBefore("\n\n").lines().map { Opening("", it.split('\t').getOrElse(1) { "" }).family }.toSet()
        for (k in JSONObject(File("../../texts/nl.json").readText()).getJSONObject("openings").keys()) assertTrue(k, k in f)
    }
}
