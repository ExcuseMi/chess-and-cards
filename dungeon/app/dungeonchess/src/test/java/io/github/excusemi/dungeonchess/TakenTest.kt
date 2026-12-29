package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test

/** The taken pieces and the lead, whatever happened before. */
class TakenTest {
    private val h = Help(ThreatHelp.OFF, cards = false)
    private fun table(fen: String): Sim {
        val s = Sim(GameSetup(PlayerSetup(help = h, slot = 1), PlayerSetup(PlayerKind.HUMAN, help = h, slot = 2)), FallbackEngine(kotlin.random.Random(1)), 3, latency = 100)
        s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(3000); return s
    }
    private fun Sim.play(vararg uci: String) { for (u in uci) { board = dg.game.position.move(u)!!.placementAfter; step(1500) } }
    private fun Sim.white() = dg.taken(PieceColor.WHITE)
    private fun Sim.black() = dg.taken(PieceColor.BLACK)
    private val start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    @Test fun captureAndTakeBack() {
        val s = table(start); assertEquals(Taken("", 0), s.white()); assertEquals(Taken("", 0), s.black())
        s.play("e2e4", "d7d5", "e4d5"); assertEquals(Taken("p", 1), s.white()); s.play("d8d5"); assertEquals(Taken("p", 0), s.white()); assertEquals(Taken("p", 0), s.black())
        s.play("b1c3", "e7e6", "c3d5"); assertEquals(Taken("pq", 9), s.white())
        s.dg.takeBackButton(1); assertEquals(Taken("p", 0), s.white()); assertEquals(Taken("p", 0), s.black())
    }

    @Test fun enPassantAndPromotion() {
        val s = table("4k3/P2p4/8/4P3/8/8/8/4K3 b - - 0 1"); val had = s.white().pieces
        s.play("d7d5", "e5d6"); assertEquals("the pawn beside it", Taken.sorted(had + "p"), s.white().pieces); assertEquals(2, s.white().lead)
        s.play("e8d7", "a7a8q"); assertEquals("a promotion takes nothing", Taken.sorted(had + "p"), s.white().pieces); assertEquals(10, s.white().lead); assertEquals(0, s.black().lead)
    }

    @Test fun fromThePositionAlone() {
        fun of(f: String, by: PieceColor) = Taken.fromBoard(BoardFen.expand(f)!!, by)
        assertEquals("", of("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR", PieceColor.WHITE))
        assertEquals("ppppppppnnbbrrq", of("4k3/8/8/8/8/8/8/4K3", PieceColor.BLACK))
        // Two white queens: one was a pawn, so Black took seven at most.
        assertEquals("nnbbrr" .let { "ppppppp$it" }, of("4k3/8/8/8/8/8/8/3QKQ2", PieceColor.BLACK))
    }

    @Test fun aContinuedGameKeepsThem() {
        val a = table(start); a.play("e2e4", "d7d5", "e4d5", "d8d5", "b1c3", "e7e6", "c3d5")
        val b = Sim(a.dg.setup, FallbackEngine(kotlin.random.Random(2)), 4, latency = 100)
        b.dg.game.newGame(a.dg.game.position.fen); b.dg.restore(org.json.JSONObject(a.dg.saveState().toString())); b.board = a.board; b.step(3000)
        for (c in PieceColor.entries) assertEquals(a.dg.taken(c), b.dg.taken(c))
        b.play("e6d5"); assertEquals(Taken("np", b.black().lead).copy(pieces = "pn"), b.black())
    }

    @Test fun wholeGamesAgreeWithTheBoard() {
        for (seed in 1..8) {
            val r = Rules(); val s = Sim(r.apply(Preset.EQUAL, GameSetup(PlayerSetup(), PlayerSetup(PlayerKind.MAIA))), FallbackEngine(kotlin.random.Random(seed)), seed, r).run(60)
            val b = s.dg.game.position.board; val on = b.count { it != ' ' }
            assertEquals("every missing piece lies in a row", 32 - on, s.white().pieces.length + s.black().pieces.length)
            assertEquals(Tactics.material(b, PieceColor.WHITE), s.white().lead - s.black().lead)
        }
    }

    @Test fun theBarIsOnAndStaysAsChosen() {
        val r = Rules()
        for (h in HelpChoice.entries) assertEquals(EvalMode.ALWAYS, NewGame(help = h).build(r).white.help.eval)
        val own = NewGame(help = HelpChoice.CUSTOM, custom1 = NewGame.NONE.copy(cards = true, eval = EvalMode.OFF)).toJson().apply { remove("bar") }.toString()
        assertEquals("chosen by hand in an older version", EvalMode.OFF, NewGame.parse(own)!!.bar)
        val old = NewGame(help = HelpChoice.TOUGH).toJson().apply { remove("bar") }.toString(); assertEquals(EvalMode.ALWAYS, NewGame.parse(old)!!.bar)
        val n = NewGame(bar = EvalMode.OFF); assertEquals(n, NewGame.parse(n.toJson().toString())); assertEquals(HelpChoice.LEARNER, n.help)
        val s = table(start); assertFalse(s.dg.evalVisible(s.time + 60_000)); s.dg.setBar(EvalMode.ALWAYS); assertTrue(s.dg.evalVisible(s.time + 60_000)); s.dg.setBar(EvalMode.OFF); assertFalse(s.dg.evalVisible(s.time + 60_000))
    }
}
