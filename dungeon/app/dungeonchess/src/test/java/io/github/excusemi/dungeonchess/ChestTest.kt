package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Treasure Chest (0.6.1): one gem now, two extra at the start of the next own turn. */
class ChestTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK; private val CHEST = CardType.TREASURE_CHEST
    private val set = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1))
    private fun table(gems: Int): Sim = Sim(set, FallbackEngine(Random(1)), 3, latency = 100).also { it.step(2500); it.dg.hands.getValue(W).restore(listOf(CHEST), gems) }
    private fun Sim.go(from: String, to: String, p: Char) { board = without(board, from); step(600); val b = BoardFen.expand(board)!!; b[BoardFen.index(to)] = p; board = BoardFen.compress(b); step(2500); if (dg.guardPrompt) { dg.keepMove(); step(600) } }
    private fun Sim.gems() = dg.hands.getValue(W).mana
    private fun Sim.back(n: Int) { dg.takeBackButton(n); step(300); board = dg.game.position.placement; step(1500) }

    @Test fun paysTwoAtTheNextTurn() {
        val s = table(2); assertTrue(s.dg.playCard(W, 0)); s.step(800); assertEquals(1, s.gems()); assertEquals(2, s.dg.coming(W)); assertTrue("no lights", s.dg.marks.isEmpty()); assertEquals(0, s.dg.coming(B))
        s.go("a2", "a3", 'P'); assertEquals("no gem after the move", 1, s.gems()); assertEquals(2, s.dg.coming(W))
        s.go("a7", "a6", 'p'); assertEquals("and two more", 4, s.gems()); assertEquals(0, s.dg.coming(W)); assertEquals(1, s.count("chest_open"))
        s.go("b2", "b3", 'P'); s.go("b7", "b6", 'p'); assertEquals("once", 5, s.gems()); assertEquals(1, s.count("chest_open"))
    }
    @Test fun onlyWhenEveryGemFits() {
        for (g in 0..5) { val s = table(g); val ok = g in 1..3; assertEquals("$g", ok, s.dg.playCard(W, 0)); if (g > 3) assertEquals("no_use_treasure_chest_full", s.dg.whyNot(W, CHEST)!!.key)
            if (ok) { s.step(800); s.go("a2", "a3", 'P'); s.go("a7", "a6", 'p'); assertEquals("nothing lost", g + 2, s.gems()); assertTrue(s.gems() <= 5) } }
        val s = table(2); s.dg.playCard(W, 0); s.dg.hands.getValue(W).add(CHEST); assertEquals("one at a time", "no_use_treasure_chest", s.dg.whyNot(W, CHEST)!!.key)
    }
    @Test fun undoTakesPriceAndPromiseTogether() {
        // One quiet move each first, so there is something before the card.
        val s = table(1); s.go("a2", "a3", 'P'); s.go("a7", "a6", 'p'); assertEquals(2, s.gems()); assertTrue(s.dg.playCard(W, 0)); s.step(800); assertEquals(1, s.gems())
        // Her own move back: price and promise go together, the card comes home.
        s.go("b2", "b3", 'P'); assertEquals(1, s.gems()); s.back(1); assertEquals(0, s.dg.coming(W)); assertEquals(2, s.gems()); assertTrue(CHEST in s.dg.hands.getValue(W).cards)
        s.go("b2", "b4", 'P'); s.go("b7", "b6", 'p'); assertEquals("nothing paid", 3, s.gems()); assertEquals(0, s.count("chest_open"))
        // Played again and paid: that stands, also after a take-back.
        assertTrue(s.dg.playCard(W, s.dg.hands.getValue(W).cards.indexOf(CHEST))); s.step(800); s.go("c2", "c3", 'P'); s.go("c7", "c6", 'p'); assertEquals(5, s.gems()); assertEquals(1, s.count("chest_open"))
        s.back(2); assertEquals(5, s.gems()); assertFalse(CHEST in s.dg.hands.getValue(W).cards); s.go("c2", "c3", 'P'); s.go("c7", "c6", 'p'); assertEquals("never twice", 1, s.count("chest_open"))
        // Back to before the card: one gem and the card back, nothing coming.
        val t = table(1); t.go("a2", "a3", 'P'); t.go("a7", "a6", 'p'); t.dg.playCard(W, 0); t.step(800); t.back(1); assertEquals(0, t.dg.coming(W)); assertEquals(2, t.gems()); assertTrue(CHEST in t.dg.hands.getValue(W).cards)
        t.go("b7", "b6", 'p'); assertEquals("nothing paid", 2, t.gems()); assertTrue("and it can be played again", t.dg.playCard(W, t.dg.hands.getValue(W).cards.indexOf(CHEST)))
    }
    @Test fun survivesClosingTheApp() {
        val s = table(2); s.dg.playCard(W, 0); s.step(800); s.go("a2", "a3", 'P')
        val b = Sim(set, FallbackEngine(Random(1)), 5, latency = 100); b.dg.game.newGame(s.dg.game.position.fen); b.dg.restore(org.json.JSONObject(s.dg.saveState().toString())); b.board = s.board; b.step(2500)
        assertEquals(2, b.dg.coming(W)); b.go("a7", "a6", 'p'); assertEquals(4, b.gems()); assertEquals(0, b.dg.coming(W))
    }
    @Test fun theEndOfTheGameEndsIt() { val s = table(2); s.dg.playCard(W, 0); s.step(800); s.dg.resign(W); s.step(1000); assertEquals(0, s.dg.coming(W)) }

    @Test fun maiaPlaysItToSaveForADearerCard() {
        val v = BotView(listOf(CHEST), true, 0.5f, 0.5f, 0, false, false, false, null); assertNull(BotPolicy.choose(v)); assertEquals(CHEST, BotPolicy.choose(v.copy(saving = true)))
        var paid = 0; var learner = 0
        for (seed in 1..24) for (h in listOf(HelpChoice.EQUAL, HelpChoice.LEARNER)) {
            val s = Sim(NewGame(help = h, side = Side.BLACK).build(Rules()), FallbackEngine(Random(seed)), seed, Rules()).run(60)
            for (p in PieceColor.entries) assertTrue(s.count("chest_open", p) <= s.events.count { it.e.id == Ev.CARD_PLAY && it.e.side == p && it.e.data["card"] == CHEST.id })
            val n = s.events.count { it.e.id == Ev.CARD_PLAY && it.e.side == W && it.e.data["card"] == CHEST.id }; if (h == HelpChoice.LEARNER) learner += n else paid += n
        }
        assertTrue("$paid", paid > 0); assertEquals("not as a teacher", 0, learner); assertFalse(CHEST.battle)
    }

    /** What other cards of this turn cost counts too. */
    @Test fun withOtherCardsInTheTurn() {
        val s = table(5); s.dg.hands.getValue(W).restore(listOf(CHEST, CardType.SEER), 5); assertEquals("no_use_treasure_chest_full", s.dg.whyNot(W, CHEST)!!.key)
        assertTrue(s.dg.playCard(W, 1)); s.step(6000); assertNull("three left: now it fits", s.dg.whyNot(W, CHEST)); assertTrue(s.dg.playCard(W, 0)); s.step(3000); assertEquals(2, s.gems())
        s.go("a2", "a3", 'P'); s.go("a7", "a6", 'p'); assertEquals(5, s.gems())
    }
}
