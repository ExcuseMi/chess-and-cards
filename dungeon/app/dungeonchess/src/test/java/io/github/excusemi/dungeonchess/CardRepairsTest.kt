package io.github.excusemi.dungeonchess

import io.github.excusemi.evo.chesscore.Freestyle
import io.github.excusemi.evo.chesscore.PieceColor
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** What the review of 0.15.21 found in the cards. */
class CardRepairsTest {
    private val W = PieceColor.WHITE; private val B = PieceColor.BLACK
    private val rules = Rules.parse(File("src/main/assets/rules.json").readText())
    private val solo = NewGame(help = HelpChoice.ALLIES, level = 800, side = Side.WHITE).build(rules, Random(1))
    private val two = NewGame(two = true, help = HelpChoice.ALLIES).build(rules, Random(1))
    private fun Sim.hand() = dg.hands.getValue(W)
    private fun sim(vararg hand: CardType, v: Map<CardType, Int> = emptyMap(), gems: Int = 5, setup: GameSetup = two, fen: String? = null, latency: Long = 100): Sim {
        val s = Sim(setup, FallbackEngine(Random(5)), 5, rules, latency = latency); if (fen != null) { s.dg.game.newGame(fen); s.board = s.dg.game.position.placement }
        s.step(3000); s.hand().restore(hand.toList(), gems); s.hand().versions += v; s.step(400); return s
    }
    private fun Sim.play(c: CardType, wait: Long = 5000) { assertTrue(c.id, dg.playCard(W, hand().cards.indexOf(c))); step(wait) }
    private fun Sim.own(uci: String, wait: Long = 1400) { val m = dg.game.option(uci) ?: error("$uci in ${dg.game.position.fen}"); board = without(board, m.from); step(600); board = m.placementAfter; step(wait) }

    @Test fun putBackBeforeTheAnswerGivesNothingBack() {
        for (card in listOf(CardType.CRYSTAL_BALL, CardType.SECOND_OPINION)) {
            val s = sim(CardType.SPY, card, setup = solo, latency = 3000); s.play(CardType.SPY, 9000); s.play(card, 9000); val gems = s.hand().mana; val from = s.board
            s.own("e2e4", 0); var n = 0; while (!s.dg.trying && n++ < 40) s.step(200); assertTrue(s.dg.trying); assertFalse(s.dg.guardPrompt); s.board = from; s.step(9000)
            assertEquals(gems, s.hand().mana); assertTrue(s.hand().cards.isEmpty()); assertEquals(0, s.count("card_back")); assertEquals(0, s.count("ball_answer") + s.count("weighed"))
            s.own("e2e4", 9000); assertEquals("the next move is tried", 1, s.count("ball_answer") + s.count("weighed"))
        }
    }

    @Test fun threeChoicesOutliveATry() {
        val s = sim(CardType.THREE_DOORS, CardType.CRYSTAL_BALL, setup = solo); s.play(CardType.THREE_DOORS); s.play(CardType.CRYSTAL_BALL); val d = s.dg.doors!!; val from = s.board
        s.own(d.moves[0].uci, 3000); assertTrue(s.dg.guardPrompt); s.board = from; s.step(3000)
        assertSame(d, s.dg.doors); assertEquals("lit again", 3, s.dg.openDoors(s.time).size)
        s.own(d.right.uci); assertTrue(s.dg.doorAnswer!!.good); assertNull(s.dg.doors)
    }

    @Test fun movedBeforeTheAnswerKeepsTheCard() {
        for (card in listOf(CardType.LOOSE_PIECES, CardType.TRUE_COLORS)) {
            val s = sim(card, latency = 8000); val gems = s.hand().mana; s.play(card, 1000); s.own("e2e4", 20000)
            assertEquals(card.id, listOf(card), s.hand().cards); assertEquals(card.id, gems, s.hand().mana)
        }
    }

    @Test fun marchingOrdersInFreestyle() {
        val row = (0 until 960).first { Freestyle.row(it).lowercase().zip("rnbqkbnr").none { (a, b) -> a == b && a != 'k' } }
        val set = NewGame(two = true, help = HelpChoice.ALLIES).build(rules, Random(1)).copy(row = row)
        val s = Sim(set, FallbackEngine(Random(5)), 5, rules, latency = 100); s.board = s.dg.game.position.placement; s.step(3000); s.hand().restore(listOf(CardType.MARCHING_ORDERS), 5); s.step(400)
        assertEquals(7, s.dg.marchers(W).size); assertNull(s.dg.whyNot(W, CardType.MARCHING_ORDERS))
        assertEquals(7, CardSense.atHome(s.dg.game.position, W, Freestyle.row(row))); assertEquals(0, CardSense.atHome(s.dg.game.position, W))
    }

