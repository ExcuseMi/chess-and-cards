package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Cards that wait for a position (0.6.1): few in one hand. */
class IdleTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK; private val r = OLD_DECK
    private val set = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(r, Random(1))
    /** The start: nothing to take for free, nobody aims at the king. */
    private fun table(vararg c: CardType, gems: Int = 2) = Sim(set, FallbackEngine(Random(1)), 3, latency = 100).also { it.step(2500); it.dg.hands.getValue(W).restore(c.toList(), gems); it.step(400) }
    private fun Sim.go(from: String, to: String, p: Char) { board = without(board, from); step(600); val b = BoardFen.expand(board)!!; b[BoardFen.index(to)] = p; board = BoardFen.compress(b); step(2500); if (dg.guardPrompt) { dg.keepMove(); step(600) } }

    @Test fun oneOfThemInAHand() {
        val d = Deck(r, false, Random(5)); val positions = CardType.entries.filter { it.position && !it.battle }
        assertEquals(setOf("danger_sense", "free_lunch", "stable_boy", "pitchfork", "moat", "marching_orders"), positions.map { it.id }.toSet())
        repeat(300) { assertFalse(d.draw(listOf(CardType.MOAT, CardType.SEER), setOf(CardType.ADVISOR)).position) }
        assertTrue("one is fine", (1..300).any { d.draw(listOf(CardType.SEER)).position })
        // Better one of the last played again than a second one; two when nothing else is left.
        repeat(100) { assertEquals(CardType.SEER, d.draw(listOf(CardType.MOAT, CardType.ADVISOR, CardType.SHIELD, CardType.TIME_TRAVELLER, CardType.TREASURE_CHEST), setOf(CardType.SEER))) }
        assertTrue(d.draw(r.deck(false, true).filter { !it.position } + CardType.MOAT).position)
        // The one that burns makes room for another.
        assertTrue((1..300).any { d.swap(CardType.MOAT, listOf(CardType.MOAT, CardType.SEER), emptySet(), { true }, { true }).position })
        val b = Deck(r, false, Random(5), battle = true); repeat(200) { assertFalse(b.draw(listOf(CardType.SECOND_CHANCE, CardType.HASTE)).position) }
        for (seed in 1..60) for (h in listOf(r.battleHelp, set.white.help)) { val hand = Hand(h, r); hand.deal(Deck(r, false, Random(seed), h === r.battleHelp)); assertTrue(hand.cards.count { it.position } <= if (h === r.battleHelp) r.positionMaxBattle else r.positionMax) }
    }
}
