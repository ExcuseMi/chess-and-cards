package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executor
import kotlin.random.Random

/** Review: what a card did at a move, or would have done from the hand. Only what is certain. */
class CardUseTest {
    private val W = PieceColor.WHITE; private val now = Executor { it.run() }
    /** Counts pieces and what can be taken for free. */
    private object Counts : Engine {
        override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis {
            val free = io.github.excusemi.evo.chesscore.Threats.analyze(position).freeCaptures; val x = (0.5f + 0.08f * (Tactics.material(position.board, position.sideToMove) - Tactics.material(position.board, position.sideToMove.opposite) + (free.maxOfOrNull { it.gain } ?: 0))).coerceIn(0.01f, 0.99f)
            val m = (free.sortedByDescending { it.gain }.map { it.move } + position.legalMoves).distinctBy { it.uci }; return Analysis(m.mapIndexed { i, a -> a to 1f / (i + 2) }, floatArrayOf(1 - x, 0f, x)) }
    }
    private class Game(val d: java.io.File, val s: Sim) {
        fun go(uci: String) { val m = s.dg.game.position.legalMoves.first { it.uci == uci }; s.board = s.without(s.board, m.from); s.step(600); m.captureSquare?.let { s.board = s.without(s.board, it) }; s.board = m.placementAfter; s.step(2500) }
        fun use(): CardUse { s.dg.resign(PieceColor.WHITE); s.step(1000); assertNull(Tape.fault); return CardUse(Replay.open(d, "u")!!, Tape.read(d, "u")) }
    }
    /** 1 e4 e5 2 Nf3 Nc6, and White is to move with this hand; 3 Nxe5 gives a knight for a pawn. */
    private fun game(hand: List<CardType>, gems: Int): Game {
        val d = java.nio.file.Files.createTempDirectory("use").toFile().apply { deleteOnExit() }
        val s = Sim(NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1)), Counts, 3, latency = 100); Tape.fault = null
        s.tape = Tape.open(d, "u", s.setup, s.dg, now, { s.time }, 5L)!!; s.step(2500); val g = Game(d, s)
        for (u in listOf("e2e4", "e7e5", "g1f3", "b8c6")) g.go(u)
        s.dg.hands.getValue(W).restore(hand, gems); s.changed(); s.step(300); return g
    }
    private fun missed(hand: List<CardType>, gems: Int, move: String = "f3e5"): String? = game(hand, gems).let { g -> g.go(move); if (g.s.dg.guardPrompt) g.s.dg.keepMove(); g.s.step(1000); g.go("c6e5".takeIf { move == "f3e5" } ?: "a7a6"); g.use().at(5, Counts, Rules()) }

    @Test fun theCardInTheHand() {
        assertEquals("use_shield", missed(listOf(CardType.SHIELD), 2)); assertEquals("the Shield first", "use_shield", missed(listOf(CardType.ADVISOR, CardType.SECOND_OPINION, CardType.SHIELD), 5))
        assertEquals("use_second_opinion", missed(listOf(CardType.SECOND_OPINION), 2)); assertNull("nobody checked what the owl would have said", missed(listOf(CardType.ADVISOR), 4))
        assertNull("too few gems", missed(listOf(CardType.SHIELD), 1)); assertNull("a card that has nothing to do with it", missed(listOf(CardType.PAYDAY, CardType.LOOSE_PIECES), 5)); assertNull(missed(emptyList(), 5))
        assertNull("nothing lost: the Shield would have been silent", missed(listOf(CardType.SHIELD), 5, "f1c4"))
    }

    @Test fun theShieldOnTheTable() {
        fun shielded() = game(listOf(CardType.SHIELD), 3).also { g -> assertTrue(g.s.dg.playCard(W, 0)); g.s.step(6000); g.go("f3e5"); assertTrue(g.s.dg.guardPrompt) }
        val kept = shielded(); kept.s.dg.keepMove(); kept.s.step(1500); kept.go("c6e5"); val a = kept.use(); assertEquals("use_warned", a.at(5, Counts, Rules())); assertEquals(0, a.savedOf(W))
        val back = shielded(); back.s.dg.takeBackButton(1); back.s.step(300); back.s.board = back.s.dg.game.position.placement; back.s.step(1500); back.go("f1c4"); back.go("a7a6")
        val b = back.use(); assertEquals(setOf(5), b.saved); assertEquals(1, b.savedOf(W)); assertEquals(0, b.savedOf(PieceColor.BLACK)); assertNull(b.at(5, Counts, Rules()))
    }

    /** Stockfish decides in the game, so in Review too: also when the exchanges say something else. */
    @Test fun theShieldAsStockfishSeesIt() {
        fun judge(best: Float, mine: Float) = object : Judge { override val name = "fixed"; override fun close() {}
            override fun look(p: ChessPosition, nodes: Int) = if (p.sideToMove == W) Judge.Look(best, listOf(p.legalMoves.first { it.uci == "f1b5" })) else Judge.Look(1 - mine, p.legalMoves.take(1)) }
        fun said(move: String, best: Float, mine: Float, v: Int = 1): String? { val g = game(listOf(CardType.SHIELD), 2); if (v > 1) { g.s.dg.hands.getValue(W).make(CardType.SHIELD, v); g.s.changed(); g.s.step(300) }
            g.go(move); if (g.s.dg.guardPrompt) g.s.dg.keepMove(); g.s.step(1000); g.go("a7a6"); return g.use().at(5, Counts, Rules()) { judge(best, mine) } }
        assertEquals("nothing taken, but a mistake", "use_shield", said("f1c4", .60f, .45f)); assertNull("a good move", said("f1c4", .60f, .58f))
        assertNull("a small mistake: the plain Shield is silent", said("f1c4", .60f, .53f)); assertEquals("use_shield", said("f1c4", .60f, .53f, v = 2))
    }
}