    @Test fun marchingOrdersAfterCastling() {
        val s = sim(CardType.MARCHING_ORDERS, fen = "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"); s.own("e1g1"); s.own("d7d6"); s.step(1000)
        assertEquals(setOf("b1", "c1", "a1", "d1"), s.dg.marchers(W).toSet()); assertNull(s.dg.whyNot(W, CardType.MARCHING_ORDERS))
    }

    @Test fun theShieldLooksAtAKeptTry() {
        val s = sim(CardType.SHIELD, CardType.CRYSTAL_BALL, fen = "4k3/p6p/8/2p5/8/5N2/P6P/4K3 w - - 0 1"); s.calc = { p -> p.legalMoves.associate { it.uci to if (it.from == "f3") .1f else .6f } }
        s.play(CardType.SHIELD); s.play(CardType.CRYSTAL_BALL); val left = s.dg.lying(W).single { it.card == CardType.SHIELD }.left!!; val from = s.board
        s.own("f3d4", 3000); assertTrue(s.dg.trying); assertEquals(0, s.count(Ev.BLUNDER_GUARD_FIRE)); s.dg.keepMove(); s.step(3000)
        assertEquals("the Shield warns", 1, s.count(Ev.BLUNDER_GUARD_FIRE)); assertTrue(s.dg.guardPrompt); assertFalse(s.dg.trying)
        s.board = from; s.step(2500); assertEquals(0, s.dg.game.moves.size); assertEquals(left, s.dg.lying(W).single { it.card == CardType.SHIELD }.left); assertTrue("both stay played", s.hand().cards.isEmpty())
        s.own("a2a3", 3000); assertFalse(s.dg.guardPrompt); assertEquals(1, s.dg.game.moves.size)
    }

    @Test fun aFullHandNeverEatsACardThatComesBack() {
        val h = Hand(two.white.help, rules); val l = listOf(CardType.UPGRADE, CardType.SPY, CardType.PAYDAY, CardType.SHIELD).take(h.help.cap); h.restore(l, 5); assertTrue(h.full); h.park(CardType.AMBUSH)
        h.play(0); assertTrue(CardType.AMBUSH in h.cards); h.giveBack(CardType.UPGRADE); assertEquals("as it was", l, h.cards); assertEquals(CardType.AMBUSH, h.next); assertEquals(5, h.mana)
        // The place was taken in another way: then it waits.
        h.play(0); h.lose(CardType.AMBUSH); h.add(CardType.TRUE_COLORS); h.giveBack(CardType.UPGRADE); assertTrue(CardType.UPGRADE in h.held)
    }

    @Test fun theGemOfAMarchThatIsTakenBackGoesBack() {
        // The pawn on g4 takes the knight on h3: the Shield warns; the move goes back, and so does its gem. Then it pays as the first time.
        val s = sim(CardType.SHIELD, CardType.MARCHING_ORDERS, gems = 4, fen = "rnbqkbnr/pppppp1p/8/8/6p1/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"); s.calc = { p -> p.legalMoves.associate { it.uci to if (it.uci == "g1h3") .1f else .6f } }
        s.play(CardType.SHIELD); s.play(CardType.MARCHING_ORDERS); val gems = s.hand().mana; val from = s.board
        s.own("g1h3", 3000); assertTrue(s.dg.guardPrompt); assertEquals(gems + 1, s.hand().mana); s.board = from; s.step(2500)
        assertEquals(gems, s.hand().mana); assertTrue("g1" in s.dg.marchers(W)); s.own("b1c3", 3000); assertEquals(gems + 1, s.hand().mana); assertEquals(2, s.count("march_gem"))
    }

    @Test fun nothingLooseEndsTheRun() {
        val s = sim(CardType.LOOSE_PIECES, v = mapOf(CardType.LOOSE_PIECES to 2)); val gems = s.hand().mana; s.play(CardType.LOOSE_PIECES)
        assertEquals("paid back", gems, s.hand().mana); assertTrue("and over", s.dg.lying(W).isEmpty()); assertEquals("loose_none_back", s.dg.task()!!.msg.key)
    }
}
