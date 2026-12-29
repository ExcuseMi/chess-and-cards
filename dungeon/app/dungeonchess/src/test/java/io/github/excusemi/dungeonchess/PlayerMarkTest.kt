package io.github.excusemi.dungeonchess

import io.github.excusemi.dungeonchess.fx.ui21.PlayerMark
import io.github.excusemi.evo.chesscore.ChessPosition
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.pieceColor
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Two players: whose name plate is bright (0.14). */
class PlayerMarkTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val set = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1))
    /** Sees what can be taken next, so that a queen given away is worth another look. */
    private val eyes = object : Engine { override fun analyze(position: ChessPosition, elo: Int, oppoElo: Int): Analysis { val me = position.sideToMove; val b = position.board
        val n = Tactics.material(b, me) + (0 until 64).maxOf { if (b[it] != ' ' && pieceColor(b[it]) != me && b[it].lowercaseChar() != 'k') Tactics.exchange(b, it, me) else 0 }
        val e = (0.5f + n * 0.04f).coerceIn(0f, 1f); return Analysis(position.legalMoves.map { it to 1f }, floatArrayOf(1 - e, 0f, e)) } }
    private fun Sim.bright() = PieceColor.entries.filter { PlayerMark.bright(it, dg.answers ?: dg.sideToMove, dg.ended != null) }
    private fun Sim.put(uci: String) { val m = dg.game.position.legalMoves.first { it.uci == uci }; board = without(board, m.from); step(600); board = m.placementAfter; step(2500) }

    @Test fun onlyWhoseTurnItIs() {
        val s = Sim(set, FallbackEngine(Random(1)), 3, latency = 100); s.step(2500); assertEquals(listOf(W), s.bright())
        s.put("a2a3"); assertEquals(listOf(B), s.bright()); s.put("a7a6"); assertEquals(listOf(W), s.bright())
        s.dg.takeBackButton(1); s.step(300); s.board = s.dg.game.position.placement; s.step(1500); assertEquals("his move is taken back", listOf(B), s.bright())
        s.dg.resign(B); s.step(1000); assertEquals("nobody's turn any more", listOf(W, B), s.bright())
    }
    @Test fun whoIsAskedAboutHisMoveIsStillOnTurn() {
        val s = Sim(set, eyes, 3, latency = 100); s.dg.game.newGame("4k3/8/2p5/8/8/8/8/3QK3 w - - 0 1"); s.board = s.dg.game.position.placement; s.step(2500)
        s.dg.hands.getValue(W).restore(listOf(CardType.SECOND_OPINION), 5); assertTrue(s.dg.playCard(W, 0)); s.step(5000); s.put("d1d5"); assertTrue("look again", s.dg.guardPrompt); assertEquals(B, s.dg.sideToMove); assertEquals(listOf(W), s.bright()); s.dg.keepMove(); s.step(600); assertEquals(listOf(B), s.bright())
    }
    /** Play again changes the sides: the names go with the players. */
    @Test fun theNamesGoWithThePlayers() {
        val a = NewGame(two = true, name1 = "Emma", help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1)); val b = a.swapped(); val get = { k: String -> if (k == "player_n") "Player %1\$d" else k }
        assertEquals(setOf("Emma", "Player 2"), setOf(a.nameOf(true, get = get), a.nameOf(false, get = get))); assertEquals(a.nameOf(true, get = get), b.nameOf(false, get = get)); assertEquals(a.nameOf(false, get = get), b.nameOf(true, get = get))
    }
}
