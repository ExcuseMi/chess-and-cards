package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.BoardFen
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** More than one card in a turn (0.6.1): the gems are the limit. */
class MultiCardTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val set = NewGame(two = true, help = HelpChoice.EQUAL, clock = false).build(Rules(), Random(1))
    // Black: e5 is free to take, bishops and knights sleep.
    private val fen = "rnbqkbnr/pppp1ppp/8/4p3/8/5N2/PPPPPPPP/RNBQKB1R w KQkq - 0 3"
    private fun table(gems: Int, vararg cards: CardType): Sim = Sim(set, FallbackEngine(Random(1)), 3, latency = 100).also { s -> s.dg.game.newGame(fen); s.board = BoardFen.boardOnly(fen); s.step(2500); s.dg.hands.getValue(W).restore(cards.toList(), gems) }
    private fun Sim.play(c: CardType): Boolean { step(600); val i = dg.hands.getValue(W).cards.indexOf(c); if (i < 0) return false; val ok = dg.playCard(W, i); step(9000); return ok }
    private fun Sim.go(from: String, to: String, p: Char) { board = without(board, from); step(600); val b = BoardFen.expand(board)!!; b[BoardFen.index(to)] = p; board = BoardFen.compress(b); step(2500); if (dg.guardPrompt) { dg.keepMove(); step(600) } }
    private fun Sim.back(n: Int) { dg.takeBackButton(n); step(300); board = dg.game.position.placement; step(1500) }
    private fun Sim.cards() = dg.hands.getValue(W).cards.toSet()
    private fun Sim.gems() = dg.hands.getValue(W).mana

    @Test fun twoAndThreeCardsInOneTurn() {
        val s = table(5, CardType.FREE_LUNCH, CardType.STABLE_BOY, CardType.SEER)
        assertTrue(s.dg.playCard(W, 0)); s.step(4000)
        val lunch = s.dg.marks.toList(); assertTrue(lunch.isNotEmpty())
        assertTrue(s.play(CardType.STABLE_BOY)); val boy = s.dg.marks.map { it.to }.toSet(); assertTrue("only the newest", lunch.single().to !in boy)
        assertTrue(s.play(CardType.SEER)); assertEquals(0, s.gems()); assertEquals(3, s.dg.playsNow(W).size)
        // Every one of them can be looked at again, never two at once.
        val h = s.dg.hintsNow(); assertEquals(listOf(CardType.FREE_LUNCH, CardType.STABLE_BOY, CardType.SEER), h.map { it.card })
        s.dg.showHint(h[0]); s.step(400); assertEquals(lunch, s.dg.marks); assertEquals(h[0], s.dg.hintNow)
        s.go("a2", "a3", 'P'); assertTrue("gone with the turn", s.dg.hintsNow().isEmpty())
    }
    @Test fun theGemsAreTheLimit() {
        val s = table(3, CardType.FREE_LUNCH, CardType.SEER); assertTrue(s.play(CardType.FREE_LUNCH)); assertFalse(s.dg.playCard(W, 0)); s.step(400)
        assertEquals("the card itself says it, with its name", Msg("gems_short_one", "card_seer"), s.dg.price(W, CardType.SEER)); assertNotEquals("and nobody else at the same time", "gems_short_one", s.dg.noteFor(W, s.now())?.key); assertEquals(setOf(CardType.SEER), s.cards()); assertEquals(1, s.gems())
    }
    @Test fun aCardThatTellsNothingNewIsNotOffered() {
        val s = table(5, CardType.ADVISOR, CardType.SEER); s.nextRoll = 15; assertTrue(s.play(CardType.ADVISOR)); s.dg.hands.getValue(W).restore(listOf(CardType.SEER, CardType.ADVISOR), 5)
        assertEquals("no_new", s.dg.whyNot(W, CardType.SEER)!!.key); assertEquals("no_new", s.dg.whyNot(W, CardType.ADVISOR)!!.key); assertNull(s.dg.whyNot(W, CardType.SHIELD))
        // The other way round the Advisor may still tell the whole move.
        val t = table(5, CardType.SEER, CardType.ADVISOR); assertTrue(t.play(CardType.SEER)); assertNull(t.dg.whyNot(W, CardType.ADVISOR))
    }
    @Test fun undoGivesTheWholeTurnBackOnce() {
        val s = table(5, CardType.FREE_LUNCH, CardType.SHIELD); s.nextRoll = 13; assertTrue(s.play(CardType.FREE_LUNCH)); assertTrue(s.play(CardType.SHIELD)); assertEquals(1, s.gems()); assertEquals(3, s.dg.shieldTurns(W))
        s.go("a2", "a3", 'P'); assertEquals(1, s.gems()); s.back(1)
        assertEquals(setOf(CardType.FREE_LUNCH, CardType.SHIELD), s.cards()); assertEquals("all of them back", 5, s.gems()); assertEquals(0, s.dg.shieldTurns(W)); assertTrue(s.dg.playsNow(W).isEmpty())
        assertTrue(s.play(CardType.SHIELD)); assertEquals(3, s.dg.shieldTurns(W)); assertEquals(3, s.gems())
        // The other's turn is no reason to pay twice.
        s.go("a2", "a3", 'P'); assertEquals("no second gem for the same move", 3, s.gems()); s.go("a7", "a6", 'p'); s.back(1); assertEquals("Black's move went back, the gem of this turn stays", 4, s.gems()); assertFalse(CardType.SHIELD in s.cards()); assertEquals(1, s.dg.hands.getValue(W).cards.count { it == CardType.FREE_LUNCH })
        s.back(1); assertEquals(5, s.gems()); assertEquals(1, s.dg.hands.getValue(W).cards.count { it == CardType.SHIELD })
    }
    @Test fun saveAndContinueBetweenTwo() {
        val s = table(5, CardType.ADVISOR, CardType.MARCHING_ORDERS); s.nextRoll = 5; assertTrue(s.play(CardType.ADVISOR))
        val b = Sim(set, FallbackEngine(Random(1)), 5, latency = 100); b.dg.game.newGame(s.dg.game.position.fen); b.dg.restore(org.json.JSONObject(s.dg.saveState().toString())); b.board = s.board; b.step(2500)
        assertEquals(setOf(CardType.MARCHING_ORDERS), b.cards()); assertEquals(1, b.gems()); assertTrue(b.play(CardType.MARCHING_ORDERS)); assertEquals(0, b.gems())
        b.go("a2", "a3", 'P'); b.back(1); assertEquals("both come back", setOf(CardType.MARCHING_ORDERS, CardType.ADVISOR), b.cards()); assertEquals(5, b.gems()); assertTrue(b.dg.lying(W).isEmpty())
        b.nextRoll = 20; assertTrue(b.play(CardType.ADVISOR)); assertEquals("the same number", "roll_advisor_0", b.lastOutcome!!.key)
    }
    @Test fun maiaPlaysAtMostTwoAndOneAsATeacher() {
        val v = BotView(listOf(CardType.SHIELD, CardType.MOAT), true, 0.2f, 0.3f, 0, false, false, true, 30, setOf(CardType.MOAT))
        assertEquals(CardType.SHIELD, BotPolicy.second(v, CardType.MOAT)); assertEquals(CardType.MOAT, BotPolicy.second(v.copy(hand = listOf(CardType.MOAT)), CardType.HOURGLASS)); assertNull(BotPolicy.second(v.copy(expected = 0.5f), CardType.MOAT))
        for (seed in 1..6) for (h in listOf(HelpChoice.EQUAL, HelpChoice.LEARNER)) {
            val s = Sim(NewGame(help = h, side = Side.BLACK).build(Rules()), FallbackEngine(Random(seed)), seed, Rules()).run(60)
            val n = s.events.filter { it.e.id == Ev.CARD_PLAY && it.e.side == W }.groupBy { it.ply }.values.maxOfOrNull { it.size } ?: 0
            assertTrue("$h $n", n <= if (h == HelpChoice.LEARNER) 1 else 2)
        }
    }
}
