package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.PieceColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** The first minutes of somebody new, with a board and without one (review of 0.15.20). */
class FirstUseTest {
    private val w = PieceColor.WHITE
    private val line = listOf("e2e4", "e7e5", "g1f3")
    private fun sim() = Sim(NewGame(help = HelpChoice.ALLIES, two = true).build(Rules(), Random(1)), FallbackEngine(Random(1)), 3, Rules(), latency = 100)
    private fun Sim.move(uci: String) { val m = dg.game.options.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(5000) }

    /** Left or made again before a move: the guided game still comes. */
    @Test fun theGuidedGameIsUsedUpByAMove() {
        var seen = 0; val s = sim(); s.dg.firstRun = DungeonGame.FirstRun(w, false); s.dg.onFirstMove = { seen++ }
        s.step(20_000); assertEquals(0, seen)
        for (m in line) s.move(m)
        assertEquals("once", 1, seen)
        val src = File("src/main/java/io/github/excusemi/dungeonchess/GameActivity.kt").readText()
        assertEquals("only there and by Skip", 1, src.lines().count { "stage + 1" in it }); assertTrue(src.lines().single { "stage + 1" in it }.contains("onFirstMove"))
    }

    @Test fun theLinesSayWhatTheHandsDo() {
        assertEquals("lift", First.line("lift", false)); assertEquals("bot", First.line("bot", false)); assertNull("he moves by himself there", First.line("bot", true)); assertEquals("card", First.line("card", true))
        for (l in listOf("en", "nl")) { val t = JSONObject(File("../../texts/$l.json").readText()).getJSONObject("ui").getJSONObject("first")
            for (k in t.keys().asSequence().filter { !it.endsWith("_screen") }) First.line(k, true)?.let { assertTrue("$l $it", t.getString(it).isNotEmpty()) }
            for (k in listOf("lift", "targets", "danger")) assertNotEquals(t.getString(k), t.getString(First.line(k, true)!!)) }
    }

    /** Android's own question only behind "Chessnut board", where the plate says what it is for. */
    @Test fun nobodyIsAskedForBluetoothUnasked() {
        val src = File("src/main/java/io/github/excusemi/dungeonchess/SetupActivity.kt").readText()
        assertFalse("requestPermissions(" in src); assertTrue("First.waits(this, true) } else firstGame()" in src)
    }
}
